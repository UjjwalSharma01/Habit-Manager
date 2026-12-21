package com.agon.app

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.agon.app.data.*
import com.agon.app.reminders.AlarmScheduler
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AlarmAuditTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val alarms get() = shadowOf(app.getSystemService(AlarmManager::class.java))
    private val notifications get() = shadowOf(app.getSystemService(NotificationManager::class.java))
    private val day = todayDay()
    private val h = Habit("daily", "Check in", 0, Goal(Kind.BOOLEAN), day - 3, 0, 51)
    private val rule = Reminder("clock", h.id, Schedule(), true, 30, 63)
    private val book = Book(habits = listOf(h), reminders = listOf(rule))

    // This Robolectric version exposes the stored PendingIntent only through operation.
    @Suppress("DEPRECATION")
    @Test @Config(sdk = [24, 31, 34, 35])
    fun exactPermissionFallbackReplacementAndCancellation() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        AlarmScheduler.update(app, book)
        val alarm = alarms.scheduledAlarms.single()
        assertEquals(AlarmManager.RTC_WAKEUP, alarm.type)
        assertTrue(alarm.isAllowWhileIdle)
        assertTrue(alarm.triggerAtMs > System.currentTimeMillis())
        assertEquals(Build.VERSION.SDK_INT < 31, alarm.windowLengthMs == ShadowAlarmManager.WINDOW_EXACT)
        val intent = shadowOf(alarm.operation).savedIntent
        assertEquals(AlarmScheduler.ACTION, intent.action)
        assertEquals(rule.id, intent.data?.lastPathSegment)
        assertEquals(rule.modified, intent.getLongExtra("revision", 0))
        assertEquals(alarm.triggerAtMs, intent.getLongExtra("due", 0))
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val edited = book.withReminder(rule.copy(schedule = Schedule(minute = 790), modified = 64))
        AlarmScheduler.update(app, edited)
        assertEquals(ShadowAlarmManager.WINDOW_EXACT, alarms.scheduledAlarms.single().windowLengthMs)
        assertEquals(64L, shadowOf(alarms.scheduledAlarms.single().operation).savedIntent.getLongExtra("revision", 0))
        AlarmScheduler.update(app, edited.change(h.id) { it.copy(archived = true) })
        assertTrue(alarms.scheduledAlarms.isEmpty())
        AlarmScheduler.update(app, edited)
        assertEquals(1, alarms.scheduledAlarms.size)
        AlarmScheduler.update(app, edited.withReminder(rule.copy(deleted = true)))
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }

    @Test fun deniedPermissionAndBlockedChannelStaySilent() {
        notifications.setNotificationsEnabled(true)
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertFalse(AlarmScheduler.notificationsAllowed(app))
        AlarmScheduler.notify(app, h, rule)
        assertEquals(0, notifications.size())
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notifications.setNotificationsEnabled(false)
        assertFalse(AlarmScheduler.notificationsAllowed(app))
        notifications.setNotificationsEnabled(true)
        app.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(AlarmScheduler.CHANNEL, "Habit reminders", NotificationManager.IMPORTANCE_NONE))
        assertTrue(AlarmScheduler.channelBlocked(app))
        assertFalse(AlarmScheduler.notificationsAllowed(app))
        AlarmScheduler.notify(app, h, rule)
        assertEquals(0, notifications.size())
    }

    @Test fun bootUpgradeAndClockChangesReconcileOneAlarm() = runBlocking {
        val store = Store(app)
        store.update { book }
        store.quietHours(TimeWindow(1320, 420, false))
        for (action in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED, AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED)) {
            AlarmScheduler.receive(app, Intent(action))
            assertEquals(action, 1, alarms.scheduledAlarms.size)
            assertTrue(alarms.scheduledAlarms.single().triggerAtMs > System.currentTimeMillis())
            assertEquals(book, store.snapshot().book)
        }
        store.quietHours(TimeWindow(540, 600))
        AlarmScheduler.refresh(app)
        assertTrue(alarms.scheduledAlarms.isEmpty())
        store.quietHours(TimeWindow(540, 600, false))
    }

    @Test fun onlyMatchingDueAlarmsNotifyAndStaleActionsCannotCompleteToday() = runBlocking {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notifications.setNotificationsEnabled(true)
        val store = Store(app)
        store.quietHours(TimeWindow(1320, 420, false))
        val due = System.currentTimeMillis()
        val current = rule.copy(schedule = Schedule(Frequency.HOURLY, interval = 15), anchor = due - 900_000)
        store.update { book.withReminder(current) }
        val intent = Intent(AlarmScheduler.ACTION, Uri.parse("daymark://alarm/${rule.id}"))
            .putExtra("revision", current.modified).putExtra("due", due)
        AlarmScheduler.receive(app, Intent(intent).putExtra("due", due - 86_400_000))
        AlarmScheduler.receive(app, Intent(intent).putExtra("revision", 62L))
        AlarmScheduler.receive(app, Intent(intent).putExtra("due", due + 900_000))
        AlarmScheduler.receive(app, Intent(intent).putExtra("due", due - 2))
        assertEquals(0, notifications.size())
        AlarmScheduler.receive(app, intent)
        val posted = notifications.getNotification(rule.id, 0)
        assertNotNull(posted)
        assertEquals(h.id, shadowOf(posted.contentIntent).savedIntent.getStringExtra(AlarmScheduler.EXTRA_HABIT))
        assertEquals(1, alarms.scheduledAlarms.size)
        val done = shadowOf(posted.actions.last().actionIntent).savedIntent
        AlarmScheduler.receive(app, Intent(done).putExtra("day", day - 1))
        AlarmScheduler.receive(app, Intent(done).putExtra("revision", 12L))
        assertFalse(store.snapshot().book.active.single().done(day))
        AlarmScheduler.receive(app, done)
        val saved = store.snapshot().book
        assertTrue(saved.active.single().done(day))
        assertEquals(0, notifications.size())
        AlarmScheduler.receive(app, intent)
        assertEquals(0, notifications.size())
        AlarmScheduler.receive(app, done)
        assertEquals(saved, store.snapshot().book)
    }

    @Test fun notificationCannotCompleteAChangedTargetOnAnUnchangedRule() = runBlocking {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notifications.setNotificationsEnabled(true)
        val store = Store(app)
        store.update { book }
        AlarmScheduler.update(app, book)
        AlarmScheduler.notify(app, h, rule)
        val posted = notifications.getNotification(rule.id, 0)
        val done = shadowOf(posted.actions.last().actionIntent).savedIntent
        val edited = store.update { b -> b.change(h.id) { it.adjustGoal(Goal(target = 15.0), day, 64) } }
        AlarmScheduler.receive(app, done)
        assertEquals(edited, store.snapshot().book)
        AlarmScheduler.notify(app, edited.active.single(), rule)
        val fresh = notifications.getNotification(rule.id, 0)
        AlarmScheduler.receive(app, shadowOf(fresh.actions.last().actionIntent).savedIntent)
        assertEquals(15.0, store.snapshot().book.active.single().value(day), 0.0)
    }

    @Test fun collidingReminderIdsRouteToIndependentHabits() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notifications.setNotificationsEnabled(true)
        val a = rule.copy(id = "Aa")
        val second = h.copy(id = "evening", name = "Journal")
        val b = rule.copy(id = "BB", habitId = second.id)
        assertEquals(a.id.hashCode(), b.id.hashCode())
        val both = Book(habits = listOf(h, second), reminders = listOf(a, b))
        AlarmScheduler.update(app, both)
        AlarmScheduler.notify(app, h, a)
        AlarmScheduler.notify(app, second, b)
        assertEquals(2, notifications.size())
        val open = notifications.getNotification(a.id, 0).contentIntent
        assertEquals(h.id, shadowOf(open).savedIntent.getStringExtra(AlarmScheduler.EXTRA_HABIT))
        AlarmScheduler.update(app, both.withReminder(a.copy(enabled = false)))
        assertNull(notifications.getNotification(a.id, 0))
        assertNotNull(notifications.getNotification(b.id, 0))
        assertEquals(1, alarms.scheduledAlarms.size)
    }
}
