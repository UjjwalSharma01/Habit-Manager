package com.agon.app.ui.screens

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agon.app.data.*
import com.agon.app.ui.components.*
import com.agon.app.ui.theme.Ocean
import com.agon.app.viewmodel.DaymarkViewModel
import java.time.LocalDate
import java.time.ZoneId

private val decimalPattern = Regex("[0-9]{0,8}([.,][0-9]{0,3})?")
fun decimalInput(text: String) = decimalPattern.matches(text)

@Composable
private fun Field(label: String, value: String, hint: String, keyboard: KeyboardType = KeyboardType.Text,
                  limit: Int = 20, optional: Boolean = false, changed: (String) -> Unit) {
    val focus = LocalFocusManager.current
    Row(Modifier.fillMaxWidth().heightIn(min = 55.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = type.bodyLarge, fontWeight = FontWeight.Medium)
        Spacer(Modifier.width(10.dp))
        BasicTextField(value = value, onValueChange = {
            if (it.length <= limit && when (keyboard) {
                    KeyboardType.Decimal -> decimalInput(it)
                    KeyboardType.Number -> it.all { ch -> ch in '0'..'9' }
                    else -> !it.contains('\n')
                }) changed(it)
        }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            textStyle = type.bodyLarge.copy(color = palette.onSurface, textAlign = TextAlign.End), cursorBrush = SolidColor(palette.primary),
            modifier = Modifier.weight(1f).semantics { contentDescription = label },
            decorationBox = { inner ->
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.CenterEnd) {
                    if (value.isEmpty()) Text(hint, style = type.bodyLarge, color = palette.outline, textAlign = TextAlign.End)
                    inner()
                }
            })
        if (optional && value.isNotEmpty()) IconButton(onClick = { changed("") }, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Rounded.Cancel, "Remove target", Modifier.size(18.dp), tint = palette.outline)
        }
    }
}

private data class ScheduleDraft(
    val frequency: Frequency, val minute: Int, val days: List<Int>, val hours: String, val minutes: String,
    val window: TimeWindow,
) : java.io.Serializable {
    fun schedule(): Schedule? {
        val hr = hours.toIntOrNull() ?: 0
        val min = minutes.toIntOrNull() ?: 0
        if (frequency == Frequency.HOURLY && (min !in 0..59 || hr !in 0..99 || min + hr * 60 == 0)) return null
        if (frequency == Frequency.WEEKLY && days.isEmpty()) return null
        val repeat = frequency == Frequency.HOURLY
        return Schedule(frequency, minute, days.ifEmpty { listOf(1) }, if (repeat) hr * 60 + min else 60,
            if (repeat) window else Schedule().window).takeIf { it.valid() }
    }
    companion object {
        fun from(value: Schedule?) = ScheduleDraft(value?.frequency ?: Frequency.DAILY, value?.minute ?: 540,
            value?.weekdays ?: listOf(todayDay().date.dayOfWeek.value), ((value?.interval ?: 60) / 60).toString(), ((value?.interval ?: 60) % 60).toString(),
            if (value?.frequency == Frequency.HOURLY) value.window else TimeWindow(8 * 60, 20 * 60))
    }
}

@Composable
private fun DayChoices(days: List<Int>, monday: Boolean, count: Boolean = false, changed: (List<Int>) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 16.dp)) {
        val labels = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        repeat(7) { index ->
            val day = if (count || monday) index + 1 else (index + 6) % 7 + 1
            val chosen = day in days
            Box(Modifier.weight(1f).padding(horizontal = 2.dp).aspectRatio(1f).clip(CircleShape)
                .background(if (chosen) palette.primary else palette.surfaceVariant).semantics {
                    selected = chosen
                    contentDescription = if (count) "$day ${if (day == 1) "day" else "days"} per week"
                        else java.time.DayOfWeek.of(day).getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.US)
                }.clickable(role = if (count) Role.RadioButton else Role.Checkbox) {
                    changed(when { count -> listOf(day); chosen -> days - day; else -> (days + day).sorted() })
                }, contentAlignment = Alignment.Center) {
                Text(if (count) day.toString() else labels[day - 1], style = type.labelSmall,
                    fontSize = if (count) 15.sp else 11.5.sp, maxLines = 1, color = if (chosen) palette.onPrimary else palette.onSurface)
            }
        }
    }
}

@Composable
private fun HabitScheduleSheet(initial: HabitSchedule, today: Long, monday: Boolean, close: () -> Unit, apply: (HabitSchedule) -> Unit) {
    var mode by rememberSaveable { mutableStateOf(initial.mode) }
    var days by rememberSaveable { mutableStateOf(initial.weekdays) }
    var times by rememberSaveable { mutableIntStateOf(initial.times) }
    var gaps by rememberSaveable { mutableStateOf(initial.gaps.map { it.toString() }) }
    var first by rememberSaveable { mutableLongStateOf(if (initial.mode == RepeatMode.INTERVALS) initial.startDay else today) }
    val draft = when (mode) {
        RepeatMode.DAILY -> HabitSchedule()
        RepeatMode.WEEKDAYS -> HabitSchedule(mode, weekdays = days)
        RepeatMode.PER_WEEK -> HabitSchedule(mode, times = times)
        RepeatMode.INTERVALS -> HabitSchedule(mode, gaps = gaps.map { it.toIntOrNull() ?: 0 }, startDay = first)
    }
    val context = LocalContext.current
    val style = if (isNight) com.agon.app.R.style.ClockDark else com.agon.app.R.style.ClockLight
    ActionSheet("Habit schedule", close) {
        ChoicePanel(RepeatMode.entries.map { it.title }, mode.title) { title -> mode = RepeatMode.entries.first { it.title == title } }
        when (mode) {
            RepeatMode.DAILY -> Footnote("This habit appears every day.")
            RepeatMode.WEEKDAYS, RepeatMode.PER_WEEK -> {
                FieldTitle(if (draft.weekly) "Days per week" else "Repeat on")
                Panel {
                    Spacer(Modifier.height(16.dp))
                    if (draft.weekly) DayChoices(listOf(times), monday, true) { times = it.first() }
                    else DayChoices(days, monday) { days = it }
                }
                if (draft.weekly) Footnote("${draft.label}, on any days you choose. Each day counts once. The week resets on ${if (monday) "Monday" else "Sunday"}.")
            }
            RepeatMode.INTERVALS -> {
                Footnote("Enter the gap in days between check-ins. Add different gaps for an irregular pattern that repeats in order.")
                Panel {
                    SettingRow("First day", value = first.dateText("MMM d, yyyy"), onClick = {
                        val date = first.date
                        DatePickerDialog(context, style, { _, y, m, d -> first = LocalDate.of(y, m + 1, d).toEpochDay() },
                            date.year, date.monthValue - 1, date.dayOfMonth).apply {
                            datePicker.minDate = minOf(first, today).date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                            datePicker.firstDayOfWeek = if (monday) 2 else 1
                        }.show()
                    })
                    gaps.forEachIndexed { index, gap ->
                        InnerLine()
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                Field("Gap ${index + 1} (days)", gap, "1–365", KeyboardType.Number, 3) { value ->
                                    gaps = gaps.toMutableList().apply { this[index] = value }
                                }
                            }
                            if (gaps.size > 1) IconButton(onClick = { gaps = gaps.filterIndexed { i, _ -> i != index } }) {
                                Icon(Icons.Rounded.RemoveCircleOutline, "Remove gap ${index + 1}", tint = palette.error)
                            }
                        }
                    }
                    if (gaps.size < 12) {
                        InnerLine()
                        TextButton(onClick = { gaps = gaps + "3" }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Rounded.Add, null, Modifier.size(19.dp)); Text("Add interval")
                        }
                    }
                }
            }
        }
        if (!draft.valid()) {
            Text(if (days.isEmpty() && mode == RepeatMode.WEEKDAYS) "Select at least one weekday." else "Use a gap of 1 to 365 days.",
                Modifier.padding(9.dp), style = type.bodySmall, color = palette.error)
        } else if (mode == RepeatMode.WEEKDAYS || mode == RepeatMode.INTERVALS) {
            val dates = generateSequence(draft.nextFrom(today)) { draft.nextFrom(it + 1) }.take(3)
            Footnote("Next dates: " + dates.joinToString("  ·  ") { it.dateText("MMM d") })
        }
        BlueButton("Done", { apply(draft) }, Modifier.padding(top = 8.dp), enabled = draft.valid())
    }
}

@Composable
private fun ClockField(label: String, minute: Int, changed: (Int) -> Unit) {
    val context = LocalContext.current
    val clockStyle = if (isNight) com.agon.app.R.style.ClockDark else com.agon.app.R.style.ClockLight
    SettingRow(label, value = timeText(minute), onClick = {
        TimePickerDialog(context, clockStyle, { _, hour, min -> changed(hour * 60 + min) },
            minute / 60, minute % 60, android.text.format.DateFormat.is24HourFormat(context)).show()
    })
}

@Composable
fun WindowFields(label: String, window: TimeWindow, change: (TimeWindow) -> Unit) {
    ToggleRow(label, window.enabled) { change(window.copy(enabled = it)) }
    if (window.enabled) {
        InnerLine()
        ClockField("Start time", window.start) { change(window.copy(start = it)) }
        InnerLine()
        ClockField("End time", window.end) { change(window.copy(end = it)) }
    }
}

@Composable
private fun ScheduleFields(draft: ScheduleDraft, monday: Boolean, changed: (ScheduleDraft) -> Unit) {
    Column {
        Box(Modifier.fillMaxWidth().padding(14.dp)) {
            Segments(listOf("Daily", "Weekly", "Hourly"), draft.frequency.ordinal) { changed(draft.copy(frequency = Frequency.entries[it])) }
        }
        if (draft.frequency == Frequency.WEEKLY) {
            DayChoices(draft.days, monday) { changed(draft.copy(days = it)) }
        }
        InnerLine()
        if (draft.frequency == Frequency.HOURLY) {
            Field("Hours", draft.hours, "0", KeyboardType.Number, 2) { changed(draft.copy(hours = it)) }
            InnerLine()
            Field("Minutes", draft.minutes, "0–59", KeyboardType.Number, 2) { changed(draft.copy(minutes = it)) }
            InnerLine()
            WindowFields("Limit hours", draft.window) { changed(draft.copy(window = it)) }
        } else ClockField("Time", draft.minute) { changed(draft.copy(minute = it)) }
    }
}

@Composable
private fun ScheduleNote(draft: ScheduleDraft, habitSchedule: HabitSchedule, quiet: TimeWindow?) {
    val schedule = draft.schedule()
    val error = when {
        draft.frequency == Frequency.HOURLY && !draft.window.valid() -> "Choose different start and end times."
        schedule == null && draft.frequency == Frequency.HOURLY && draft.window.enabled && (draft.hours.toIntOrNull() ?: 0) >= 24 -> "Turn off Limit hours to use an interval longer than 24 hours."
        schedule == null && draft.frequency == Frequency.HOURLY -> "Use an interval of at least 1 minute, with minutes between 0 and 59."
        schedule == null -> "Choose at least one weekday."
        !schedule.overlaps(habitSchedule) -> "Choose a weekday that matches the habit schedule or switch to Daily."
        else -> null
    }
    if (error != null) Text(error, Modifier.padding(8.dp), color = palette.error, style = type.bodySmall)
    else if (schedule != null) {
        Footnote(schedule.labelFor(habitSchedule) + when {
            schedule.limited -> ". Starts at ${timeText(schedule.window.start)} and stops before ${timeText(schedule.window.end)}" +
                if (schedule.window.end < schedule.window.start) " the next day." else "."
            habitSchedule.mode != RepeatMode.DAILY -> ". Alerts skip rest days."
            schedule.frequency == Frequency.HOURLY -> ". The interval starts when you save."
            else -> ". Uses your device’s local time."
        })
        if (quiet?.enabled == true && schedule.mutedBy(quiet)) {
            Text("All alerts fall within quiet hours (${quiet.label}). Choose another time to receive reminders.",
                Modifier.padding(horizontal = 6.dp), style = type.bodySmall, color = palette.error)
        }
    }
}

@Composable
private fun guardedBack(changed: Boolean, saving: Boolean, back: () -> Unit): () -> Unit {
    var discard by rememberSaveable { mutableStateOf(false) }
    val exit = { if (!saving) { if (changed) discard = true else back() } }
    BackHandler(enabled = changed || saving, onBack = exit)
    if (discard) Confirm("Discard changes?", "Your unsaved edits will be lost.", "Discard", { discard = false }, back)
    return exit
}

@Composable
fun HabitEditorScreen(vm: DaymarkViewModel, habit: Habit?, back: () -> Unit, askNotifications: () -> Unit, done: () -> Unit) {
    val existing = habit != null
    val revision = rememberSaveable { habit?.modified ?: -1L }
    val stale = existing && habit?.modified != revision
    var name by rememberSaveable { mutableStateOf(habit?.name.orEmpty()) }
    var icon by rememberSaveable { mutableIntStateOf(habit?.icon ?: 0) }
    var reminderOnly by rememberSaveable { mutableStateOf(habit?.goal?.kind == Kind.REMINDER) }
    var kind by rememberSaveable { mutableStateOf(habit?.goal?.kind?.takeUnless { it == Kind.REMINDER } ?: Kind.NUMBER) }
    var amount by rememberSaveable { mutableStateOf(habit?.goal?.takeIf { it.kind == Kind.NUMBER }?.target?.pretty().orEmpty()) }
    var percent by rememberSaveable { mutableStateOf(habit?.goal?.takeIf { it.kind == Kind.PERCENT }?.target?.pretty().orEmpty()) }
    var unit by rememberSaveable { mutableStateOf(habit?.goal?.unit.orEmpty()) }
    var step by rememberSaveable { mutableStateOf(habit?.goal?.takeIf { it.kind == Kind.NUMBER }?.step?.pretty() ?: "1") }
    var percentStep by rememberSaveable { mutableStateOf(habit?.goal?.takeIf { it.kind == Kind.PERCENT }?.step?.pretty() ?: "5") }
    var notify by rememberSaveable { mutableStateOf(false) }
    var plan by rememberSaveable { mutableStateOf(ScheduleDraft.from(null)) }
    var habitSchedule by rememberSaveable { mutableStateOf(habit?.schedule ?: HabitSchedule()) }
    var choosingSchedule by rememberSaveable { mutableStateOf(false) }
    var confirm by rememberSaveable { mutableStateOf("") }
    val rules = vm.data?.book?.rules.orEmpty().filter { it.habitId == habit?.id }
    val needsSchedule = if (reminderOnly) rules.isEmpty() else !existing && notify
    fun target(text: String) = if (text.isEmpty()) null else text.amount() ?: 0.0
    val goal = when {
        reminderOnly -> Goal(Kind.REMINDER)
        kind == Kind.NUMBER -> Goal(kind, target(amount), unit.trim(), step.amount() ?: 0.0)
        kind == Kind.PERCENT -> Goal(kind, target(percent), step = percentStep.amount() ?: 0.0)
        else -> Goal(Kind.BOOLEAN)
    }
    val valid = !stale && !vm.saving && name.isNotBlank() && goal.valid() && (!needsSchedule || plan.schedule()?.overlaps(habitSchedule) == true)
    val changed = name != habit?.name.orEmpty() || icon != (habit?.icon ?: 0) || goal != (habit?.goal ?: Goal(target = null)) ||
        habitSchedule != (habit?.schedule ?: HabitSchedule()) || needsSchedule
    val exit = guardedBack(changed, vm.saving, back)
    val focus = LocalFocusManager.current
    val list = rememberLazyListState()
    fun save() {
        if (!valid) return
        vm.saveHabit(habit, name, icon, goal, if (needsSchedule) plan.schedule() else null, habitSchedule) {
            if (needsSchedule) askNotifications()
            done()
        }
    }
    LaunchedEffect(notify) { if (notify) list.animateScrollToItem(2) }
    Column(Modifier.fillMaxSize()) {
        PageBar(if (existing) "Edit habit" else "New habit", exit, "Save", valid, cancel = true) {
            focus.clearFocus()
            val entry = habit?.entries?.get(vm.today)
            if (entry != null && !entry.sample && (!entry.cleared || entry.alertDone) && entry.goal.kind != goal.kind)
                confirm = "tracking"
            else save()
        }
        if (stale) Footnote("This habit changed while you were editing. Cancel and reopen to review it before saving.", Modifier.padding(horizontal = 16.dp))
        LazyColumn(modifier = Modifier.weight(1f), state = list, contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp)) {
            item {
                Panel {
                    Row(Modifier.fillMaxWidth().padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                        HabitBadge(icon, 54.dp)
                        Spacer(Modifier.width(14.dp))
                        BasicTextField(name, onValueChange = { if (it.length <= 55 && '\n' !in it) name = it },
                            modifier = Modifier.weight(1f).semantics { contentDescription = "Habit name" },
                            singleLine = true, textStyle = type.titleLarge.copy(color = palette.onSurface), cursorBrush = SolidColor(palette.primary),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }), decorationBox = { inner ->
                                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                                    if (name.isEmpty()) Text("Habit name", style = type.titleLarge, color = palette.outline)
                                    inner()
                                }
                            })
                        if (name.isNotEmpty()) IconButton(onClick = { name = "" }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Rounded.Cancel, "Clear name", Modifier.size(19.dp), tint = palette.outline)
                        }
                    }
                    InnerLine()
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        repeat(3) { row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                repeat(6) { col ->
                                    val index = row * 6 + col
                                    val shape = RoundedCornerShape(13.dp)
                                    Box(Modifier.weight(1f).aspectRatio(1f).clip(shape)
                                        .then(if (icon == index) Modifier.background(palette.primaryContainer).border(1.8.dp, palette.primary, shape) else Modifier)
                                        .clickable(role = Role.RadioButton) { icon = index }.semantics { contentDescription = artwork[index].title; selected = icon == index }, contentAlignment = Alignment.Center) {
                                        Image(androidx.compose.ui.res.painterResource(artwork[index].image), null, Modifier.fillMaxSize(.64f))
                                    }
                                }
                            }
                        }
                    }
                    InnerLine()
                    val daily = habitSchedule.mode == RepeatMode.DAILY
                    SettingRow("Schedule", Icons.Rounded.CalendarMonth, Ocean,
                        subtitle = if (daily) null else habitSchedule.label,
                        value = if (daily) habitSchedule.label else null,
                        onClick = { focus.clearFocus(); choosingSchedule = true })
                }
                if (rules.any { it.enabled && !it.schedule.overlaps(habitSchedule) }) {
                    Footnote("A reminder has no matching days. Update its weekdays in Reminders after saving.")
                }
            }
            item {
                FieldTitle("Tracking")
                Panel {
                    ToggleRow("Reminder only", reminderOnly, Icons.Rounded.Notifications, Color(0xFFFF9939)) {
                        focus.clearFocus(); reminderOnly = it
                    }
                    if (!reminderOnly) {
                        InnerLine()
                        Box(Modifier.padding(12.dp)) { Segments(listOf("Number", "Percentage", "Yes / No"), kind.ordinal) { focus.clearFocus(); kind = Kind.entries[it] } }
                        InnerLine()
                        when (kind) {
                            Kind.NUMBER -> {
                                Field("Target", amount, "Optional", KeyboardType.Decimal, optional = true) { amount = it }
                                InnerLine(); Field("Unit", unit, "e.g. glasses", limit = 18) { unit = it }
                                InnerLine(); Field("Add per tap", step, "1", KeyboardType.Decimal) { step = it }
                            }
                            Kind.PERCENT -> {
                                Field("Target (%)", percent, "Optional", KeyboardType.Decimal, optional = true) { percent = it }
                                InnerLine(); Field("Add per tap (%)", percentStep, "5", KeyboardType.Decimal) { percentStep = it }
                            }
                            else -> Text("Check off this habit on a scheduled day. Tap the checkmark again to undo.", Modifier.padding(16.dp), color = palette.onSurfaceVariant, style = type.bodyMedium)
                        }
                    }
                }
                when {
                    !goal.valid() -> Text(if (kind == Kind.PERCENT) "Use values above 0 and up to 100%. You can leave the target blank." else "Use a positive increment and a positive target, or leave the target blank.",
                        Modifier.padding(6.dp), style = type.bodySmall, color = palette.error)
                    reminderOnly -> Footnote("No check-in required. A streak starts only if you mark it done.")
                    goal.logOnly -> Footnote(if (habitSchedule.weekly) "Leave the target blank to count days with a log toward your weekly schedule." else "Leave the target blank to just track. Each day you log counts toward your streak.")
                    !goal.manual -> Footnote("You can adjust or remove the target anytime. Past logs stay the same.")
                }
                if (habit != null && habit.goal.kind != goal.kind) Footnote("Changing the tracking type resets today’s value, not past check-ins.")
            }
            if (!existing || reminderOnly) item {
                FieldTitle(if (reminderOnly) "Reminder time" else "Reminders")
                Panel {
                    if (!reminderOnly) ToggleRow("Remind me", notify, Icons.Rounded.Alarm, Color(0xFF3487FF)) { focus.clearFocus(); notify = it }
                    AnimatedVisibility(visible = needsSchedule) {
                        Column { if (!reminderOnly) InnerLine(); ScheduleFields(plan, vm.data?.monday != false) { plan = it } }
                    }
                    if (reminderOnly) rules.forEach { rule -> SettingRow(rule.schedule.labelFor(habitSchedule),
                        subtitle = if (rule.schedule.limited) rule.schedule.window.label else null, value = if (rule.enabled) "On" else "Off") }
                }
                if (needsSchedule) ScheduleNote(plan, habitSchedule, vm.data?.alerts?.quiet)
                else if (reminderOnly) Footnote("Your existing schedule stays in place. Edit it in Reminders.")
            }
            if (existing) item {
                Spacer(Modifier.height(22.dp))
                Panel {
                    SettingRow("Archive habit", Icons.Rounded.Archive, Color(0xFF8993A3), onClick = { confirm = "archive" })
                    InnerLine(60.dp)
                    SettingRow("Delete habit", Icons.Rounded.DeleteOutline, Color(0xFFEF545D), destructive = true, onClick = { confirm = "delete" })
                }
            }
        }
    }
    if (choosingSchedule) HabitScheduleSheet(habitSchedule, vm.today, vm.data?.monday != false, { choosingSchedule = false }) {
        habitSchedule = it
        choosingSchedule = false
    }
    if (confirm == "tracking") Confirm("Change tracking type?", "This resets today’s entry. Earlier entries keep their original values.", "Change type", { confirm = "" }, ::save)
    if (habit != null && confirm == "archive") Confirm("Archive ${habit.name}?", "Reminders will pause. Restore this habit and its saved history in Settings. Unsaved edits won’t be kept.", "Archive", { confirm = "" }) { vm.archive(habit.id, true) }
    if (habit != null && confirm == "delete") Confirm("Delete ${habit.name}?", "This removes its history and reminders on all synced devices. Archive instead if you might want it back.", "Delete", { confirm = "" }) { vm.removeHabit(habit.id) }
}

@Composable
fun ReminderEditorScreen(vm: DaymarkViewModel, book: Book, initialId: String?, rule: Reminder?, back: () -> Unit, askNotifications: () -> Unit) {
    val original = rememberSaveable { rule?.habitId ?: initialId?.takeIf { candidate -> book.active.any { it.id == candidate } } ?: book.active.firstOrNull()?.id.orEmpty() }
    val initial = rememberSaveable { ScheduleDraft.from(rule?.schedule) }
    val revision = rememberSaveable { rule?.modified ?: -1L }
    val stale = rule != null && revision != rule.modified
    var id by rememberSaveable { mutableStateOf(original) }
    val habit = book.active.firstOrNull { it.id == id }
    val habitSchedule = habit?.schedule ?: HabitSchedule()
    var plan by rememberSaveable { mutableStateOf(initial) }
    var enabled by rememberSaveable { mutableStateOf(rule?.enabled ?: true) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val exit = guardedBack(plan != initial || id != original || enabled != (rule?.enabled ?: true), vm.saving, back)
    val schedule = plan.schedule()
    val valid = !stale && !vm.saving && habit != null && schedule != null && (!enabled || schedule.overlaps(habitSchedule))
    Column(Modifier.fillMaxSize()) {
        PageBar(if (rule == null) "New reminder" else "Edit reminder", exit, "Save", valid, cancel = true) {
            if (habit != null && schedule != null) vm.saveReminder(rule, habit.id, schedule, enabled) {
                if (enabled) askNotifications()
                back()
            }
        }
        if (stale) Footnote("This reminder changed. Cancel and reopen it to review the new schedule.", Modifier.padding(horizontal = 16.dp))
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp)) {
            item {
                FieldTitle("Habit")
                Panel(onClick = { choosing = true }) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (habit != null) { HabitBadge(habit.icon, 44.dp); Spacer(Modifier.width(12.dp)) }
                        Text(habit?.name ?: "Choose habit", Modifier.weight(1f), style = type.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = palette.outline)
                    }
                }
                if (habitSchedule.mode != RepeatMode.DAILY) Footnote("Habit schedule: ${habitSchedule.label}")
                FieldTitle("Repeat")
                Panel { ScheduleFields(plan, vm.data?.monday != false) { plan = it } }
                ScheduleNote(plan, habitSchedule, vm.data?.alerts?.quiet)
            }
            item {
                Spacer(Modifier.height(12.dp))
                Panel { ToggleRow("Enabled", enabled, Icons.Rounded.Notifications, Color(0xFFFF9836)) { enabled = it } }
                val behavior = when {
                    habitSchedule.weekly -> "Alerts pause for the week once you reach your scheduled count."
                    habit?.goal?.logOnly == true -> "Logging without a target keeps reminders active."
                    habit?.goal?.manual == true -> "Marking this habit done pauses alerts for the rest of the day."
                    else -> "Alerts pause for the rest of the day when you reach your target."
                }
                Footnote("$behavior Android may delay alerts in battery saver or without precise alarm access.")
                if (rule != null) {
                    Spacer(Modifier.height(18.dp))
                    Panel { SettingRow("Delete reminder", destructive = true, onClick = { deleting = true }) }
                }
            }
        }
    }
    if (choosing) ActionSheet("Choose a habit", { choosing = false }) {
        Panel {
            book.active.forEachIndexed { index, h ->
                if (index > 0) InnerLine()
                Row(Modifier.fillMaxWidth().clickable { id = h.id; choosing = false }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    HabitBadge(h.icon, 38.dp); Spacer(Modifier.width(12.dp)); Text(h.name, Modifier.weight(1f), style = type.titleMedium)
                    if (h.id == id) Icon(Icons.Rounded.Check, "Selected", tint = palette.primary)
                }
            }
        }
    }
    if (rule != null && deleting) Confirm("Delete reminder?", "This schedule will stop on all synced devices.", "Delete", { deleting = false }) { vm.removeReminder(rule) }
}
