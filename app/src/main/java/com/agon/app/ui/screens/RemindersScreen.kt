package com.agon.app.ui.screens

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.agon.app.data.*
import com.agon.app.reminders.AlarmScheduler
import com.agon.app.ui.components.*
import com.agon.app.viewmodel.DaymarkViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

fun Context.notificationSettings(precise: Boolean = false) {
    val packageUri = "package:$packageName".toUri()
    val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
    val target = when {
        precise && Build.VERSION.SDK_INT >= 31 -> Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, packageUri)
        Build.VERSION.SDK_INT < 26 -> details
        NotificationManagerCompat.from(this).areNotificationsEnabled() && AlarmScheduler.channelBlocked(this) ->
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID, AlarmScheduler.CHANNEL)
        else -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
    }
    if (runCatching { startActivity(target) }.isFailure && runCatching { startActivity(details) }.isFailure) {
        Toast.makeText(this, "Open Android Settings → Apps → Daymark to manage access.", Toast.LENGTH_LONG).show()
    }
}

@Composable
fun QuietHoursRow(vm: DaymarkViewModel) {
    val current = vm.data?.alerts?.quiet ?: AlertSettings().quiet
    var showing by rememberSaveable { mutableStateOf(false) }
    SettingRow("Quiet hours", Icons.Rounded.Bedtime, Color(0xFF6476DF),
        subtitle = if (current.enabled) current.label else null, value = if (current.enabled) "On" else "Off", onClick = { showing = true })
    if (showing) {
        var draft by rememberSaveable { mutableStateOf(current) }
        ActionSheet("Quiet hours", { showing = false }) {
            Panel { WindowFields("Silence reminders", draft) { draft = it } }
            if (!draft.valid()) Text("Choose different start and end times.", Modifier.padding(10.dp), color = palette.error, style = type.bodySmall)
            else Footnote("Daymark skips alerts during these hours on this device, including snoozed reminders. A period crossing midnight ends the next day.")
            BlueButton("Save", { vm.quietHours(draft); showing = false }, enabled = draft.valid(), modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun RowScope.AlertButton(label: String, icon: ImageVector, weight: Float, enabled: Boolean = true, click: () -> Unit) {
    TextButton(onClick = click, enabled = enabled, modifier = Modifier.weight(weight), contentPadding = PaddingValues(horizontal = 1.dp)) {
        Icon(icon, null, Modifier.size(18.dp))
        Spacer(Modifier.width(5.dp))
        Text(label, style = type.labelMedium)
    }
}

private fun alertTime(at: Long, today: Long): String {
    val local = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
    val pattern = if (local.toLocalDate().toEpochDay() < today + 7) "EEE, h:mm a" else "MMM d, h:mm a"
    return local.format(DateTimeFormatter.ofPattern(pattern, Locale.US))
}

@Composable
fun RemindersScreen(vm: DaymarkViewModel, book: Book, allowed: Boolean, addHabit: () -> Unit, add: () -> Unit, edit: (Reminder) -> Unit, askNotifications: () -> Unit) {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(15000); now = System.currentTimeMillis() } }
    val habits = book.active.associateBy { it.id }
    val monday = vm.data?.monday != false
    val alerts = vm.data?.alerts ?: AlertSettings()
    var snoozing by remember { mutableStateOf<Pair<Reminder, Long>?>(null) }
    val nextTimes = remember(book, now, monday, alerts) {
        book.rules.associate { it.id to it.nextFor(habits.getValue(it.habitId), monday, now, alerts = alerts) }
    }
    val rules = book.rules.sortedWith(compareBy<Reminder> { !it.enabled }.thenBy { nextTimes[it.id] ?: Long.MAX_VALUE })
    val count = rules.count { it.enabled && nextTimes[it.id] != null }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
        item {
            PageTitle("Reminders", if (count == 1) "1 active reminder" else "$count active reminders") {
                AddButton(if (habits.isEmpty()) "Add a habit" else "Add reminder", if (habits.isEmpty()) addHabit else add)
            }
            Spacer(Modifier.height(20.dp))
            Panel { QuietHoursRow(vm) }
            Spacer(Modifier.height(14.dp))
            if (!allowed && rules.isNotEmpty()) {
                Panel { SettingRow("Notifications are off", Icons.Rounded.NotificationsOff, Color(0xFFFF9836), subtitle = "Enable alerts in Android settings.", onClick = { context.notificationSettings() }) }
                Spacer(Modifier.height(14.dp))
            }
        }
        if (rules.isEmpty()) item {
            if (habits.isEmpty()) EmptyPanel(10, "Create a habit first", "Once you have a habit, you can set up reminders for it.", "Add habit", addHabit)
            else EmptyPanel(10, "Make time for your habits", "Pick a daily time, specific weekdays, or an interval in hours and minutes.", "Add reminder", add)
        }
        items(rules, key = { it.id }) { rule ->
            val h = habits.getValue(rule.habitId)
            val next = nextTimes[rule.id]
            val change = alerts.pending(rule, now)
            val nextLabel = when {
                !rule.enabled -> "Paused"
                next == null && rule.schedule.mutedBy(alerts.quiet) -> "Muted by quiet hours"
                next == null -> "No matching times · Edit reminder"
                change != null -> (if (change.snoozed) "Snoozed: " else "Skipped · Next: ") + alertTime(next, vm.today)
                h.entries[vm.today]?.alertDone == true -> "Checked in for today"
                h.done(vm.today) && h.schedule.mode == RepeatMode.DAILY -> "Done for today"
                else -> "Next: " + alertTime(next, vm.today)
            }
            Panel(onClick = { edit(rule) }) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    HabitBadge(h.icon, 48.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(h.name, style = type.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(rule.schedule.labelFor(h.schedule), style = type.labelMedium, color = palette.onSurfaceVariant)
                        if (rule.schedule.limited) Text(rule.schedule.window.label, style = type.bodySmall, color = palette.onSurfaceVariant)
                        if (h.schedule.mode != RepeatMode.DAILY) Text(h.schedule.label, style = type.bodySmall, color = palette.onSurfaceVariant)
                        Text(nextLabel, Modifier.padding(top = 4.dp), style = type.labelSmall,
                            color = when { !rule.enabled -> palette.outline; next == null -> palette.error; else -> palette.primary })
                    }
                    Switch(rule.enabled, onCheckedChange = { enabled ->
                        vm.saveReminder(rule, h.id, rule.schedule, enabled) { if (enabled) askNotifications() }
                    }, modifier = Modifier.semantics { contentDescription = "Reminder for ${h.name}, ${rule.schedule.label}" })
                }
                if (rule.enabled && (next != null || change != null)) {
                    InnerLine(14.dp)
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (change != null) {
                            AlertButton(if (change.snoozed) "Undo snooze" else "Undo skip", Icons.AutoMirrored.Rounded.Undo, 1.6f) {
                                vm.respond(rule, ReminderAction.UNDO, null)
                            }
                        } else if (next != null) {
                            AlertButton("Snooze", Icons.Rounded.Snooze, 1f) { snoozing = rule to next }
                            AlertButton("Skip", Icons.Rounded.SkipNext, .76f) { vm.respond(rule, ReminderAction.SKIP, next) }
                        }
                        AlertButton("Mark done", Icons.Rounded.CheckCircleOutline, 1.2f, h.canRemind(vm.today, monday)) {
                            vm.respond(rule, ReminderAction.DONE, null)
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        if (rules.isNotEmpty()) item { Footnote("Snooze or skip just the next alert. Mark done checks you in for today and pauses this habit’s reminders until tomorrow. Rest days stay silent.") }
    }
    snoozing?.let { (rule, occurrence) ->
        val habit = habits[rule.habitId] ?: return@let
        ActionSheet("Snooze reminder", { snoozing = null }) {
            Text(habit.name, style = type.titleMedium)
            Text("Next: ${alertTime(occurrence, vm.today)}", Modifier.padding(top = 3.dp, bottom = 14.dp), style = type.bodyMedium, color = palette.onSurfaceVariant)
            Panel {
                listOf(10, 30, 60).forEachIndexed { i, minutes ->
                    if (i > 0) InnerLine()
                    val change = AlertChange(rule.modified, occurrence + minutes * 60_000L, true)
                    val preview = rule.nextFor(habit, monday, now, alerts = alerts.copy(changes = mapOf(rule.id to change)))
                    SettingRow(if (minutes == 60) "1 hour" else "$minutes minutes", value = preview?.let { alertTime(it, vm.today) },
                        onClick = { vm.respond(rule, ReminderAction.SNOOZE, occurrence, minutes); snoozing = null })
                }
            }
            Footnote("If the snooze ends outside your alert hours, the next scheduled time is used.")
        }
    }
}
