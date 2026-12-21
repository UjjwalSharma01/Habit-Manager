package com.agon.app

import android.app.AlarmManager
import android.app.NotificationManager
import android.net.Uri
import com.agon.app.data.*
import com.agon.app.reminders.AlarmScheduler
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StorageTest {
    @Test fun snoozeAndSkipPersistUntilUndoneAndDoneUpdatesTheHabit() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val store = Store(app)
        val now = System.currentTimeMillis()
        val h = Habit("steps", "Steps", 1, Goal(target = 2000.0), todayDay(), 0, 100)
        val rule = Reminder("walk", h.id, Schedule(Frequency.HOURLY, interval = 20), true, now, 101)
        val book = Book(habits = listOf(h), reminders = listOf(rule))
        store.update { book }
        store.quietHours(TimeWindow(22 * 60, 7 * 60, false))
        val slot = rule.nextFor(h, true, now)!!
        assertTrue(AlarmScheduler.respond(app, rule.id, rule.modified, ReminderAction.SNOOZE, slot, 30))
        val snoozed = Store(app).snapshot()
        assertEquals(book, snoozed.book)
        assertEquals(slot + 30 * 60000, rule.nextFor(h, true, now, alerts = snoozed.alerts))
        assertTrue(AlarmScheduler.respond(app, rule.id, rule.modified, ReminderAction.UNDO))
        assertEquals(slot, rule.nextFor(h, true, now, alerts = store.snapshot().alerts))
        assertTrue(AlarmScheduler.respond(app, rule.id, rule.modified, ReminderAction.SKIP, slot))
        assertEquals(slot + 20 * 60000, rule.nextFor(h, true, now, alerts = store.snapshot().alerts))
        assertFalse(AlarmScheduler.respond(app, rule.id, 100, ReminderAction.DONE))
        assertTrue(AlarmScheduler.respond(app, rule.id, rule.modified, ReminderAction.DONE))
        val result = store.snapshot()
        assertTrue(result.book.active.single().done(todayDay()))
        assertTrue(result.alerts.changes.isEmpty())
        assertTrue(result.book.rules.single().enabled)
        assertFalse(AlarmScheduler.respond(app, rule.id, rule.modified, ReminderAction.DONE))
        AlarmScheduler.update(app, book.withReminder(rule.copy(enabled = false)))
    }

    @Test fun notificationHasThreeDistinctActionsForTheSameRule() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val notifications = shadowOf(app.getSystemService(NotificationManager::class.java))
        notifications.setNotificationsEnabled(true)
        val h = Habit("alarm", "Read", 1, Goal(Kind.BOOLEAN), todayDay(), 0, 10)
        val rule = Reminder("reading", h.id, Schedule(), true, 0L, 11L)
        val store = Store(app)
        store.update { Book(habits = listOf(h), reminders = listOf(rule)) }
        store.quietHours(TimeWindow(1320, 420, false))
        AlarmScheduler.update(app, store.snapshot())
        AlarmScheduler.notify(app, h, rule)
        val notification = notifications.getNotification(rule.id, 0)
        assertNotNull(notification)
        val buttons = notification.actions
        assertEquals(listOf("Snooze 10 min", "Skip", "Mark done"), buttons.map { it.title.toString() })
        val responses = buttons.map { shadowOf(it.actionIntent).savedIntent }
        assertEquals(listOf("SNOOZE", "SKIP", "DONE"), responses.map { it.data?.pathSegments?.first() })
        for (intent in responses) {
            assertEquals(AlarmScheduler.RESPONSE, intent.action)
            assertEquals(rule.id, intent.data?.lastPathSegment)
            assertEquals(rule.modified, intent.getLongExtra("revision", -1))
        }
        assertTrue(AlarmScheduler.respond(app, rule.id, rule.modified, ReminderAction.SNOOZE))
        assertNull(notifications.getNotification(rule.id, 0))
        assertTrue(store.snapshot().alerts.pending(rule, System.currentTimeMillis())?.snoozed == true)
        val quiet = TimeWindow(1290, 390)
        store.quietHours(quiet)
        assertEquals(quiet, Store(app).snapshot().alerts.quiet)
        store.quietHours(quiet.copy(enabled = false))
        AlarmScheduler.update(app, store.snapshot().book.withReminder(rule.copy(enabled = false)))
    }

    @Test fun pendingEditsSurviveOfflineAndConcurrentEditsNeedReviewBeforeWrites() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val store = Store(app)
        val service = SyncService(app, store)
        val day = todayDay()
        val habit = Habit("run", "Running", 1, Goal(target = null, unit = "km"), day - 4, 0, 10)
        val original = Book(habits = listOf(habit.record(day, 0.0, 12)))
        val file = File(app.cacheDir, "run.json")
        val source = Source(newId(), SourceType.DOCUMENT, "Tablet", Uri.fromFile(file).toString())
        store.update { original }
        store.updateSources { listOf(source) }
        file.writeText(original.toJson())
        assertEquals(0, service.sync())
        assertEquals(original, store.baseline(source.id))
        assertFalse(store.snapshot().pendingSync)
        val mine = store.update { it.change("run") { h -> h.record(day, 4.0, 14).record(day - 2, 1.0, 18) } }
        file.delete()
        assertEquals(1, service.sync())
        val offline = Store(app).snapshot()
        assertEquals(mine, offline.book)
        assertTrue(offline.pendingSync)
        assertEquals(original, store.baseline(source.id))
        val tablet = original.change("run") { it.record(day, 7.0, 13) }
        file.writeText(tablet.toJson())
        var review: MergePlan? = null
        service.sync { review = it }
        assertEquals(1, Store(app).snapshot().conflicts)
        assertEquals(mine, store.snapshot().book)
        assertEquals(tablet, readBook(file.readText()))
        assertEquals(1, review!!.conflicts.size)
        val newer = tablet.change("run") { it.record(day - 1, 3.0, 16) }
        file.writeText(newer.toJson())
        val stale = runCatching { service.sync(review, listOf(1)) }.exceptionOrNull()
        assertTrue(stale is SyncIssue)
        assertEquals(mine, store.snapshot().book)
        assertEquals(newer, readBook(file.readText()))
        service.sync { review = it }
        assertEquals(0, service.sync(review, listOf(1)))
        val saved = store.snapshot()
        assertFalse(saved.pendingSync)
        assertEquals(0, saved.conflicts)
        assertEquals(7.0, saved.book.active.single().value(day), 0.0)
        assertEquals(3, saved.book.active.single().entries.size)
        assertEquals(saved.book.portable(), readBook(file.readText()))
        store.update { it.change("run") { h -> h.record(day, 8.0, 25) } }
        assertEquals(0, service.sync { fail("A change on just one side is not a conflict") })
        assertEquals(8.0, readBook(file.readText()).active.single().value(day), 0.0)
        store.updateSources { emptyList() }
        assertNull(store.baseline(source.id))
        assertFalse(store.snapshot().pendingSync)
    }

    @Test fun offlineExportAndImportPreviewProtectLocalEditsAndValidateTheFile() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val store = Store(app)
        store.updateSources { emptyList() }
        val service = SyncService(app, store)
        val day = todayDay()
        val h = Habit("cycle", "Cycle", 1, Goal(target = null, unit = "min"), day - 4, 0, 71,
            schedule = HabitSchedule(RepeatMode.INTERVALS, gaps = listOf(1, 2), startDay = day - 1))
            .record(day, 0.0, 72).planRest(mapOf(day + 2 to true), 74)
        val remote = Book(habits = listOf(h)).withReminder(Reminder("ride", h.id,
            Schedule(Frequency.HOURLY, interval = 30, window = TimeWindow(600, 820)), true, 72, 74))
        val file = File(app.cacheDir, "export.json")
        val uri = Uri.fromFile(file)
        service.writeDocument(uri, remote)
        assertEquals(remote, service.readDocument(uri))
        val local = remote.change("cycle") { it.record(day, 5.0, 86) }
        store.update { local }
        val plan = service.previewImport(uri)
        assertTrue(plan.importing)
        assertEquals(local, store.snapshot().book)
        assertEquals(1, plan.conflicts.size)
        val changed = store.update { it.change("cycle") { h1 -> h1.record(day - 1, 8.0, 90) } }
        assertTrue(runCatching { service.applyImport(plan, listOf(1)) }.exceptionOrNull() is SyncIssue)
        assertEquals(changed, store.snapshot().book)
        service.applyImport(service.previewImport(uri), listOf(1))
        val saved = Store(app).snapshot()
        assertTrue(saved.sources.isEmpty())
        assertTrue(saved.book.active.single().logged(day))
        assertEquals(0.0, saved.book.active.single().value(day), 0.0)
        assertEquals(8.0, saved.book.active.single().value(day - 1), 0.0)
        assertEquals(remote, readBook(file.readText()))
        assertTrue(service.previewImport(uri).conflicts.isEmpty())
        file.writeText("{broken")
        assertTrue(runCatching { service.previewImport(uri) }.exceptionOrNull() is SyncIssue)
        assertEquals(saved.book, store.snapshot().book)
    }

    @Test fun twoFilesAndLocalDataConvergeWhileInvalidFileIsPreserved() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val store = Store(app)
        val sync = SyncService(app, store)
        val day = todayDay()
        val h = Habit("study", "Study", 2, Goal(target = 15.0, unit = "minutes"), day - 2, 0, 11)
        val plan = Reminder("study-reminder", h.id, Schedule(Frequency.HOURLY, interval = 90), true, System.currentTimeMillis(), 12)
        val a = File(app.cacheDir, "cloud-a.json")
        val b = File(app.cacheDir, "cloud-b.json")
        val bad = File(app.cacheDir, "wrong.txt")
        a.writeText(Book(habits = listOf(h.record(day - 2, 18.0, 13))).toJson())
        b.writeText(Book(habits = listOf(h.record(day - 1, 19.0, 14))).withReminder(plan).toJson())
        bad.writeText("Not a portable file")
        store.update { Book(habits = listOf(h.record(day, 17.0, 16))) }
        store.updateSources { listOf(a, b, bad).map { Source(newId(), SourceType.DOCUMENT, it.name, Uri.fromFile(it).toString()) } }
        assertEquals(1, sync.sync())
        val merged = store.snapshot()
        assertEquals(3, merged.book.active.single().streak(day, day))
        assertEquals(1, merged.book.rules.size)
        assertEquals(merged.book, readBook(a.readText()))
        assertEquals(merged.book, readBook(b.readText()))
        assertEquals("Not a portable file", bad.readText())
        assertTrue(merged.sources.last().error.isNotBlank())
        assertTrue(merged.sources.take(2).all { it.lastSync > 0 })
        val manager = shadowOf(app.getSystemService(AlarmManager::class.java))
        val count = manager.scheduledAlarms.size
        AlarmScheduler.update(app, merged.book)
        assertEquals(count + 1, manager.scheduledAlarms.size)
        AlarmScheduler.update(app, merged.book.withReminder(plan.copy(enabled = false)))
        assertEquals(count, manager.scheduledAlarms.size)
    }
}
