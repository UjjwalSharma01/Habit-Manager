package com.agon.app.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agon.app.data.*
import com.agon.app.ui.components.*
import com.agon.app.viewmodel.DaymarkViewModel
import kotlinx.coroutines.launch

@Composable
fun HabitDetailsScreen(vm: DaymarkViewModel, data: DeviceData, habit: Habit, initialDay: Long, back: () -> Unit,
                       edit: () -> Unit, progress: (Long) -> Unit, reminder: (String?) -> Unit) {
    val today = vm.today
    var day by rememberSaveable(habit.id) { mutableLongStateOf(initialDay.coerceIn(minOf(habit.since, today), today)) }
    var input by rememberSaveable { mutableStateOf(false) }
    var planningRest by rememberSaveable { mutableStateOf(false) }
    val resting = habit.isRest(day)
    val nextRest = habit.restDays.keys.filter { it >= today && habit.isRest(it) }.minOrNull()
    val rules = data.book.rules.filter { it.habitId == habit.id }
    val goal = habit.goalAt(day)
    val schedule = habit.scheduleAt(day)
    val accent = artwork[habit.icon].accent
    val value = habit.value(day)
    val complete = habit.done(day)
    val reminderOnly = goal.kind == Kind.REMINDER
    val logged = habit.logged(day)
    val stamp = when (day) { today -> "Today"; today-1 -> "Yesterday"; else -> day.dateText("EEE") }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val selectDay: (Long) -> Unit = { next ->
        day = next
        scope.launch { list.animateScrollToItem(0) }
    }
    Column(Modifier.fillMaxSize()) {
        PageBar("Habit details", back, "Edit", onAction = edit)
        LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(bottom = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    HabitBadge(habit.icon, 64.dp)
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(habit.name, style = type.headlineMedium)
                        val description = when {
                            reminderOnly -> goal.caption
                            goal.logOnly -> "Log only  ·  No target"
                            schedule.mode != RepeatMode.DAILY -> "Per check-in  ·  ${goal.caption}"
                            else -> "Daily goal  ·  ${goal.caption}"
                        }
                        Text(description, style = type.bodyMedium, color = palette.onSurfaceVariant)
                        if (schedule.mode != RepeatMode.DAILY) Text(schedule.label, style = type.labelMedium, color = palette.primary)
                    }
                }
                Panel {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { day-- }, enabled = day > habit.since) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous day") }
                        Text("$stamp, ${day.dateText(if (day.date.year == today.date.year) "MMM d" else "MMM d, yyyy")}", Modifier.weight(1f), textAlign = TextAlign.Center, style = type.titleSmall)
                        IconButton(onClick = { day++ }, enabled = day < today) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next day") }
                    }
                    HorizontalDivider(color = palette.outlineVariant, thickness = .6.dp)
                    Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (schedule.weekly && habit.weekTarget(day, data.monday) > 0) {
                            val hits = habit.weekHits(day, data.monday)
                            Text(habit.weekProgress(day, data.monday), style = type.titleSmall)
                            if (goal.target == null) Spacer(Modifier.height(14.dp))
                            else Row(Modifier.fillMaxWidth(.7f).padding(top = 9.dp, bottom = 18.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                repeat(habit.weekTarget(day, data.monday)) { i -> Box(Modifier.weight(1f).height(6.dp).background(if (i < hits) accent else palette.surfaceVariant, CircleShape)) }
                            }
                        }
                        if (!habit.canCheckIn(day, data.monday)) {
                            Icon(if (resting) Icons.Rounded.Bedtime else Icons.Rounded.EventAvailable, null, Modifier.size(32.dp), tint = palette.primary)
                            Text(when { resting -> "Planned rest day"; schedule.weekly -> "Week complete"; else -> "Rest day" }, Modifier.padding(vertical = 6.dp), style = type.titleLarge)
                            val next = habit.nextPlanned(day, data.monday)
                            Text("Next: ${next.dateText("EEEE, MMM d")}", style = type.bodyMedium, color = palette.onSurfaceVariant)
                            if (resting) TextButton(onClick = { vm.planRest(habit.id, mapOf(day to false)) }) { Text("Remove rest day") }
                        } else if (goal.manual) {
                            Box(Modifier.size(62.dp).clip(CircleShape).background(if (complete) accent else accent.copy(alpha = .15f))
                                .clickable(role = Role.Button) { vm.quick(habit.id, day) }
                                .semantics { contentDescription = if (complete) "Undo ${habit.name}" else "Complete ${habit.name}" }, contentAlignment = Alignment.Center) {
                                when {
                                    complete -> TickGlyph(Color.White, 28.dp, 4.dp)
                                    reminderOnly -> Icon(Icons.Rounded.NotificationsNone, null, Modifier.size(32.dp), tint = accent)
                                    else -> PlusGlyph(accent, 24.dp, 3.dp)
                                }
                            }
                            Text(when { complete -> "Completed"; reminderOnly -> "Check-in optional"; else -> "Not done yet" }, Modifier.padding(top = 10.dp), style = type.titleLarge)
                            TextButton(onClick = { vm.quick(habit.id, day) }) { Text(if (complete) "Undo check-in" else "Mark as done") }
                        } else {
                            var slider by remember(day, value) { mutableFloatStateOf(value.toFloat()) }
                            val amount = when {
                                goal.logOnly && (!logged || habit.checkOnly(day)) && slider == 0f -> "—"
                                goal.kind == Kind.PERCENT -> "${slider.toDouble().pretty()}%"
                                else -> value.pretty()
                            }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { vm.record(habit.id, day, -goal.step, true) }, enabled = value > 0,
                                    modifier = Modifier.background(accent.copy(alpha = .13f), CircleShape)) {
                                    Icon(Icons.Rounded.Remove, "Subtract ${goal.step.pretty()}", tint = accent)
                                }
                                Column(Modifier.weight(1f).clip(cardShape).clickable { input = true }.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(amount, style = type.displayMedium, fontSize = when { amount.length > 10 -> 19.sp; amount.length > 6 -> 23.sp; else -> 35.sp }, textAlign = TextAlign.Center)
                                    val caption = when {
                                        habit.checkOnly(day) -> "Checked in"
                                        goal.logOnly -> goal.unit.ifBlank { if (logged) "Logged" else "No log yet" }
                                        else -> "of ${goal.caption}"
                                    }
                                    Text(caption, style = type.bodyMedium, color = palette.onSurfaceVariant, textAlign = TextAlign.Center)
                                }
                                IconButton(onClick = { vm.record(habit.id, day, goal.step, true) }, enabled = value < goal.ceiling,
                                    modifier = Modifier.background(accent, CircleShape)) { Icon(Icons.Rounded.Add, "Add ${goal.step.pretty()}", tint = Color.White) }
                            }
                            if (goal.kind == Kind.PERCENT) {
                                Slider(value = slider, onValueChange = { slider = kotlin.math.round(it) }, valueRange = 0f..100f,
                                    modifier = Modifier.semantics { contentDescription = "Percentage for ${habit.name}" },
                                    onValueChangeFinished = { vm.record(habit.id, day, slider.toDouble()) },
                                    colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent))
                            } else if (!goal.logOnly) {
                                val fraction by animateFloatAsState(habit.ratio(day), label = "Progress")
                                Box(Modifier.fillMaxWidth().padding(vertical = 16.dp).height(9.dp).clip(CircleShape).background(accent.copy(alpha = .14f))) {
                                    Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(accent, CircleShape))
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                TextButton(onClick = { input = true }) { Text(if (goal.logOnly) "Log value" else "Set value", style = type.titleSmall) }
                                if (goal.logOnly) {
                                    if (logged) TextButton(onClick = { vm.record(habit.id, day, null) }) { Text("Clear log", style = type.titleSmall, color = palette.error) }
                                    else if (day == today) TextButton(onClick = edit) { Text("Set target", style = type.titleSmall) }
                                } else TextButton(onClick = { vm.record(habit.id, day, if (complete) null else goal.target) }) {
                                    Text(if (complete) "Reset progress" else "Mark as done", style = type.titleSmall, color = if (complete) palette.error else palette.primary)
                                }
                            }
                        }
                    }
                    InnerLine()
                    SettingRow("Progress", Icons.Rounded.Insights, subtitle = "History & trends", onClick = { progress(day) }) {
                        val preview = remember(habit, day, data.monday) { HabitTrend(habit, day, 7, data.monday) }
                        if (preview.values.isNotEmpty()) ValuePlot(preview, Modifier.width(72.dp).height(30.dp), compact = true)
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.padding(start = 8.dp).size(21.dp), tint = palette.outline)
                    }
                    InnerLine(60.dp)
                    SettingRow("Plan rest days", Icons.Rounded.Bedtime, Color(0xFF6476DF),
                        value = nextRest?.let { if (it == today) "Today" else it.dateText("MMM d") }, onClick = { planningRest = true })
                }
                val scored = goal.target != null && habit.goalAt(today).target != null
                val streak = habit.streak(today, today, data.monday)
                if (scored || streak > 0) {
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatCard(Modifier.weight(1f), 9, if (habit.goalAt(today).logOnly) "Logging streak" else "Current streak", habit.schedule.streakLabel(streak))
                        StatCard(Modifier.weight(1f), if (scored) 15 else 17, "Best streak", habit.schedule.streakLabel(habit.best(today, data.monday)))
                    }
                }
                if (scored) {
                    Panel(Modifier.padding(top = 12.dp)) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Consistency", style = type.titleMedium)
                            for (days in listOf(7, 30)) {
                                val score = habit.consistency(today, days, data.monday)
                                val fill by animateFloatAsState((score.percent ?: 0) / 100f, label = "Consistency")
                                Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(days.dayCount(), Modifier.width(64.dp), style = type.labelMedium, color = palette.onSurfaceVariant)
                                    Box(Modifier.weight(1f).height(8.dp).clip(CircleShape).background(palette.surfaceVariant)) {
                                        Box(Modifier.fillMaxHeight().fillMaxWidth(fill).background(accent, CircleShape))
                                    }
                                    if (score.scheduled == 0) Text("No days yet", Modifier.padding(start = 10.dp), style = type.bodySmall, color = palette.onSurfaceVariant)
                                    else {
                                        Text("${score.kept}/${score.scheduled}", Modifier.width(55.dp), textAlign = TextAlign.End, style = type.bodySmall, color = palette.onSurfaceVariant)
                                        Text("${score.percent}%", Modifier.width(52.dp), textAlign = TextAlign.End, style = type.titleSmall)
                                    }
                                }
                            }
                            Text("One miss pauses your streak. Two in a row reset it. Rest days never count against you.",
                                Modifier.padding(top = 12.dp), style = type.bodySmall, color = palette.onSurfaceVariant)
                        }
                    }
                }
            }
            item {
                SectionTitle("Reminders", Modifier.padding(top = 12.dp)) { TextButton(onClick = { reminder(null) }) { Text("Add", style = type.labelLarge) } }
                Panel {
                    if (rules.isEmpty()) SettingRow("Add a reminder", Icons.Rounded.NotificationsNone, Color(0xFFFF9939), onClick = { reminder(null) })
                    rules.forEachIndexed { i, rule ->
                        if (i > 0) InnerLine()
                        val status = when {
                            !rule.enabled -> "Off"
                            !rule.schedule.overlaps(habit.schedule) -> "No match"
                            rule.schedule.mutedBy(data.alerts.quiet) -> "Muted"
                            else -> "On"
                        }
                        SettingRow(rule.schedule.labelFor(habit.schedule), subtitle = if (rule.schedule.limited) rule.schedule.window.label else null,
                            value = status, onClick = { reminder(rule.id) })
                    }
                }
            }
            item {
                SectionTitle("History", Modifier.padding(top = 12.dp)) {
                    if (day != today) TextButton(onClick = { selectDay(today) }) { Text("Today") }
                }
                Panel { MonthGrid(day, today, data.monday, habit, onSelect = selectDay) }
                Footnote(when {
                    habit.restDays.any { (date, _) -> habit.isRest(date) } -> "Moons mark planned rest days. Tap a date to review your history or remove a rest day."
                    schedule.mode != RepeatMode.DAILY -> "Shaded dates have a check-in. Days off are dimmed and don’t break your streak."
                    goal.logOnly -> "Shaded dates have a log. Tap a date to view or edit the value."
                    reminderOnly -> "Shaded dates are the days you marked done. Tap a date to change it."
                    else -> "Tap a date to view or edit that day’s progress. Shaded dates are complete; a dot shows partial progress."
                })
            }
        }
    }
    if (input) ValueDialog(goal, value, { input = false }) { vm.record(habit.id, day, it); input = false }
    if (planningRest) {
        var changes by rememberSaveable { mutableStateOf(emptyMap<Long, Boolean>()) }
        ActionSheet("Plan rest days", { planningRest = false }) {
            Text("Tap dates to add or remove rest days for ${habit.name}. Reminders pause and your streak stays intact.",
                style = type.bodyMedium, color = palette.onSurfaceVariant)
            Panel(Modifier.padding(top = 14.dp)) {
                MonthGrid(day, today, data.monday, habit, changes) { date ->
                    changes = if (date in changes) changes - date else changes + (date to !habit.isRest(date))
                }
            }
            Footnote("Moons mark rest days. Completed dates and days off are dimmed.")
            BlueButton("Save rest days", { vm.planRest(habit.id, changes); planningRest = false }, enabled = changes.isNotEmpty())
        }
    }
}

@Composable
fun StatCard(modifier: Modifier, icon: Int, label: String, value: String) {
    Panel(modifier) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(artwork[icon].image), null, Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp)); Text(label, style = type.labelSmall, color = palette.onSurfaceVariant)
            }
            Text(value, Modifier.padding(top = 6.dp), style = type.headlineSmall)
        }
    }
}

@Composable
private fun ValueDialog(goal: Goal, value: Double, close: () -> Unit, save: (Double) -> Unit) {
    var text by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(value.pretty(), selection = TextRange(0, value.pretty().length)))
    }
    val result = text.text.amount()?.takeIf { it <= goal.ceiling }
    val focus = remember { FocusRequester() }
    ActionSheet(if (goal.logOnly) "Log value" else "Set progress", close) {
        Panel {
            Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicTextField(text, onValueChange = { if (decimalInput(it.text)) text = it },
                    modifier = Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = "Amount" },
                    singleLine = true, textStyle = type.headlineLarge.copy(color = palette.onSurface), cursorBrush = SolidColor(palette.primary),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { result?.let(save) }))
                Text(if (goal.kind == Kind.PERCENT) "%" else goal.unit, style = type.titleMedium, color = palette.onSurfaceVariant)
            }
        }
        if (result == null && text.text.isNotEmpty()) Text("Use a value between 0 and ${goal.ceiling.pretty()}.", Modifier.padding(8.dp), style = type.bodySmall, color = palette.error)
        else Footnote(if (goal.logOnly) "Any value, including zero, counts as a log." else "Target: ${goal.caption}")
        BlueButton("Save", { result?.let(save) }, Modifier.padding(top = 8.dp), enabled = result != null)
        LaunchedEffect(Unit) { focus.requestFocus() }
    }
}
