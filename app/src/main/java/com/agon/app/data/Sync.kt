package com.agon.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.net.toUri
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject

class SyncIssue(message: String) : Exception(message)

private object Vault {
    const val alias = "daymark_sync_key"
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val old = store.getKey(alias, null) as? SecretKey
        if (old != null) return old
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return generator.generateKey()
    }
    fun seal(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        return Base64.encodeToString(cipher.iv + cipher.doFinal(value.toByteArray()), Base64.NO_WRAP)
    }
    fun open(secret: String): String {
        val bytes = Base64.decode(secret, Base64.DEFAULT)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        return String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
    }
}

private fun InputStream.textBounded(): String = use { stream ->
    val output = ByteArrayOutputStream()
    val bytes = ByteArray(16_384)
    while (true) {
        val n = stream.read(bytes)
        if (n < 0) break
        if (output.size() + n > 12 * 1024 * 1024) throw SyncIssue("The selected file is too large.")
        output.write(bytes, 0, n)
    }
    output.toString("UTF-8")
}

private fun decodePortable(text: String): Book = try { readBook(text).portable() } catch (_: Exception) {
    throw SyncIssue("Not a valid Daymark backup. The file was not changed.")
}

private data class Copy(val book: Book?, val revision: String? = null)

class SyncService(private val context: Context, private val store: Store) {
    private val resolver = context.contentResolver
    private val grants = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    suspend fun document(uri: Uri, create: Boolean): Source {
        if (uri.scheme != "content") throw SyncIssue("Choose a file in the Android file picker.")
        val device = store.snapshot()
        if (device.sources.any { it.address == uri.toString() }) throw SyncIssue("This file is already connected.")
        if (!create) readDocument(uri)
        try { resolver.takePersistableUriPermission(uri, grants) } catch (_: Exception) {
            throw SyncIssue("This provider can't keep a writable link. Try a different location or use Import.")
        }
        val name = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull() ?: "daymark.json"
        val provider = if (uri.authority?.contains("google.android.apps.docs") == true) "Google Drive" else "Linked file"
        val source = Source(newId(), SourceType.DOCUMENT, "$provider · $name", uri.toString())
        if (create) {
            try { writeDocument(uri, device.book) }
            catch (e: Exception) { release(source); throw e }
        }
        return source
    }
    fun release(source: Source) {
        if (source.type == SourceType.DOCUMENT) runCatching { resolver.releasePersistableUriPermission(source.address.toUri(), grants) }
    }
    fun readDocument(uri: Uri): Book {
        val json = resolver.openInputStream(uri)?.textBounded() ?: throw SyncIssue("Couldn't open this file.")
        return decodePortable(json)
    }
    suspend fun previewImport(uri: Uri): MergePlan {
        val incoming = readDocument(uri)
        return MergePlan(store.snapshot().book, listOf(MergeInput("Backup file", incoming)), importing = true, importAddress = uri.toString())
    }
    suspend fun applyImport(plan: MergePlan, choices: List<Int>) {
        require(plan.importing)
        if (plan.importAddress == null || readDocument(plan.importAddress.toUri()) != plan.inputs.single().book)
            throw SyncIssue("The backup changed during review. Nothing was merged. Open the file again.")
        store.update { current ->
            if (current != plan.local) throw SyncIssue("Local edits changed the preview. Open the backup again to review them.")
            plan.resolve(choices).checked()
        }
    }
    private fun Book.backupBytes(): ByteArray {
        val bytes = validated().toJson().toByteArray()
        if (habits.size > 1500 || reminders.size > 1500 || bytes.size > 12 * 1024 * 1024)
            throw SyncIssue("This data exceeds the Daymark backup limit. Your local copy is unchanged.")
        return bytes
    }
    private fun Book.checked() = apply { portable().backupBytes() }
    fun writeDocument(uri: Uri, book: Book) {
        val saved = book.portable()
        val bytes = saved.backupBytes()
        val out = try { resolver.openOutputStream(uri, "wt") }
            catch (_: IllegalArgumentException) { resolver.openOutputStream(uri, "rwt") }
            catch (_: java.io.FileNotFoundException) { resolver.openOutputStream(uri, "rwt") }
        if (out == null) throw SyncIssue("The selected file isn't writable.")
        out.use { it.write(bytes); it.flush() }
        val verified = try { readDocument(uri) == saved } catch (_: Exception) { false }
        if (!verified) throw SyncIssue("Couldn't verify the saved file. Your habits are still on this device.")
    }
    fun github(repo: String, token: String): Source {
        if (!validRepo(repo)) throw SyncIssue("Enter the repository as owner/name.")
        return Source(newId(), SourceType.GITHUB, repo, repo, Vault.seal(token))
    }
    private fun request(source: Source, path: String, body: JSONObject? = null, allowMissing: Boolean = false): JSONObject? {
        if (!validRepo(source.address)) throw SyncIssue("Invalid repository name.")
        val connection = URL("https://api.github.com/repos/${source.address}$path").openConnection() as HttpsURLConnection
        try {
            connection.requestMethod = if (body == null) "GET" else "PUT"
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 12_000; connection.readTimeout = 18_000
            connection.useCaches = false
            connection.setRequestProperty("Authorization", "Bearer ${Vault.open(source.protectedToken)}")
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "Daymark-Android")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = connection.responseCode
            if (code == 404 && allowMissing) return null
            if (code !in 200..299) throw SyncIssue(when (code) {
                401, 403 -> "Check your GitHub token and repository permissions."
                404 -> "Repository not found. Check the name and token access."
                409, 422 -> "The repository changed or can't accept a commit. Check the default branch and sync again."
                else -> "GitHub returned $code. Try syncing again."
            })
            return JSONObject(connection.inputStream.textBounded())
        } finally { connection.disconnect() }
    }
    private fun pull(source: Source): Copy {
        if (source.type == SourceType.DOCUMENT) return Copy(readDocument(source.address.toUri()))
        val repo = request(source, "")
        if (repo?.optBoolean("private") != true) throw SyncIssue("Choose a private repository to protect your data.")
        val response = request(source, "/contents/daymark.json", allowMissing = true) ?: return Copy(null)
        if (response.optString("encoding") != "base64") throw SyncIssue("This GitHub file is too large or isn't a regular file.")
        val text = String(Base64.decode(response.getString("content"), Base64.DEFAULT), Charsets.UTF_8)
        return Copy(decodePortable(text), response.getString("sha"))
    }
    private fun push(source: Source, existing: Copy, book: Book) {
        if (source.type == SourceType.DOCUMENT) {
            val uri = source.address.toUri()
            if (readDocument(uri) != existing.book) throw SyncIssue("The file changed during sync. Sync again to review the latest edits.")
            writeDocument(uri, book)
        } else {
            val content = book.toJson().toByteArray()
            if (content.size > 1_000_000) throw SyncIssue("This backup exceeds the GitHub sync size. Use a linked file.")
            val body = JSONObject().put("message", "Sync Daymark habits").put("content", Base64.encodeToString(content, Base64.NO_WRAP))
            if (existing.revision != null) body.put("sha", existing.revision)
            request(source, "/contents/daymark.json", body)
        }
    }
    suspend fun sync(approved: MergePlan? = null, choices: List<Int> = emptyList(),
                     onReview: (MergePlan) -> Unit = {}): Int {
        val device = store.snapshot()
        val sources = device.sources
        if (sources.isEmpty()) return 0
        val copies = linkedMapOf<Source, Copy>()
        val errors = mutableMapOf<String, String>()
        for (source in sources) {
            try { copies[source] = pull(source) }
            catch (e: Exception) { errors[source.id] = message(e) }
        }
        val inputs = copies.entries.mapIndexed { i, (source, copy) ->
            val label = if (copies.size > 1) "${i + 1}. ${source.label}" else source.label
            MergeInput(label, copy.book ?: Book(), store.baseline(source.id), source.id)
        }
        // A missing copy must not silently clear an unresolved conflict or publish the
        // other side as if it had been chosen. New, independent sources can still sync.
        if (inputs.isEmpty() || (device.conflicts > 0 && errors.isNotEmpty() && approved == null)) {
            store.finishSync(null, errors, device.conflicts)
            return errors.size
        }
        var review: MergePlan? = null
        // No provider is written until all overlapping edits have been reviewed.
        // Re-read both sides on approval; never apply choices to changed versions.
        val combined = store.update { local ->
            if (approved != null && (approved.importing || approved.local != local || approved.inputs != inputs))
                throw SyncIssue("Data changed during review. Nothing was merged. Please sync again.")
            val plan = approved ?: MergePlan(local, inputs)
            if (approved == null && plan.conflicts.isNotEmpty()) {
                review = plan
                local
            } else plan.resolve(choices).checked()
        }.portable()
        val paused = review
        if (paused != null) {
            store.finishSync(null, errors, paused.conflicts.size)
            onReview(paused)
            return errors.size
        }
        for ((source, existing) in copies) {
            try { if (combined != existing.book) push(source, existing, combined) }
            catch (e: Exception) { errors[source.id] = message(e) }
        }
        store.finishSync(combined, errors, 0)
        return errors.size
    }
    companion object {
        fun validRepo(value: String) = value.matches(Regex("[A-Za-z0-9-]{1,64}/[A-Za-z0-9_.-]{1,100}")) && value.substringAfter('/') !in listOf(".", "..")
        fun message(e: Exception) = when (e) {
            is SyncIssue -> e.message.orEmpty()
            is SecurityException -> "Access lost. Reconnect this source with read and write access."
            is java.io.FileNotFoundException -> "File not found. Reconnect it or choose another file."
            is java.net.UnknownHostException, is java.net.SocketTimeoutException, is java.net.ConnectException -> "Can't reach this source. Changes are saved on this device."
            else -> "Couldn't sync this source. Check access and try again."
        }
    }
}
