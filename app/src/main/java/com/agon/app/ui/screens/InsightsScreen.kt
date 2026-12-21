package com.agon.app.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.agon.app.R
import com.agon.app.data.*
import com.agon.app.ui.components.*
import kotlin.math.roundToInt

@Composable
fun InsightsScreen(book: Book, today: Long, monday: Boolean, openDay: (Long) -> Unit, progress: (String, Int) -> Unit) {
    var period by rememberSaveable { mutableIntStateOf(0) }
    val length = if (period == 0) 7 else 30
    val dates = ((today - length + 1)..today).toList()
    val habits = book.active.filter { it.showStreak(today) }
    val goals = habits.filter { it.goalAt(today).target != null }
    val totals = dates.map { day -> goals.count { it.countsAsGoal(day, monday) } }
    val hasGoals = totals.sum() > 0
    val numbers = dates.map { day ->
        if (hasGoals) goals.count { it.countsAsGoal(day, monday) && it.done(day) }
        else habits.count { it.streakDay(day, today) }
    }
    val sorted = habits.sortedByDescending { it.streak(today, today, monday) * if (it.schedule.weekly) 7 else 1 }
    val emptyPeriod = !hasGoals && numbers.none { it > 0 }
    val rate = if (!hasGoals) 0 else (100.0 * numbers.sum() / totals.sum()).roundToInt()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
        item {
            PageTitle("Insights", "${dates.first().dateText("MMM d")} – ${today.dateText("MMM d, yyyy")}")
            Spacer(Modifier.height(20.dp))
        }
        if (habits.isEmpty()) {
            item {
                if (book.active.isEmpty()) EmptyPanel(15, "Your progress lives here", "Add a habit on the Today tab to start tracking your activity.")
                else EmptyPanel(10, "Reminders only", "Check-ins are optional. Mark a reminder done to see your history here.")
            }
        } else {
            item {
                Segments(listOf("Last 7 days", "Last 30 days"), period) { period = it }
                Spacer(Modifier.height(16.dp))
                if (emptyPeriod) {
                    EmptyPanel(8, "Your activity", "Check-ins and logs will appear here. Tap a habit below to see its full history.")
                } else Panel {
                    Column(Modifier.padding(18.dp)) {
                        Text(if (hasGoals) "Completion rate" else "Activity", style = type.titleSmall, color = palette.onSurfaceVariant)
                        Text(if (hasGoals) "$rate%" else numbers.count { it > 0 }.dayCount(), style = type.displayMedium)
                        Text(if (hasGoals) "${numbers.sum()} of ${totals.sum()} scheduled goals met" else "Days with a log or check-in", style = type.bodyMedium, color = palette.onSurfaceVariant)
                        Spacer(Modifier.height(22.dp))
                        Row(Modifier.fillMaxWidth().height(126.dp), horizontalArrangement = Arrangement.spacedBy(if (length == 7) 8.dp else 3.dp)) {
                            dates.forEachIndexed { i, d ->
                                val max = if (hasGoals) totals[i] else numbers.max()
                                val ratio = if (max == 0) 0f else numbers[i].toFloat() / max
                                val fill by animateFloatAsState(ratio, label = "Day rate")
                                val label = if (hasGoals) "${numbers[i]} of ${totals[i]} goals" else "${numbers[i]} check-ins"
                                Box(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).clickable(onClickLabel = "View this day") { openDay(d) }
                                    .semantics { contentDescription = "${d.dateText("MMM d")}: $label" }, contentAlignment = Alignment.BottomCenter) {
                                    Box(Modifier.fillMaxWidth(if (length == 7) .65f else 1f).fillMaxHeight().clip(CircleShape)
                                        .background(if (totals[i] > 0) palette.surfaceVariant else Color.Transparent)) {
                                        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(fill).clip(CircleShape).background(Brush.verticalGradient(listOf(palette.primary.copy(alpha = .72f), palette.primary))))
                                    }
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            if (length == 7) dates.forEach { d -> Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Text(d.dateText("EEE"), style = type.labelSmall, color = if (d == today) palette.primary else palette.onSurfaceVariant) } }
                            else listOf(0, 7, 14, 21, 29).forEach { Text(dates[it].dateText("MMM d"), color = palette.onSurfaceVariant, style = type.labelSmall) }
                        }
                    }
                }
                if (!emptyPeriod) Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val top = sorted.first()
                    val streak = top.streak(today, today, monday)
                    if (!hasGoals && streak == 0) StatCard(Modifier.weight(1f), 8, "Habits tracked", habits.size.toString())
                    else StatCard(Modifier.weight(1f), 9, "Top streak", top.schedule.streakLabel(streak))
                    if (hasGoals) StatCard(Modifier.weight(1f), 17, "Perfect days", dates.indices.count { totals[it] > 0 && totals[it] == numbers[it] }.toString())
                    else StatCard(Modifier.weight(1f), 17, "Check-ins", numbers.sum().toString())
                }
                SectionTitle(if (hasGoals) "Consistency" else "Habit progress", Modifier.padding(top = 14.dp, bottom = 6.dp)) {
                    Text("$length-day view", style = type.labelMedium, color = palette.onSurfaceVariant)
                }
            }
            items(sorted, key = { it.id }) { h ->
                val trend = remember(h, today, length, monday) { HabitTrend(h, today, length, monday) }
                val score = if (trend.goal.target != null) h.consistency(today, length, monday) else null
                val streak = h.streak(today, today, monday)
                Panel(onClick = { progress(h.id, length) }) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        HabitBadge(h.icon, 46.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(h.name, style = type.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val label = when {
                                trend.goal.logOnly -> "Log only · No target"
                                score == null -> "Optional check-ins"
                                else -> "Best: ${h.schedule.streakLabel(h.best(today, monday))}"
                            }
                            Text(label, color = palette.onSurfaceVariant, style = type.bodySmall)
                            if (h.schedule.weekly) Text(h.weekProgress(today, monday), style = type.labelSmall, color = palette.primary)
                        }
                        if (streak > 0) {
                            Image(painterResource(R.drawable.habit_flame), null, Modifier.size(18.dp))
                            Spacer(Modifier.width(5.dp)); Text(h.schedule.streakLabel(streak), style = type.titleSmall)
                        }
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "View progress for ${h.name}", Modifier.size(19.dp), tint = palette.outline)
                    }
                    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        val summary = when {
                            score == null && trend.entries.isEmpty() -> "No entries this period"
                            score == null -> trend.checkInCount
                            score.scheduled == 0 -> "No scheduled days yet"
                            else -> "${score.kept} of ${score.scheduled} scheduled days"
                        }
                        Text(summary, Modifier.weight(1f), style = type.bodySmall, color = palette.onSurfaceVariant)
                        if (score != null) score.percent?.let { Text("$it%", style = type.titleSmall) }
                        else trend.averageLabel?.let { Text("Avg. $it", Modifier.widthIn(max = 170.dp), style = type.titleSmall, textAlign = TextAlign.End) }
                    }
                    if (trend.values.isNotEmpty()) {
                        ValuePlot(trend, Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(34.dp), compact = true)
                    } else if (score != null || trend.entries.isNotEmpty()) {
                        Row(Modifier.padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            dates.forEach { day ->
                                val color = when {
                                    h.isRest(day) -> palette.primaryContainer
                                    h.streakDay(day, today) -> artwork[h.icon].accent
                                    score != null && h.countsAsGoal(day, monday) -> palette.surfaceContainer
                                    else -> Color.Transparent
                                }
                                Box(Modifier.weight(1f).height(6.dp).background(color, CircleShape))
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                Spacer(Modifier.height(10.dp))
            }
            item { Footnote(if (hasGoals) "Only scheduled goals count toward completion. Tap a habit to see its history and trends."
                else "Tap a habit for its history. Only recorded values count toward averages.") }
        }
    }
}

@Composable
fun HabitProgressScreen(habit: Habit, today: Long, monday: Boolean, initialEnd: Long, month: Boolean,
                        back: () -> Unit, openDay: (Long) -> Unit) {
    var period by rememberSaveable { mutableIntStateOf(if (month) 1 else 0) }
    var end by rememberSaveable { mutableLongStateOf(initialEnd.coerceAtMost(today)) }
    val length = if (period == 0) 7 else 30
    val trend = remember(habit, end, length, monday) { HabitTrend(habit, end, length, monday) }
    val previous = remember(trend) { HabitTrend(habit, trend.first - 1, length, monday, trend.goal) }
    val goal = trend.goal
    val accent = artwork[habit.icon].accent
    Column(Modifier.fillMaxSize()) {
        PageBar("Habit progress", back, if (end < today) "Today" else null, onAction = { end = today })
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 30.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    HabitBadge(habit.icon, 54.dp)
                    Column(Modifier.padding(start = 14.dp)) {
                        Text(habit.name, style = type.headlineMedium)
                        val mode = when {
                            goal.logOnly -> "Log only · No target"
                            goal.kind == Kind.REMINDER -> "Reminder only · Optional check-ins"
                            goal.manual -> "Yes / No · ${habit.scheduleAt(end).label}"
                            else -> "Goal · ${goal.caption}"
                        }
                        Text(mode, style = type.bodyMedium, color = palette.onSurfaceVariant)
                    }
                }
                Segments(listOf("7 days", "30 days"), period) { period = it }
                Panel(Modifier.padding(top = 14.dp)) {
                    Row(Modifier.padding(horizontal = 4.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { end -= length }, enabled = trend.first > habit.since) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous period")
                        }
                        val first = trend.first.dateText(if (trend.first.date.year == end.date.year) "MMM d" else "MMM d, yyyy")
                        Text("$first – ${end.dateText("MMM d, yyyy")}", Modifier.weight(1f), style = type.titleSmall, textAlign = TextAlign.Center)
                        IconButton(onClick = { end = minOf(today, end + length) }, enabled = end < today) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next period")
                        }
                    }
                    InnerLine(0.dp)
                    Column(Modifier.padding(16.dp)) {
                        if (goal.manual) {
                            if (goal.target != null || trend.entries.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                                Metric(if (goal.target == null) "Check-ins" else "Completed", trend.entries.size.dayCount())
                                VerticalDivider(Modifier.height(36.dp), color = palette.outlineVariant)
                                Metric("Last check-in", trend.entries.lastOrNull()?.dateText("MMM d") ?: "—")
                            }
                            CheckInGrid(trend, monday, openDay)
                        } else if (trend.averageLabel != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Metric("Average", trend.averageLabel)
                                VerticalDivider(Modifier.height(36.dp), color = palette.outlineVariant)
                                if (trend.total != null) Metric("Total", trend.format(trend.total))
                                else Metric("Latest", trend.format(trend.values.values.last()))
                            }
                            ValuePlot(trend, Modifier.fillMaxWidth().padding(top = 16.dp).height(146.dp), openDay = openDay)
                            val n = trend.values.size
                            val count = if (n == 1) "1 recorded value" else "$n recorded values"
                            Text(if (trend.targets.isNotEmpty()) "$count   ·   Dashed line: goal" else "Based on $count",
                                Modifier.padding(top = 10.dp), style = type.bodySmall, color = palette.onSurfaceVariant)
                        } else {
                            Text("No values recorded", style = type.titleMedium)
                            Text(if (goal.logOnly) "Log at your own pace. Days without a value are left blank." else "Values you record in this period will appear here.",
                                Modifier.padding(top = 6.dp), style = type.bodyMedium, color = palette.onSurfaceVariant)
                        }
                        val previousDays = minOf(length, (previous.end - habit.since + 1).toInt())
                        val reference = when {
                            previousDays < 1 || previous.entries.isEmpty() -> null
                            goal.manual -> "Previous ${previousDays.dayCount()}: ${previous.checkInCount}"
                            previous.averageLabel != null -> "Previous $previousDays-day average: ${previous.averageLabel}"
                            else -> null
                        }
                        if (trend.goals.isNotEmpty()) {
                            val unit = if (trend.goals.size == 1) "goal" else "goals"
                            val ongoing = today in trend.goals && !habit.done(today)
                            Text("${trend.met} of ${trend.goals.size} $unit met" + if (ongoing) " · Today in progress" else "",
                                Modifier.padding(top = 10.dp), style = type.labelMedium)
                        }
                        if (reference != null) Text(reference, Modifier.padding(top = 6.dp), style = type.bodySmall, color = palette.onSurfaceVariant)
                    }
                }
                SectionTitle("History", Modifier.padding(top = 12.dp, bottom = 6.dp)) {
                    TextButton(onClick = { openDay(end) }) {
                        Text(if (end == today) "View today" else "View ${end.dateText("MMM d")}", style = type.titleSmall)
                    }
                }
                if (trend.history.isEmpty()) Panel {
                    Text(if (goal.kind == Kind.REMINDER) "Check-ins are optional. Dates you mark done will appear here." else "No entries in this period.",
                        Modifier.padding(16.dp), color = palette.onSurfaceVariant, style = type.bodyMedium)
                }
            }
            itemsIndexed(trend.history, key = { _, day -> day }) { i, day ->
                val top = if (i == 0) 21.dp else 0.dp
                val bottom = if (i == trend.history.lastIndex) 21.dp else 0.dp
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(top, top, bottom, bottom)).background(palette.surface).clickable { openDay(day) }) {
                    if (i > 0) InnerLine()
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 17.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (habit.isRest(day)) Icon(Icons.Rounded.Bedtime, null, Modifier.size(14.dp), tint = palette.primary)
                        else Box(Modifier.size(10.dp).background(if (habit.logged(day) || habit.done(day) || day in trend.values) accent else palette.surfaceContainer, CircleShape))
                        Spacer(Modifier.width(10.dp))
                        Text(if (day == today) "Today, ${day.dateText("MMM d")}" else day.dateText("EEE, MMM d"), style = type.labelMedium)
                        Text(trend.label(day), Modifier.weight(1f).padding(start = 6.dp), style = type.labelMedium,
                            textAlign = TextAlign.End, color = palette.onSurfaceVariant)
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(19.dp), tint = palette.outline)
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.Metric(label: String, value: String) {
    Column(Modifier.weight(1f).padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = type.bodySmall, color = palette.onSurfaceVariant)
        Text(value, Modifier.padding(top = 3.dp), style = if (value.length > 12) type.titleMedium else type.titleLarge, textAlign = TextAlign.Center)
    }
}

@Composable
private fun CheckInGrid(trend: HabitTrend, monday: Boolean, openDay: (Long) -> Unit) {
    val accent = artwork[trend.habit.icon].accent
    val start = if (trend.length == 7) trend.first else trend.first.weekFirst(monday)
    Row(Modifier.padding(top = 16.dp, bottom = 6.dp)) {
        repeat(7) { i -> Text((start + i).dateText("EEE"), Modifier.weight(1f), style = type.labelSmall, color = palette.onSurfaceVariant, textAlign = TextAlign.Center) }
    }
    for (week in start..trend.end step 7L) {
        Row {
            repeat(7) { i ->
                val day = week + i
                val checked = day in trend.entries
                Box(Modifier.weight(1f).height(40.dp), contentAlignment = Alignment.Center) {
                    if (day >= trend.first && day <= trend.end) {
                        val active = day >= trend.habit.since
                        Box(Modifier.size(34.dp).clip(CircleShape).background(if (checked) accent else Color.Transparent)
                            .clickable(enabled = active) { openDay(day) }.semantics { contentDescription = "${day.dateText("MMMM d")}: ${trend.label(day)}" },
                            contentAlignment = Alignment.Center) {
                            if (trend.habit.isRest(day)) Icon(Icons.Rounded.Bedtime, null, Modifier.size(16.dp), tint = palette.primary)
                            else Text(day.date.dayOfMonth.toString(), style = type.labelMedium,
                                color = if (checked) Color.White else if (active) palette.onSurfaceVariant else palette.outline.copy(alpha = .45f))
                        }
                    }
                }
            }
        }
    }
    val note = when {
        trend.entries.isEmpty() -> "Tap a date to review it or add a check-in."
        trend.goal.kind == Kind.REMINDER -> "Highlighted dates are optional check-ins."
        else -> "Highlighted dates are completed days."
    }
    Text(note, Modifier.padding(top = 8.dp), style = type.bodySmall, color = palette.onSurfaceVariant)
}

@Composable
fun ValuePlot(trend: HabitTrend, modifier: Modifier, compact: Boolean = false, openDay: ((Long) -> Unit)? = null) {
    val percent = trend.goal.kind == Kind.PERCENT
    val accent = artwork[trend.habit.icon].accent
    val ink = palette.onSurfaceVariant
    val grid = palette.outlineVariant
    val surface = palette.surface
    val peak = if (percent) 100.0 else maxOf(trend.values.values.maxOrNull() ?: 0.0, trend.targets.values.maxOrNull() ?: 0.0)
    val suffix = if (percent) "%" else ""
    Row(modifier) {
        if (!compact) Column(Modifier.fillMaxHeight().padding(end = 8.dp, bottom = 22.dp), verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.End) {
            Text(if (peak > 0) peak.pretty() + suffix else "", style = type.labelSmall, color = ink)
            Text(if (peak > 0) (peak / 2).pretty() + suffix else "", style = type.labelSmall, color = ink)
            Text("0$suffix", style = type.labelSmall, color = ink)
        }
        Column(Modifier.weight(1f)) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Canvas(Modifier.fillMaxSize().padding(vertical = if (compact) 3.dp else 8.dp)) {
                    val step = size.width / trend.length
                    fun y(value: Double) = if (peak == 0.0) size.height else size.height * (1f - (value / peak).toFloat())
                    if (!compact) repeat(3) { i ->
                        val line = i * size.height / 2
                        drawLine(grid, Offset(0f, line), Offset(size.width, line), .75.dp.toPx())
                    }
                    val bar = minOf(if (compact) 10.dp.toPx() else 25.dp.toPx(), step * .66f)
                    val fill = Brush.verticalGradient(listOf(accent.copy(alpha = .7f), accent))
                    val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
                    var last: Offset? = null
                    trend.dates.forEachIndexed { index, date ->
                        val x = step * (index + .5f)
                        val value = trend.values[date]
                        if (value != null) {
                            val point = Offset(x, y(value))
                            if (percent) {
                                last?.let { drawLine(accent, it, point, (if (compact) 1.8.dp else 3.dp).toPx(), StrokeCap.Round) }
                                last = point
                            } else if (value > 0) {
                                val height = (size.height - point.y).coerceAtLeast(2.dp.toPx())
                                drawRoundRect(fill, Offset(x - bar / 2, size.height - height), Size(bar, height), CornerRadius(bar * .32f))
                            }
                        } else last = null
                        if (!compact) trend.targets[date]?.let { target ->
                            drawLine(ink, Offset(step * index, y(target)), Offset(step * (index + 1), y(target)), 1.4.dp.toPx(), pathEffect = dash)
                        }
                    }
                    trend.values.forEach { (date, value) ->
                        if (percent || value == 0.0) {
                            val point = Offset(step * (date - trend.first + .5f), y(value))
                            val radius = minOf(step * .36f, if (compact) 2.5.dp.toPx() else 4.5.dp.toPx())
                            if (!compact) drawCircle(surface, radius + 1.5.dp.toPx(), point)
                            drawCircle(accent, radius, point)
                        }
                    }
                }
                if (openDay != null) Row(Modifier.fillMaxSize()) {
                    trend.dates.forEach { day ->
                        Box(Modifier.weight(1f).fillMaxHeight().clickable(enabled = day >= trend.habit.since) { openDay(day) }
                            .semantics { contentDescription = "${day.dateText("MMMM d")}: ${trend.label(day)}" })
                    }
                }
            }
            if (!compact) Row(Modifier.fillMaxWidth().height(22.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                if (trend.length == 7) trend.dates.forEach { d -> Text(d.dateText("EEE"), Modifier.weight(1f), textAlign = TextAlign.Center, style = type.labelSmall, color = ink) }
                else listOf(0, 10, 20, 29).forEach { i -> Text(trend.dates[i].dateText("MMM d"), style = type.labelSmall, color = ink) }
            }
        }
    }
}
