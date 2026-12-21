package com.agon.app.reminders

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.agon.app.MainActivity
import com.agon.app.R
import com.agon.app.data.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId

object AlarmScheduler {
    const val EXTRA_HABIT = "habit_from_alert"
    const val ACTION = "com.agon.app.HABIT_ALARM"
    const val RESPONSE = "com.agon.app.REMINDER_RESPONSE"
    const val CHANNEL = "daily_habits"
    private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    private val scheduling = Mutex()
    fun exactAllowed(context: Context): Boolean = Build.VERSION.SDK_INT < 31 || try {
        context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    } catch (_: SecurityException) { false }
    fun channelBlocked(context: Context) = Build.VERSION.SDK_INT >= 26 &&
        context.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE
    fun notificationsAllowed(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled() && !channelBlocked(context)
    }
    private fun alarmIntent(context: Context, id: String) = Intent(context, AlarmReceiver::class.java).apply {
        action = ACTION
        data = Uri.Builder().scheme("daymark").authority("alarm").appendPath(id).build()
    }
    private fun cancel(context: Context, id: String) {
        val token = PendingIntent.getBroadcast(context, 0, alarmIntent(context, id), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
        if (token != null) context.getSystemService(AlarmManager::class.java).cancel(token)
        dismiss(context, id)
    }
    private fun dismiss(context: Context, id: String) = NotificationManagerCompat.from(context).cancel(id, 0)

    // Read inside the lock so a slower foreground refresh can't overwrite a later edit.
    suspend fun refresh(context: Context) = scheduling.withLock {
        update(context, Store(context).snapshot())
    }
    fun update(context: Context, data: DeviceData) = update(context, data.book, data.monday, data.alerts)
    fun update(context: Context, book: Book, monday: Boolean = true, alerts: AlertSettings = AlertSettings()) {
        if (Build.VERSION.SDK_INT >= 26) context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Habit reminders", NotificationManager.IMPORTANCE_DEFAULT))
        val active = book.active.associateBy { it.id }
        // Release old slots before registering new alarms on devices with an alarm quota.
        val (live, inactive) = book.reminders.partition { it.enabled && !it.deleted && it.habitId in active }
        for (rule in inactive) cancel(context, rule.id)
        for (rule in live) schedule(context, rule, active.getValue(rule.habitId), monday, alerts)
    }
    @SuppressLint("ScheduleExactAlarm")
    fun schedule(context: Context, rule: Reminder, habit: Habit, monday: Boolean, alerts: AlertSettings) {
        val alarm = context.getSystemService(AlarmManager::class.java)
        val now = System.currentTimeMillis()
        val next = rule.nextFor(habit, monday, now, alerts = alerts) ?: return cancel(context, rule.id)
        if (!rule.canDeliver(habit, monday, now, alerts)) dismiss(context, rule.id)
        val request = alarmIntent(context, rule.id).putExtra("revision", rule.modified).putExtra("due", next)
        val intent = PendingIntent.getBroadcast(context, 0, request, FLAGS)
        if (exactAllowed(context)) {
            try { alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, intent); return }
            catch (_: SecurityException) { /* Access may be revoked while rescheduling. */ }
        }
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, intent)
    }
    suspend fun respond(context: Context, id: String, revision: Long, action: ReminderAction,
                        occurrence: Long? = null, minutes: Int = 10, habitRevision: Long? = null): Boolean {
        val store = Store(context.applicationContext)
        val applied = store.actOnReminder(id, revision, action, occurrence, minutes, habitRevision = habitRevision)
        if (applied) {
            dismiss(context, id)
            refresh(context)
        }
        return applied
    }

    internal suspend fun receive(context: Context, intent: Intent) {
        val id = intent.data?.lastPathSegment
        when (intent.action) {
            RESPONSE -> {
                val action = ReminderAction.entries.firstOrNull { it.name == intent.data?.pathSegments?.firstOrNull() } ?: return
                if (id != null && intent.getLongExtra("day", Long.MIN_VALUE) == todayDay())
                    respond(context, id, intent.getLongExtra("revision", -1L), action,
                        habitRevision = intent.getLongExtra("habitRevision", -1L))
            }
            ACTION -> scheduling.withLock {
                val data = Store(context).snapshot()
                val rule = data.book.rules.firstOrNull { it.id == id && it.enabled } ?: return@withLock
                val habit = data.book.active.first { it.id == rule.habitId }
                val due = intent.getLongExtra("due", -1L)
                val revision = intent.getLongExtra("revision", -1L)
                schedule(context, rule, habit, data.monday, data.alerts)
                // A queued intent may outlive an edit, a skip, midnight or a time-zone change.
                val now = System.currentTimeMillis()
                val zone = ZoneId.systemDefault()
                if (revision != rule.modified || due !in 1..now || Instant.ofEpochMilli(due).atZone(zone).toLocalDate().toEpochDay() != todayDay()) return@withLock
                if (rule.nextFor(habit, data.monday, due - 1, zone, data.alerts) == due &&
                    rule.canDeliver(habit, data.monday, now, data.alerts, zone)) notify(context, habit, rule)
            }
            else -> {
                if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) NotificationManagerCompat.from(context).cancelAll()
                refresh(context)
            }
        }
    }
    @SuppressLint("MissingPermission")
    fun notify(context: Context, habit: Habit, rule: Reminder) {
        if (!notificationsAllowed(context)) return
        val today = todayDay()
        val open = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            data = Uri.Builder().scheme("daymark").authority("habit").appendPath(rule.id).build()
            putExtra(EXTRA_HABIT, habit.id)
        }
        val go = PendingIntent.getActivity(context, 0, open, FLAGS)
        val goal = habit.goalAt(today)
        val message = when {
            goal.kind == Kind.REMINDER -> "Tap to view your reminder or mark it done."
            goal.kind == Kind.BOOLEAN -> "Time to check in for today."
            goal.logOnly && !habit.logged(today) -> "Tap to log a value for today."
            else -> "Today: ${habit.status(today)}. Tap to check in."
        }
        fun response(choice: ReminderAction): PendingIntent {
            val intent = Intent(context, AlarmReceiver::class.java).apply {
                action = RESPONSE
                data = Uri.Builder().scheme("daymark").authority("response").appendPath(choice.name)
                    .appendPath(today.toString()).appendPath(rule.modified.toString())
                    .appendPath(habit.modified.toString()).appendPath(rule.id).build()
                putExtra("revision", rule.modified)
                putExtra("habitRevision", habit.modified)
                putExtra("day", today)
            }
            return PendingIntent.getBroadcast(context, 0, intent, FLAGS)
        }
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification).setColor(0xFF087AFA.toInt())
            .setCategory(NotificationCompat.CATEGORY_REMINDER).setContentTitle(habit.name)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setTimeoutAfter(((today + 1).date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() - System.currentTimeMillis()).coerceAtLeast(1))
            .addAction(android.R.drawable.ic_lock_idle_alarm, "Snooze 10 min", response(ReminderAction.SNOOZE))
            .addAction(android.R.drawable.ic_media_next, "Skip", response(ReminderAction.SKIP))
            .addAction(R.drawable.ic_notification, "Mark done", response(ReminderAction.DONE))
            .setContentText(message).setAutoCancel(true).setContentIntent(go).build()
        NotificationManagerCompat.from(context).notify(rule.id, 0, notification)
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            AlarmScheduler.ACTION, AlarmScheduler.RESPONSE, Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> Unit
            else -> if (Build.VERSION.SDK_INT < 31 || intent.action != AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED) return
        }
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                AlarmScheduler.receive(app, intent)
            } catch (e: Exception) {
                // Never reset the book on a storage or Android scheduling error. Retry on resume.
                android.util.Log.w("Daymark", "Reminder refresh deferred (${e.javaClass.simpleName})")
            } finally { pending.finish() }
        }
    }
}
