package com.agon.app.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

internal val Context.daymarkStore by preferencesDataStore("daymark")

@Serializable
enum class SourceType { DOCUMENT, GITHUB }

@Serializable
data class Source(
    val id: String, val type: SourceType, val label: String, val address: String,
    val protectedToken: String = "", val lastSync: Long = 0, val error: String = "",
)

data class DeviceData(
    val book: Book, val appearance: String, val monday: Boolean, val sort: String,
    val autoSync: Boolean, val sources: List<Source>,
    val alerts: AlertSettings = AlertSettings(),
    val pendingSync: Boolean = false, val conflicts: Int = 0, val lastExport: Long = 0L,
)

class Store(context: Context) {
    private val store = context.applicationContext.daymarkStore
    private val book = stringPreferencesKey("habits")
    private val sources = stringPreferencesKey("links")
    private val theme = stringPreferencesKey("appearance")
    private val auto = booleanPreferencesKey("auto_sync")
    private val monday = booleanPreferencesKey("monday")
    private val order = stringPreferencesKey("order")
    private val alertSettings = stringPreferencesKey("alert_settings")
    private val pending = booleanPreferencesKey("pending_sync")
    private val conflicts = intPreferencesKey("sync_conflicts")
    private val lastExport = longPreferencesKey("last_export")
    private fun baseKey(id: String) = stringPreferencesKey("sync_base_$id")
    private fun Preferences.alerts(): AlertSettings = this[alertSettings]?.let { Codec.decodeFromString(it) } ?: AlertSettings()
    private fun Preferences.links(): List<Source> = this[sources]?.let { Codec.decodeFromString(it) } ?: emptyList()
    private fun Preferences.habits(): Book = this[book]?.let { json ->
        val saved = Codec.decodeFromString<Book>(json)
        if (saved.format != "daymark-habits-v1") throw SyncIssue("This device has a different Daymark data version. Install a compatible update. Your data is unchanged.")
        saved
    } ?: Book()
    val states = store.data.map {
        DeviceData(it.habits(), it[theme] ?: "System", it[monday] ?: true, it[order] ?: "Default", it[auto] ?: true,
            it.links(), it.alerts(), it[pending] ?: false, it[conflicts] ?: 0, it[lastExport] ?: 0L)
    }.flowOn(Dispatchers.IO)
    suspend fun initialize() {
        store.edit { prefs ->
            // An empty saved book is intentional. Never replace unreadable or newer data with samples.
            if (prefs[book] == null) prefs[book] = exampleBook().toJson() else prefs.habits().validated()
        }
    }
    suspend fun snapshot() = states.first()
    suspend fun update(block: (Book) -> Book): Book {
        var next = Book()
        store.edit { pref ->
            val before = pref.habits()
            next = block(before)
            if (next != before || pref[book] == null) {
                pref[book] = next.validated().toJson()
                if (pref.links().isNotEmpty()) pref[pending] = true
            }
        }
        return next
    }
    suspend fun exported() { store.edit { it[lastExport] = System.currentTimeMillis() } }
    suspend fun baseline(id: String): Book? = store.data.first()[baseKey(id)]?.let { Codec.decodeFromString<Book>(it) }
    suspend fun finishSync(sent: Book?, errors: Map<String, String>, unresolved: Int) {
        val json = sent?.toJson()
        val now = System.currentTimeMillis()
        store.edit { prefs ->
            val links = prefs.links().map { source ->
                val problem = errors[source.id]
                when {
                    problem != null -> source.copy(error = problem)
                    json == null -> source.copy(error = "")
                    else -> {
                        prefs[baseKey(source.id)] = json
                        source.copy(lastSync = now, error = "")
                    }
                }
            }
            prefs[sources] = Codec.encodeToString(links)
            prefs[conflicts] = unresolved
            // An edit made while a provider was writing still needs to be sent.
            prefs[pending] = links.isNotEmpty() && (errors.isNotEmpty() || unresolved > 0 || prefs.habits().portable() != sent)
        }
    }
    suspend fun quietHours(hours: TimeWindow) {
        require(hours.valid())
        store.edit { it[alertSettings] = Codec.encodeToString(it.alerts().copy(quiet = hours)) }
    }
    // A notification acts on the delivered occurrence. The app acts on the next one.
    // Keep these one-off changes local, separate from the synced reminder rules.
    suspend fun actOnReminder(id: String, revision: Long, action: ReminderAction, occurrence: Long? = null,
                              minutes: Int = 10, now: Long = System.currentTimeMillis(), habitRevision: Long? = null): Boolean {
        var applied = false
        store.edit { prefs ->
            val data = prefs.habits()
            val rules = data.rules
            val rule = rules.firstOrNull { it.id == id && it.enabled && it.modified == revision } ?: return@edit
            val habit = data.active.firstOrNull { it.id == rule.habitId } ?: return@edit
            // The habit's tracking type or target can change without editing the reminder itself.
            if (habitRevision != null && habitRevision != habit.modified) return@edit
            val settings = prefs.alerts()
            val changes = mutableMapOf<String, AlertChange>()
            for (r in rules) settings.pending(r, now)?.let { changes[r.id] = it }
            val startsMonday = prefs[monday] ?: true
            val day = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toEpochDay()
            when (action) {
                ReminderAction.DONE -> {
                    val updated = habit.finishFromReminder(day, startsMonday, now)
                    if (updated === habit) return@edit
                    prefs[book] = data.change(habit.id) { updated }.validated().toJson()
                    if (prefs.links().isNotEmpty()) prefs[pending] = true
                    rules.filter { it.habitId == habit.id }.forEach { changes.remove(it.id) }
                }
                ReminderAction.UNDO -> changes.remove(id)
                ReminderAction.SNOOZE, ReminderAction.SKIP -> {
                    val snooze = action == ReminderAction.SNOOZE
                    if (occurrence == null && !rule.canDeliver(habit, startsMonday, now, settings)) return@edit
                    if (snooze && minutes !in 1..1440) return@edit
                    if (occurrence != null && occurrence != rule.nextFor(habit, startsMonday, now, alerts = settings)) return@edit
                    val until = (occurrence ?: now) + if (snooze) minutes * 60_000L else 0L
                    if (until > now) changes[id] = AlertChange(revision, until, snooze) else changes.remove(id)
                }
            }
            prefs[alertSettings] = Codec.encodeToString(settings.copy(changes = changes))
            applied = true
        }
        return applied
    }
    suspend fun updateSources(block: (List<Source>) -> List<Source>) {
        store.edit { pref ->
            val before = pref.links()
            val links = block(before)
            val removed = before.filter { old -> links.none { it.id == old.id } }
            removed.forEach { pref.remove(baseKey(it.id)) }
            pref[sources] = Codec.encodeToString(links)
            if (links.isEmpty() || removed.isNotEmpty()) pref[conflicts] = 0
            pref[pending] = links.isNotEmpty() && (pref[pending] == true || links.any { it.lastSync == 0L })
        }
    }
    suspend fun appearance(value: String) { store.edit { it[theme] = value } }
    suspend fun startsMonday(value: Boolean) { store.edit { it[monday] = value } }
    suspend fun automatic(value: Boolean) { store.edit { it[auto] = value } }
    suspend fun sort(value: String) { store.edit { it[order] = value } }
}
