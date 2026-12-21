package com.agon.app.ui.screens

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agon.app.R
import com.agon.app.data.*
import com.agon.app.ui.components.*
import com.agon.app.viewmodel.DaymarkViewModel
import kotlin.math.roundToInt

@Composable
fun HomeScreen(vm: DaymarkViewModel, data: DeviceData, day: Long, onDate: (Long) -> Unit, reset: Int, add: () -> Unit, details: (String) -> Unit) {
    val today = vm.today
    var show by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable(reset) { mutableIntStateOf(0) }
    val list = rememberLazyListState()
    var lastReset by rememberSaveable { mutableIntStateOf(reset) }
    LaunchedEffect(reset) { if (lastReset != reset) { filter = 0; list.scrollToItem(0); lastReset = reset } }
    val all = data.book.active
    val (habits, resting) = all.filter { day >= it.since }.partition { it.planned(day, data.monday) }
    fun pending(h: Habit) = h.goalAt(day).target != null && !h.done(day)
    val matching = habits.filter { when (filter) { 1 -> pending(it); 2 -> it.done(day); else -> true } }
    val visible = when (data.sort) {
        "Name" -> matching.sortedBy { it.name.lowercase() }
        "Longest streak" -> matching.sortedByDescending { it.streak(day, today, data.monday) * if (it.scheduleAt(day).weekly) 7 else 1 }
        "Incomplete first" -> matching.sortedByDescending { pending(it) }
        else -> matching
    }
    val feedback = LocalHapticFeedback.current
    val title = when (day - today) { 0L -> "Today"; -1L -> "Yesterday"; 1L -> "Tomorrow"; else -> day.dateText("EEEE") }
    val subtitle = if (day == today) day.dateText("EEEE, MMMM d") else day.dateText("MMMM d, yyyy")
    val night = isNight
    LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 22.dp)) {
        item(key = "day-header") {
            PageTitle(title, subtitle) {
                DayControls(day.date.dayOfMonth, switchTheme = { vm.appearance(if (night) "Light" else "Dark") }) { show = "calendar" }
                AddButton("Add habit", add)
            }
            Spacer(Modifier.height(14.dp))
            WeekStrip(day, data.monday, onDate)
            Spacer(Modifier.height(17.dp))
            DailyBanner(habits, day, day > today, data.monday)
            SectionTitle(when (filter) { 1 -> "To do"; 2 -> "Completed"; else -> "My habits" }, Modifier.padding(top = 14.dp)) {
                if (day == today && resting.isNotEmpty()) TextButton(onClick = { show = "rest" }) { Text("Not due (${resting.size})", style = type.titleSmall) }
                if (day != today) TextButton(onClick = { onDate(today) }) { Text("Today", style = type.titleSmall) }
                Box(Modifier.size(40.dp).clip(CircleShape).clickable { show = "filter" }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Tune, "Filter and sort", Modifier.size(24.dp), tint = if (filter != 0 || data.sort != "Default") palette.primary else palette.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        if (visible.isEmpty()) item(key = "empty") {
            when {
                all.isEmpty() -> EmptyPanel(6, "Start a habit", "Set a reminder, log at your own pace or choose a daily target.", "Add a habit", add)
                habits.isEmpty() && resting.isNotEmpty() && day == today -> {
                    val next = resting.minOf { it.nextPlanned(day, data.monday) }
                    EmptyPanel(17, "Nothing due today", "Your next scheduled day is ${next.dateText("EEEE, MMMM d")}.", "View habits") { show = "rest" }
                }
                habits.isEmpty() -> EmptyPanel(17, "No habits on this day", if (resting.isEmpty()) "This date is before your first habit." else "There’s nothing scheduled for this date.", "Go to today") { onDate(today) }
                else -> EmptyPanel(if (filter == 1) 15 else 6, if (filter == 1) "All caught up" else "Nothing completed yet", "Switch the filter to see your other habits.", "Show all habits") { filter = 0 }
            }
        }
        items(visible, key = { it.id }) { habit ->
            HabitRow(habit, day, today, data.monday, open = { details(habit.id) }) {
                val goal = habit.goalAt(day)
                if (!goal.manual && (habit.done(day) || habit.value(day) >= goal.ceiling)) details(habit.id)
                else {
                    feedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    vm.quick(habit.id, day)
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        if (data.book.hasExamples) item(key = "examples") {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                TextButton(onClick = { show = "samples" }) { Text("Manage starter habits & sample history", style = type.bodySmall, color = palette.onSurfaceVariant) }
            }
        }
    }
    when (show) {
        "rest" -> ActionSheet("Not due today", { show = "" }) {
            Panel {
                resting.sortedBy { it.nextPlanned(day, data.monday) }.forEachIndexed { i, habit ->
                    if (i > 0) InnerLine()
                    val next = habit.nextPlanned(day, data.monday)
                    val sub = if (habit.isRest(day)) "Planned rest  ·  Next: ${next.dateText("EEE, MMM d")}" else "Next: ${next.dateText("EEE, MMM d")}  ·  ${habit.schedule.label}"
                    SettingRow(habit.name, subtitle = sub, onClick = { show = ""; details(habit.id) })
                }
            }
        }
        "calendar" -> ActionSheet("Calendar", { show = "" }) {
            Panel { MonthGrid(day, today, data.monday) { onDate(it); show = "" } }
            BlueButton("Go to today", { onDate(today); show = "" }, Modifier.padding(top = 16.dp))
        }
        "filter" -> ActionSheet("View options", { show = "" }) {
            Segments(listOf("All habits", "To do", "Completed"), filter) { filter = it }
            FieldTitle("Sort by")
            ChoicePanel(listOf("Default", "Name", "Longest streak", "Incomplete first"), data.sort, vm::sort)
            BlueButton("Done", { show = "" }, Modifier.padding(top = 20.dp))
        }
        "samples" -> StarterDialog({ show = "" }, vm::clean)
    }
}

@Composable
private fun Ring(progress: Float, color: Color, track: Color, diameter: Dp, stroke: Dp) {
    val fraction by animateFloatAsState(progress, tween(390), label = "Progress")
    Canvas(Modifier.size(diameter)) {
        val width = stroke.toPx()
        val inset = width / 2f
        drawCircle(track, radius = (size.width - width) / 2f, style = Stroke(width))
        if (fraction > 0f) drawArc(color, -90f, fraction * 360f, false, Offset(inset, inset), Size(size.width-width, size.height-width), style = Stroke(width, cap = StrokeCap.Round))
    }
}

@Composable
private fun DailyBanner(habits: List<Habit>, day: Long, future: Boolean, monday: Boolean) {
    val goals = habits.filter { it.countsAsGoal(day, monday) }
    val total = goals.size
    val done = goals.count { it.done(day) }
    val checkIns = habits.count { it.logged(day) || it.done(day) }
    val fraction = if (total == 0) 0f else done.toFloat() / total
    val shape = RoundedCornerShape(23.dp)
    val night = isNight
    BoxWithConstraints(Modifier.fillMaxWidth().clip(shape).border(.8.dp, glassRim, shape)) {
        val scale = (maxWidth.value / 350f).coerceIn(.75f, 1.1f)
        val density = LocalDensity.current
        val enlarged = density.fontScale > 1.15f
        val dial = scale * density.fontScale.coerceIn(1f, 1.15f)
        val height = (128 * scale).dp
        Crossfade(night, Modifier.matchParentSize(), animationSpec = tween(360), label = "Landscape") { dark ->
            Image(painterResource(if (dark) R.drawable.nightfall else R.drawable.daybreak), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            val shade = if (dark) Color(0x84112466) else Color(0xAA0445B2)
            val overlay = if (enlarged) Brush.horizontalGradient(listOf(shade, shade.copy(alpha = .72f)))
                else Brush.horizontalGradient(0f to shade, .64f to shade, .84f to shade.copy(alpha = 0f))
            Box(Modifier.fillMaxSize().background(overlay))
        }
        Row(Modifier.fillMaxWidth().heightIn(min = height).padding(start = (19*scale).dp, end = 12.dp, top = 15.dp, bottom = 15.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.Center) {
                if (future || total == 0) {
                    val symbol = when { future -> Icons.Rounded.Schedule; habits.any { it.goalAt(day).logOnly } -> Icons.Rounded.Insights; else -> Icons.Rounded.NotificationsNone }
                    Box(Modifier.size((76*scale).dp).background(Color.White.copy(alpha = .15f), CircleShape).border(1.dp, glassRim, CircleShape), contentAlignment = Alignment.Center) {
                        Icon(symbol, null, Modifier.size((34*scale).dp), Color.White)
                    }
                } else {
                    Ring(fraction, Color.White, Color.White.copy(alpha = .35f), (78*dial).dp, (7*dial).dp)
                    val percent = (fraction * 100).roundToInt()
                    Text("$percent%", style = type.titleLarge, fontSize = with(density) { ((if (percent == 100) 19 else 21) * dial).dp.toSp() },
                        lineHeight = with(density) { (26*dial).dp.toSp() }, color = Color.White, maxLines = 1)
                }
            }
            Spacer(Modifier.width((17*scale).dp))
            Column {
                val heading = when { future -> "Upcoming"; total == 0 -> "Daily activity"; else -> "Daily progress" }
                Text(heading, style = type.titleLarge, color = Color.White, fontSize = (20*scale).sp, lineHeight = (26*scale).sp)
                Spacer(Modifier.height((4*scale).dp))
                val sub = when {
                    habits.isEmpty() -> "No habits planned"
                    future -> if (habits.size == 1) "1 habit planned" else "${habits.size} habits planned"
                    total == 0 && checkIns == 0 && habits.any { it.scheduleAt(day).weekly } -> "Flexible this week"
                    total == 0 && checkIns == 0 -> "Check-ins optional"
                    total == 0 -> if (checkIns == 1) "1 check-in" else "$checkIns check-ins"
                    total < habits.size -> if (total == 1) "$done of 1 goal met" else "$done of $total goals met"
                    total == 1 -> "$done of 1 habit done"
                    else -> "$done of $total habits done"
                }
                Text(sub, style = type.labelMedium, fontSize = (14.5f*scale).sp, lineHeight = (20*scale).sp, color = Color.White)
            }
        }
    }
}

@Composable
private fun StreakLabel(label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.habit_flame), "Streak", Modifier.size(15.dp))
        Spacer(Modifier.width(3.dp))
        Text(label, style = type.labelMedium, fontSize = 13.5.sp, color = palette.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun HabitRow(habit: Habit, day: Long, today: Long, monday: Boolean, open: () -> Unit, log: () -> Unit) {
    val art = artwork[habit.icon]
    val schedule = habit.scheduleAt(day)
    val streak = habit.streak(day, today, monday)
    val future = day > today
    val goal = habit.goalAt(day)
    val done = habit.done(day)
    val status = if (future) goal.caption else habit.status(day)
    val stack = compactText || status.length > 19
    val showStreak = streak > 0 && !future
    Panel(onClick = if (future) null else open) {
        Row(Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            HabitBadge(habit.icon, 50.dp)
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(habit.name, style = type.titleMedium, maxLines = if (stack) 2 else 1, overflow = TextOverflow.Ellipsis, color = palette.onSurface)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (goal.kind == Kind.REMINDER && !done) {
                        Icon(Icons.Rounded.NotificationsNone, null, Modifier.size(15.dp), tint = palette.onSurfaceVariant)
                        Spacer(Modifier.width(3.dp))
                    }
                    Text(status, Modifier.weight(1f, fill = false), style = type.labelMedium,
                        fontSize = 13.5.sp, color = palette.onSurfaceVariant, maxLines = if (stack) 3 else 1, overflow = TextOverflow.Ellipsis)
                    if (showStreak && !stack) {
                        Box(Modifier.padding(horizontal = 8.dp).size(3.dp).background(palette.outline.copy(alpha = .66f), CircleShape))
                        StreakLabel(schedule.streakLabel(streak))
                    }
                }
                if (showStreak && stack) StreakLabel(schedule.streakLabel(streak))
                if (schedule.mode != RepeatMode.DAILY) {
                    Text(if (schedule.weekly && !future) habit.weekProgress(day, monday) else schedule.label,
                        Modifier.padding(top = 2.dp), style = type.labelSmall, color = palette.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(5.dp))
            val mark = goal.kind == Kind.REMINDER && !done && !future
            val atLimit = goal.logOnly && habit.value(day) >= goal.ceiling
            val description = when {
                future -> "Upcoming"
                done && goal.manual -> "Undo ${habit.name}"
                done || atLimit -> "Edit progress for ${habit.name}"
                mark -> "Mark ${habit.name} as done"
                goal.manual -> "Complete ${habit.name}"
                else -> "Add ${goal.step.pretty()} to ${habit.name}"
            }
            Box(Modifier.size(if (mark && !stack) 84.dp else 48.dp, 48.dp).clip(CircleShape).clickable(enabled = !future, role = Role.Button, onClick = log)
                .semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
                when {
                    future -> Icon(Icons.Rounded.Schedule, null, Modifier.size(26.dp), tint = palette.outline)
                    mark && stack -> Box(Modifier.size(40.dp).background(palette.primaryContainer, CircleShape), contentAlignment = Alignment.Center) { TickGlyph(palette.onPrimaryContainer) }
                    mark -> Text("Mark done", Modifier.background(palette.primaryContainer, CircleShape).padding(horizontal = 8.dp, vertical = 8.dp),
                        style = type.labelSmall, color = palette.onPrimaryContainer, fontWeight = FontWeight.SemiBold)
                    done -> Box(Modifier.size(40.dp).background(Brush.verticalGradient(listOf(lerp(art.accent, Color.White, .15f), art.accent)), CircleShape)
                        .border(.7.dp, glassRim, CircleShape), contentAlignment = Alignment.Center) { TickGlyph(Color.White) }
                    goal.logOnly -> Box(Modifier.size(40.dp).background(art.accent.copy(alpha = .13f), CircleShape), contentAlignment = Alignment.Center) {
                        if (atLimit) Icon(Icons.Rounded.Edit, null, Modifier.size(19.dp), tint = art.accent) else PlusGlyph(art.accent)
                    }
                    else -> {
                        Ring(habit.ratio(day), art.accent, art.accent.copy(alpha = .15f), 40.dp, 3.5.dp)
                        PlusGlyph(art.accent)
                    }
                }
            }
        }
    }
}
