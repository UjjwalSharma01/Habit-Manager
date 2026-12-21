package com.agon.app.viewmodel

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.agon.app.data.*
import com.agon.app.reminders.AlarmScheduler
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow

class DaymarkViewModel(private val app: Application) : AndroidViewModel(app) {
    private val store = Store(app)
    private val syncService = SyncService(app, store)
    var data by mutableStateOf<DeviceData?>(null)
        private set
    var today by mutableLongStateOf(todayDay())
        private set
    var loadError by mutableStateOf<String?>(null)
        private set
    var syncing by mutableStateOf(false)
        private set
    var review by mutableStateOf<MergePlan?>(null)
        private set
    data class Notice(val text: String, val undo: (() -> Unit)? = null)
    private val events = Channel<Notice>(Channel.BUFFERED)
    val messages = events.receiveAsFlow()
    var saving by mutableStateOf(false)
        private set
    private var autoJob: Job? = null
    private var lastForeground = 0L
    private var dirty = false
    private var loader: Job? = null
    init { load() }
    fun load() {
        loader?.cancel()
        loader = viewModelScope.launch {
            loadError = null
            try {
                store.initialize()
                store.states.collect { data = it }
            } catch (e: CancellationException) { throw e }
            catch (e: SyncIssue) { loadError = e.message }
            catch (_: Exception) { loadError = "Your local data couldn't be read. Nothing was reset. Check storage and try again." }
        }
    }
    fun say(message: String, undo: (() -> Unit)? = null) { events.trySend(Notice(message, undo)) }
    fun refreshDay() { today = todayDay() }
    fun onForeground() {
        refreshDay()
        viewModelScope.launch { refreshAlerts() }
        if (System.currentTimeMillis() - lastForeground > 20_000) {
            lastForeground = System.currentTimeMillis()
            if (data?.autoSync == true && data?.sources?.isNotEmpty() == true && data?.conflicts == 0) sync(false)
        }
    }
    private fun local(action: suspend () -> Unit) {
        viewModelScope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (e: SyncIssue) { say(e.message.orEmpty()) }
            catch (_: Exception) { say("Couldn't save changes. Check device storage and try again.") }
        }
    }
    private suspend fun refreshAlerts() {
        try { withContext(Dispatchers.IO) { AlarmScheduler.refresh(app) } }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { say("Android couldn't update alerts. Check reminder settings and reopen Daymark.") }
    }
    private fun modify(alarms: Boolean = false, checked: String? = null, onSaved: (() -> Unit)? = null, operation: (Book) -> Book) {
        if (onSaved != null) {
            if (saving) return
            saving = true
        }
        local {
            val book = try { store.update(operation) } finally { if (onSaved != null) saving = false }
            // Keep the editor and its draft on screen until the transaction actually commits.
            onSaved?.invoke()
            requestSync()
            if (alarms || (checked != null && book.rules.any { it.habitId == checked })) refreshAlerts()
        }
    }
    fun appearance(value: String) = local { store.appearance(value) }
    fun startsMonday(value: Boolean) = local {
        store.startsMonday(value)
        refreshAlerts()
    }
    fun sort(value: String) = local { store.sort(value) }
    fun autoSync(value: Boolean) = local {
        store.automatic(value)
        if (value) sync(false) else { dirty = false; autoJob?.cancel() }
    }
    fun saveHabit(existing: Habit?, name: String, icon: Int, goal: Goal, schedule: Schedule?, repeat: HabitSchedule, onSaved: () -> Unit = {}) {
        val now = System.currentTimeMillis()
        val currentDay = today
        val id = existing?.id ?: newId()
        modify(alarms = true, onSaved = onSaved) { book ->
            if (existing != null && book.active.none { it.id == id && it.modified == existing.modified && it.entries[currentDay] == existing.entries[currentDay] })
                throw SyncIssue("This habit changed. Reopen it to review the latest values.")
            require(name.isNotBlank() && goal.valid() && repeat.valid() && (schedule == null || schedule.valid() && schedule.overlaps(repeat)))
            val updated = if (existing == null) {
                val habit = Habit(id, name.trim(), icon, goal, currentDay, -now, now, schedule = repeat)
                book.copy(habits = listOf(habit) + book.habits)
            } else book.change(id) { old ->
                old.adjustGoal(goal, currentDay, now).adjustSchedule(repeat, currentDay)
                    .copy(name = name.trim(), icon = icon, modified = now, starter = false)
            }
            if (schedule == null) updated else updated.withReminder(Reminder(newId(), id, schedule, true, now, now))
        }
    }
    fun quick(id: String, day: Long) {
        if (day > today) return
        val monday = data?.monday != false
        modify(checked = id) { book -> book.change(id) { h ->
            if (!h.canCheckIn(day, monday)) return@change h
            val goal = h.goalAt(day)
            val v = if (goal.manual) {
                if (h.done(day)) 0.0 else 1.0
            } else if (h.done(day) || h.value(day) >= goal.ceiling) return@change h
            else minOf(goal.target ?: goal.ceiling, h.value(day) + goal.step)
            h.record(day, v, System.currentTimeMillis())
        } }
    }
    fun record(id: String, day: Long, value: Double?, relative: Boolean = false) {
        if (day > today) return
        val monday = data?.monday != false
        modify(checked = id) { book -> book.change(id) { h ->
            if (!h.canCheckIn(day, monday)) return@change h
            h.record(day, if (relative && value != null) h.value(day) + value else value, System.currentTimeMillis())
        } }
    }
    fun planRest(id: String, changes: Map<Long, Boolean>) = modify(checked = id) { book ->
        book.change(id) { it.planRest(changes, System.currentTimeMillis()) }
    }
    fun archive(id: String, value: Boolean) = modify(true) { b ->
        b.change(id) { it.copy(archived = value, starter = false, modified = System.currentTimeMillis()) }
    }
    fun removeHabit(id: String) = local {
        val now = System.currentTimeMillis()
        var original: Habit? = null
        var rules = emptyList<Reminder>()
        val saved = store.update { b ->
            val h = b.habits.firstOrNull { it.id == id && !it.deleted } ?: return@update b
            original = h
            rules = b.reminders.filter { it.habitId == id }
            if (h.starter) return@update b.copy(habits = b.habits - h, reminders = b.reminders - rules.toSet())
            b.change(id) { it.copy(name = "Deleted habit", deleted = true, entries = emptyMap(), restDays = emptyMap(), priorGoals = emptyMap(), schedule = HabitSchedule(), priorSchedules = emptyMap(), goal = Goal(), starter = false, modified = now) }
                .copy(reminders = b.reminders.map { if (it.habitId == id) it.copy(deleted = true, enabled = false, modified = now) else it })
        }
        val habit = original ?: return@local
        val tombstone = saved.habits.find { it.id == id }
        val removed = saved.reminders.filter { it.habitId == id }.toSet()
        // Only the short-lived Undo action holds a copy. Never overwrite a newer sync.
        say("Habit deleted") {
            modify(true) { current ->
                if (current.habits.find { it.id == id } != tombstone || current.reminders.filter { it.habitId == id }.toSet() != removed ||
                    current.reminders.any { r -> r.habitId != id && rules.any { it.id == r.id } })
                    throw SyncIssue("This habit changed during sync. Review it before restoring.")
                val stamp = maxOf(now + 1, System.currentTimeMillis())
                val restored = if (habit.starter) habit else habit.copy(modified = stamp)
                current.copy(habits = current.habits.filterNot { it.id == id } + restored,
                    reminders = current.reminders.filterNot { it.habitId == id } + rules.map { it.copy(modified = stamp) })
            }
        }
        requestSync()
        refreshAlerts()
    }
    fun clean(keep: Boolean) = modify { it.cleanExamples(keep) }
    fun quietHours(hours: TimeWindow) = local {
        store.quietHours(hours)
        refreshAlerts()
    }
    fun respond(rule: Reminder, action: ReminderAction, occurrence: Long?, minutes: Int = 10) = local {
        val applied = withContext(Dispatchers.IO) { AlarmScheduler.respond(app, rule.id, rule.modified, action, occurrence, minutes) }
        if (!applied) { say("That reminder has changed. Check its next time."); return@local }
        if (action == ReminderAction.DONE) requestSync()
        say(when (action) {
            ReminderAction.SNOOZE -> "Next reminder snoozed"
            ReminderAction.SKIP -> "Next reminder skipped"
            ReminderAction.DONE -> "Checked in for today"
            ReminderAction.UNDO -> "Regular schedule restored"
        })
    }
    fun saveReminder(old: Reminder?, id: String, schedule: Schedule, enabled: Boolean, onSaved: () -> Unit = {}) = modify(true, onSaved = onSaved) { b ->
        val habit = b.active.firstOrNull { it.id == id }
        if (habit == null || old != null && old !in b.rules || !schedule.valid() || enabled && !schedule.overlaps(habit.schedule))
            throw SyncIssue("This reminder or its habit changed. Review the schedule and try again.")
        if (old != null && old.habitId == id && old.schedule == schedule && old.enabled == enabled) return@modify b
        val now = System.currentTimeMillis()
        b.withReminder(Reminder(old?.id ?: newId(), id, schedule, enabled, now, maxOf(now, (old?.modified ?: 0L) + 1L)))
    }
    fun removeReminder(rule: Reminder) = modify(true) { b ->
        if (rule !in b.rules) throw SyncIssue("The reminder changed. Reopen it before deleting.")
        b.withReminder(rule.copy(deleted = true, enabled = false, modified = maxOf(rule.modified + 1, System.currentTimeMillis())))
    }
    private fun requestSync() {
        if (data?.autoSync != true || data?.sources.isNullOrEmpty() || data?.conflicts != 0) return
        if (syncing || review != null) { dirty = true; return }
        autoJob?.cancel()
        autoJob = viewModelScope.launch {
            delay(1800)
            if (data?.autoSync == true && data?.conflicts == 0 && data?.pendingSync == true) sync(false)
        }
    }
    private fun transfer(action: suspend () -> String?) {
        if (syncing) { say("Sync is still running. Try again when it finishes."); return }
        syncing = true
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { action() }
                if (result != null) say(result)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { say(SyncService.message(e)) }
            finally {
                syncing = false
                if (dirty) { dirty = false; requestSync() }
            }
        }
    }
    private suspend fun performSync(manual: Boolean, plan: MergePlan? = null, choices: List<Int> = emptyList()): String? {
        var paused: MergePlan? = null
        val errors = syncService.sync(plan, choices) { paused = it }
        if (paused != null) {
            if (manual) withContext(Dispatchers.Main) { review = paused }
            return if (manual) null else "Sync paused. Review conflicts in Settings → Sync & backup."
        }
        refreshAlerts()
        return if (!manual) null else if (errors == 0) "Sync complete" else "Saved locally. Check the sources that need attention."
    }
    fun sync(manual: Boolean = true) {
        if (review != null || (syncing && !manual)) return
        transfer { performSync(manual) }
    }
    fun cancelReview() {
        review = null
        if (dirty && !syncing) { dirty = false; requestSync() }
    }
    fun confirmReview(choices: List<Int>) {
        val plan = review ?: return
        if (syncing) return
        review = null
        transfer {
            if (!plan.importing) performSync(true, plan, choices)
            else {
                syncService.applyImport(plan, choices)
                val saved = store.snapshot()
                refreshAlerts()
                if (saved.autoSync && saved.sources.isNotEmpty() && saved.conflicts == 0) {
                    val notice = performSync(false)
                    if (notice != null) return@transfer notice
                }
                "Backup merged. Your habits are saved locally."
            }
        }
    }
    private suspend fun connect(source: Source): String? {
        store.updateSources { links ->
            if (links.any { it.type == source.type && it.address.equals(source.address, ignoreCase = source.type == SourceType.GITHUB) }) throw SyncIssue("This source is already connected.")
            links + source
        }
        return performSync(true)
    }
    fun linkFile(uri: Uri, create: Boolean) = transfer { connect(syncService.document(uri, create)) }
    fun linkGithub(repo: String, token: String) = transfer { connect(syncService.github(repo.trim(), token.trim())) }
    fun disconnect(source: Source) = transfer {
        store.updateSources { links -> links.filterNot { it.id == source.id } }
        syncService.release(source)
        "Disconnected. Your files are unchanged."
    }
    fun exportFile(uri: Uri) = transfer {
        val saved = store.snapshot()
        if (saved.sources.any { it.address == uri.toString() }) throw SyncIssue("Choose a new file, not a connected source.")
        syncService.writeDocument(uri, saved.book)
        store.exported()
        "JSON backup saved"
    }
    fun importFile(uri: Uri) = transfer {
        val preview = syncService.previewImport(uri)
        withContext(Dispatchers.Main) { review = preview }
        null
    }
}
