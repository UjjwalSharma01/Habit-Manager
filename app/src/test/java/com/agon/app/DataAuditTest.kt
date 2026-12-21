package com.agon.app

import android.net.Uri
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.agon.app.data.*
import java.io.File
import java.io.RandomAccessFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DataAuditTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val store get() = Store(app)
    private val service get() = SyncService(app, store)
    private val key = stringPreferencesKey("habits")
    private val day = todayDay()
    private val h = Habit("miles", "Run", 1, Goal(target = null, unit = "mi"), day - 5, 0, 90)
    private val original = Book(habits = listOf(h.record(day, 0.0, 94)))

    @Before fun reset() = runBlocking {
        app.daymarkStore.edit { it.clear() }
        Unit
    }

    @Test fun existingV1PreferencesOpenWithoutReseedingOrLosingHistory() = runBlocking {
        val legacy = """{"format":"daymark-habits-v1","habits":[{"id":"old","name":"Read","icon":2,"goal":{"unit":"pages","target":10.0},"since":20000,"order":1,"modified":50,"entries":{"20001":{"amount":5.0,"goal":{"unit":"pages","target":10.0},"modified":55}}}],"reminders":[{"id":"clock","habitId":"old","schedule":{"frequency":"HOURLY","interval":35},"enabled":true,"anchor":55,"modified":56}]}"""
        app.daymarkStore.edit { it[key] = legacy }
        store.appearance("Dark")
        store.startsMonday(false)
        store.initialize()
        val state = store.snapshot()
        assertEquals(legacy, app.daymarkStore.data.first()[key])
        assertFalse(state.book.hasExamples)
        assertEquals("Dark", state.appearance)
        assertFalse(state.monday)
        assertEquals("5 / 10 pages", state.book.active.single().status(20001))
        assertEquals(HabitSchedule(), state.book.active.single().schedule)
        assertFalse(state.book.rules.single().schedule.limited)
        assertFalse(state.alerts.quiet.enabled)
        store.update { it.change("old") { old -> old.record(20002, 10.0, 78) } }
        store.initialize()
        assertEquals(2, store.snapshot().book.active.single().entries.size)
        assertEquals(35, store.snapshot().book.rules.single().schedule.interval)
        store.update { Book() }
        store.initialize()
        assertEquals(Book(), store.snapshot().book)
    }

    @Test fun malformedOrNewerBookIsNeverSilentlyReset() = runBlocking {
        try {
            for (bad in listOf("{bad", "{}", """{"format":"daymark-habits-v1","reminders":[]}""",
                original.copy(format = "daymark-habits-v2").toJson(), original.copy(habits = listOf(h.copy(icon = 90))).toJson())) {
                app.daymarkStore.edit { it[key] = bad }
                assertTrue(runCatching { store.initialize() }.isFailure)
                assertEquals(bad, app.daymarkStore.data.first()[key])
            }
        } finally { app.daymarkStore.edit { it.clear() } }
    }

    @Test fun invalidChangesRollBackBeforeWritingPreferences() = runBlocking {
        store.update { original }
        val result = runCatching { store.update { it.change(h.id) { current -> current.copy(icon = -1) } } }
        assertTrue(result.isFailure)
        store.initialize()
        assertEquals(original, store.snapshot().book)
    }

    @Test fun staleAndOversizedImportsDoNotChangeEitherCopy() = runBlocking {
        store.update { original }
        val file = File(app.cacheDir, "preview.json")
        val uri = Uri.fromFile(file)
        file.writeText(original.change(h.id) { it.record(day, 1.0, 96) }.toJson())
        val review = service.previewImport(uri)
        val replacement = original.change(h.id) { it.record(day, 2.0, 98) }
        file.writeText(replacement.toJson())
        assertTrue(runCatching { service.applyImport(review, listOf(1)) }.exceptionOrNull() is SyncIssue)
        assertEquals(original, store.snapshot().book)
        assertEquals(replacement, readBook(file.readText()))
        RandomAccessFile(file, "rw").use { it.setLength(12 * 1024 * 1024 + 1L) }
        assertTrue(runCatching { service.previewImport(uri) }.exceptionOrNull() is SyncIssue)
        assertEquals(original, store.snapshot().book)
        assertEquals(12 * 1024 * 1024 + 1L, file.length())
        file.delete()
        Unit
    }

    @Test fun pausedConflictSurvivesOneSourceGoingOffline() = runBlocking {
        val files = listOf(File(app.cacheDir, "a.json"), File(app.cacheDir, "b.json"))
        val links = files.map { Source(newId(), SourceType.DOCUMENT, it.name, Uri.fromFile(it).toString()) }
        files.forEach { it.writeText(original.toJson()) }
        store.update { original }
        store.updateSources { links }
        assertEquals(0, service.sync())
        val mine = store.update { it.change(h.id) { old -> old.record(day, 3.0, 120) } }
        val theirs = original.change(h.id) { it.record(day, 6.0, 117) }
        files[0].writeText(theirs.toJson())
        service.sync()
        assertEquals(1, store.snapshot().conflicts)
        files[0].delete()
        val third = File(app.cacheDir, "other.json").apply { writeText(original.toJson()) }
        store.updateSources { it + Source(newId(), SourceType.DOCUMENT, third.name, Uri.fromFile(third).toString()) }
        assertEquals(1, service.sync())
        assertEquals(original, readBook(third.readText()))
        val paused = store.snapshot()
        assertEquals(1, paused.conflicts)
        assertEquals(mine, paused.book)
        assertEquals(original, readBook(files[1].readText()))
        files[0].writeText(theirs.toJson())
        var review: MergePlan? = null
        service.sync { review = it }
        assertEquals(1, review!!.conflicts.size)
        service.sync(review, listOf(1))
        assertEquals(0, store.snapshot().conflicts)
        assertEquals(6.0, store.snapshot().book.active.single().value(day), 0.0)
        files.forEach { assertEquals(store.snapshot().book, readBook(it.readText())) }
    }

    @Test fun overlappingWritesKeepIncrementsAndStayPendingDuringAnUpload() = runBlocking {
        store.update { original }
        val file = File(app.cacheDir, "offline-run.json")
        val source = Source(newId(), SourceType.DOCUMENT, "Local", Uri.fromFile(file).toString())
        store.updateSources { listOf(source) }
        coroutineScope {
            repeat(20) { n -> launch(Dispatchers.IO) {
                store.update { b -> b.change(h.id) { it.record(day, it.value(day) + 0.25, 101L + n) } }
            } }
        }
        store.finishSync(original, emptyMap(), 0)
        assertTrue(store.snapshot().pendingSync)
        assertEquals(original, store.baseline(source.id))
        val current = store.snapshot().book
        assertEquals(5.0, current.active.single().value(day), 0.0)
        store.finishSync(current, emptyMap(), 0)
        assertFalse(store.snapshot().pendingSync)
    }
}
