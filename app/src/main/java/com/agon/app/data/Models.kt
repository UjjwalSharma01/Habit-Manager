package com.agon.app.data

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlinx.serialization.Required
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

val Codec = Json { ignoreUnknownKeys = true; encodeDefaults = true }
fun newId() = UUID.randomUUID().toString()
fun todayDay(): Long = LocalDate.now().toEpochDay()
val Long.date: LocalDate get() = LocalDate.ofEpochDay(this)
fun Long.dateText(pattern: String): String = date.format(DateTimeFormatter.ofPattern(pattern, Locale.US))
fun Long.weekFirst(monday: Boolean): Long = this - (date.dayOfWeek.value - (if (monday) 1 else 0)) % 7
fun timeText(minute: Int): String = LocalTime.of(minute / 60, minute % 60).format(DateTimeFormatter.ofPattern("h:mm a", Locale.US))
fun Double.pretty(): String = BigDecimal.valueOf(this).setScale(3, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
fun String.amount(): Double? = trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 && it <= MAX_VALUE }
fun Double.rounded(): Double = BigDecimal.valueOf(this).setScale(3, RoundingMode.HALF_UP).toDouble()
fun Int.dayCount() = if (this == 1) "1 day" else "$this days"
const val MAX_VALUE = 99999999.999

@Serializable
enum class Kind { NUMBER, PERCENT, BOOLEAN, REMINDER }

@Serializable
data class Goal(val kind: Kind = Kind.NUMBER, val target: Double? = if (kind == Kind.REMINDER) null else 1.0, val unit: String = "", val step: Double = 1.0) {
    val manual get() = kind == Kind.BOOLEAN || kind == Kind.REMINDER
    val logOnly get() = !manual && target == null
    val caption: String get() = when {
        kind == Kind.REMINDER -> "Reminder only"
        kind == Kind.BOOLEAN -> "Yes or no"
        target == null -> "No target"
        kind == Kind.PERCENT -> "${target.pretty()}%"
        else -> "${target.pretty()} $unit".trim()
    }
    fun progress(value: Double) = when {
        kind == Kind.REMINDER -> if (value >= 1) "Marked done" else "Reminder only"
        kind == Kind.BOOLEAN -> if (value >= 1) "Completed" else "Not done yet"
        target == null -> (if (kind == Kind.PERCENT) "${value.pretty()}%" else "${value.pretty()} $unit".trim()) + " logged"
        kind == Kind.PERCENT -> if (target == 100.0) "${value.pretty()}%" else "${value.pretty()}% of ${target.pretty()}%"
        else -> "${value.pretty()} / ${target.pretty()} $unit".trim()
    }
    val ceiling: Double get() = when (kind) { Kind.NUMBER -> MAX_VALUE; Kind.PERCENT -> 100.0; else -> 1.0 }
    fun valid() = step in 0.001..ceiling && unit.length <= 30 && when (kind) {
        Kind.BOOLEAN -> target == 1.0
        Kind.REMINDER -> target == null
        else -> target == null || target in 0.001..ceiling
    }
}

@Serializable
data class CheckIn(val amount: Double, val goal: Goal, val modified: Long, val sample: Boolean = false, val cleared: Boolean = false,
                   val alertDone: Boolean = false)

// Cancellations have a version too, so a second device can't restore an old rest day.
@Serializable
data class RestDay(val active: Boolean, val modified: Long)

data class Consistency(val kept: Int, val scheduled: Int) {
    val percent get() = if (scheduled == 0) null else (kept * 100 + scheduled / 2) / scheduled
}

@Serializable
enum class RepeatMode(val title: String) {
    DAILY("Every day"), WEEKDAYS("Selected weekdays"), PER_WEEK("Times per week"), INTERVALS("Custom intervals")
}

// Habit dates are local calendar days. Reminder times are configured separately.
@Serializable
data class HabitSchedule(
    val mode: RepeatMode = RepeatMode.DAILY,
    val weekdays: List<Int> = emptyList(),
    val times: Int = 3,
    val gaps: List<Int> = listOf(2),
    val startDay: Long = 0L,
) : java.io.Serializable {
    val weekly get() = mode == RepeatMode.PER_WEEK
    val label: String get() = when (mode) {
        RepeatMode.DAILY -> "Every day"
        RepeatMode.WEEKDAYS -> weekdays.sorted().joinToString(", ") { listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")[it - 1] }
        RepeatMode.PER_WEEK -> if (times == 1) "Once a week" else "$times times a week"
        RepeatMode.INTERVALS -> when {
            gaps.size > 1 -> gaps.joinToString(" → ", postfix = " days")
            gaps.first() == 1 -> "Every day"
            else -> "Every ${gaps.first()} days"
        }
    }
    fun valid() = times in 1..7 && weekdays.size <= 7 && weekdays.all { it in 1..7 } &&
        (mode != RepeatMode.WEEKDAYS || weekdays.isNotEmpty()) && weekdays.distinct().size == weekdays.size &&
        gaps.size in 1..12 && gaps.all { it in 1..365 } && startDay in -100000L..100000L

    fun nextFrom(day: Long): Long = when (mode) {
        RepeatMode.DAILY, RepeatMode.PER_WEEK -> day
        RepeatMode.WEEKDAYS -> day + weekdays.minOf { (it - day.date.dayOfWeek.value + 7) % 7 }
        RepeatMode.INTERVALS -> if (day <= startDay) startDay else {
            // Jump to the current cycle, then walk just its gaps, e.g. 2, 4, 3, 2, 4, 3…
            var next = day - (day - startDay) % gaps.sum()
            for (gap in gaps) { if (next >= day) break; next += gap }
            next
        }
    }
    fun streakLabel(count: Int) = if (!weekly) count.dayCount() else if (count == 1) "1 week" else "$count weeks"
}

@Serializable
data class Habit(
    val id: String,
    val name: String,
    val icon: Int,
    val goal: Goal,
    val since: Long,
    val order: Long,
    val modified: Long,
    val entries: Map<Long, CheckIn> = emptyMap(),
    val archived: Boolean = false,
    val deleted: Boolean = false,
    val starter: Boolean = false,
    val priorGoals: Map<Long, Goal> = emptyMap(),
    val schedule: HabitSchedule = HabitSchedule(),
    val priorSchedules: Map<Long, HabitSchedule> = emptyMap(),
    val restDays: Map<Long, RestDay> = emptyMap(),
) {
    // A successful check-in synced from another device takes precedence over rest.
    fun isRest(day: Long) = restDays[day]?.active == true && !done(day) && !logged(day)
    fun canPlanRest(day: Long) = day >= since && scheduleAt(day).nextFrom(day) == day && !done(day) && !logged(day)
    fun planRest(changes: Map<Long, Boolean>, at: Long): Habit {
        val dates = restDays.toMutableMap()
        for ((day, active) in changes) {
            val old = dates[day]
            if ((old?.active == true) == active || (active && !canPlanRest(day))) continue
            dates[day] = RestDay(active, max(at, (old?.modified ?: 0L) + 1))
        }
        if (dates == restDays) return this
        return copy(restDays = dates, starter = false, modified = if (starter) at else modified)
    }
    fun scheduleAt(day: Long): HabitSchedule = if (priorSchedules.isEmpty()) schedule else
        priorSchedules.entries.asSequence().filter { it.key > day }.minByOrNull { it.key }?.value ?: schedule
    fun adjustSchedule(next: HabitSchedule, day: Long): Habit {
        if (next == schedule) return this
        val history = if (day > since && day !in priorSchedules) priorSchedules + (day to schedule) else priorSchedules
        return copy(schedule = next, priorSchedules = history)
    }
    fun weekHits(day: Long, monday: Boolean, includeDay: Boolean = true, streakThrough: Long = day): Int =
        (day.weekFirst(monday)..day).count { d ->
            (includeDay || d < day) && scheduleAt(d).weekly && streakDay(d, streakThrough)
        }
    private fun daysLeft(day: Long, monday: Boolean) = (day..day.weekFirst(monday) + 6).count { !isRest(it) }
    fun weekTarget(day: Long, monday: Boolean): Int {
        val start = day.weekFirst(monday)
        val times = scheduleAt(day).times
        if ((start..start + 6).none { isRest(it) }) return times
        return minOf(times, (start..start + 6).count { it >= since && scheduleAt(it).weekly && !isRest(it) })
    }
    fun weekProgress(day: Long, monday: Boolean): String {
        val target = weekTarget(day, monday)
        val hits = weekHits(day, monday)
        return when {
            target == 0 -> "Rest week"
            goalAt(day).target == null -> if (hits == 1) "1 check-in this week" else "$hits check-ins this week"
            else -> "$hits of $target this week"
        }
    }
    fun planned(day: Long, monday: Boolean): Boolean {
        if (day < since || isRest(day)) return false
        val plan = scheduleAt(day)
        return plan.nextFrom(day) == day && (!plan.weekly || weekHits(day, monday, includeDay = false) < weekTarget(day, monday))
    }
    fun canCheckIn(day: Long, monday: Boolean) = !archived && !deleted && day >= since && !isRest(day) &&
        (planned(day, monday) || logged(day) || value(day) > 0.0)
    fun nextPlanned(from: Long, monday: Boolean): Long {
        var day = maxOf(since, from)
        while (true) {
            val plan = scheduleAt(day)
            val next = if (plan.weekly && !isRest(day) && !planned(day, monday)) day.weekFirst(monday) + 7 else plan.nextFrom(day)
            val change = priorSchedules.keys.filter { it in (day + 1)..next }.minOrNull()
            day = change ?: if (isRest(next)) next + 1 else return next
        }
    }
    // Flexible weeks contribute one slot per success. Unused slots only become
    // due on the last available days, never seven missed goals for a 2× habit.
    private fun countsAsSlot(day: Long, monday: Boolean): Boolean {
        if (!planned(day, monday)) return false
        return !scheduleAt(day).weekly || done(day) || logged(day) || weekTarget(day, monday) - weekHits(day, monday) >= daysLeft(day, monday)
    }
    fun countsAsGoal(day: Long, monday: Boolean) = goalAt(day).target != null && countsAsSlot(day, monday)
    fun consistency(today: Long, days: Int, monday: Boolean): Consistency {
        var kept = 0
        var scheduled = 0
        val first = if (goalAt(today).kind == Kind.REMINDER) {
            entries.keys.filter { it <= today && streakDay(it, today) }.minOrNull() ?: return Consistency(0, 0)
        } else since
        val scored = goalAt(today).target != null
        for (day in maxOf(first, today - days + 1)..today) {
            if (!countsAsSlot(day, monday) || (scored && goalAt(day).target == null)) continue
            if (streakDay(day, today)) kept++ else if (day == today) continue
            scheduled++
        }
        return Consistency(kept, scheduled)
    }
    fun canRemind(day: Long, monday: Boolean) = !archived && !deleted && planned(day, monday) && !done(day) && entries[day]?.alertDone != true &&
        (!scheduleAt(day).weekly || weekHits(day, monday) < weekTarget(day, monday))
    fun finishFromReminder(day: Long, monday: Boolean, at: Long): Habit {
        if (!canRemind(day, monday)) return this
        val g = goalAt(day)
        // A target-free check-in doesn't invent an amount or claim a goal was met.
        val amount = when { g.manual -> 1.0; g.logOnly -> value(day).takeIf { logged(day) }; else -> g.target }
        return record(day, amount, at, alertDone = g.logOnly)
    }
    fun value(day: Long) = entries[day]?.amount ?: 0.0
    // Keep unlogged days in their original mode, too. A new target isn't retroactive.
    fun goalAt(day: Long): Goal = entries[day]?.goal ?: priorGoals.entries
        .asSequence().filter { it.key > day }.minByOrNull { it.key }?.value ?: goal
    fun done(day: Long): Boolean {
        val entry = entries[day] ?: return false
        if (entry.cleared) return false
        return if (entry.goal.manual) entry.amount >= 1.0 else entry.goal.target?.let { entry.amount >= it } == true
    }
    fun logged(day: Long) = entries[day]?.let { it.goal.logOnly && (!it.cleared || it.alertDone) } == true
    fun checkOnly(day: Long) = entries[day]?.let { it.alertDone && it.cleared } == true
    fun status(day: Long) = when {
        checkOnly(day) -> "Checked in"
        goalAt(day).logOnly && !logged(day) -> "No log yet"
        else -> goalAt(day).progress(value(day))
    }
    fun ratio(day: Long) = goalAt(day).target?.let { (value(day) / it).toFloat().coerceIn(0f, 1f) } ?: 0f
    fun streakDay(day: Long, through: Long): Boolean {
        if (day < since || isRest(day) || scheduleAt(day).nextFrom(day) != day) return false
        if (goalAt(through).kind == Kind.REMINDER && entries[day]?.goal?.kind != Kind.REMINDER) return false
        return logged(day) || done(day)
    }
    fun showStreak(through: Long) = goalAt(through).kind != Kind.REMINDER || entries.keys.any { it <= through && streakDay(it, through) }
    fun streak(through: Long, today: Long, monday: Boolean = true) = countRun(minOf(through, today), monday, today)
    fun best(through: Long, monday: Boolean = true) = countRun(through, monday, null)
    private fun countRun(through: Long, monday: Boolean, today: Long?): Int {
        if (entries.isEmpty()) return 0
        val weekly = scheduleAt(through).weekly
        var cursor = through
        var run = 0
        var high = 0
        var missed = false
        val first = maxOf(since, entries.keys.min())
        while (cursor >= first) {
            val plan = scheduleAt(cursor)
            if (plan.weekly != weekly) break // Don't mix weeks with individual scheduled days.
            if (!weekly && (isRest(cursor) || plan.nextFrom(cursor) != cursor)) { cursor--; continue }
            val target = if (weekly) weekTarget(cursor, monday) else 1
            val hits = if (weekly) weekHits(cursor, monday, streakThrough = through) else if (streakDay(cursor, through)) 1 else 0
            val open = cursor == today || (weekly && cursor < cursor.weekFirst(monday) + 6)
            // A single shortfall pauses the run without awarding a completion.
            // Planned breaks (including full weeks off) don't consume that grace.
            if (target > 0 && hits >= target) {
                run++
                high = max(high, run)
                missed = false
            } else if (target > 0 && !open) {
                if (missed || target - hits > 1) {
                    if (today != null) break
                    run = 0
                }
                missed = true
            }
            cursor = if (weekly) cursor.weekFirst(monday) - 1 else cursor - 1
        }
        return high
    }
    fun record(day: Long, amount: Double?, at: Long, alertDone: Boolean = false): Habit {
        val g = goalAt(day)
        val value = (amount ?: 0.0).coerceIn(0.0, g.ceiling).rounded()
        val stamp = max(at, (entries[day]?.modified ?: 0L) + 1)
        // Clearing a log must sync as an edit, distinct from intentionally logging zero.
        val entry = CheckIn(value, g, stamp, cleared = amount == null,
            alertDone = alertDone || (amount != null && entries[day]?.alertDone == true))
        return copy(entries = entries + (day to entry), starter = false, modified = if (starter) at else modified)
    }
    fun adjustGoal(next: Goal, day: Long, at: Long): Habit {
        if (next == goal) return this
        val history = if (day > since && day !in priorGoals) priorGoals + (day to goal) else priorGoals
        val updated = copy(goal = next, priorGoals = history, modified = at)
        val current = entries[day] ?: return updated
        val reset = current.goal.kind != next.kind || current.cleared || (current.sample && current.amount == 0.0)
        // Changing a target does not turn an example measurement into user data.
        val revised = CheckIn(if (reset) 0.0 else current.amount, next, max(at, current.modified + 1),
            sample = current.sample, cleared = reset, alertDone = current.alertDone && next.logOnly && current.goal.kind == next.kind)
        return updated.copy(entries = entries + (day to revised))
    }
    fun clearSamples(now: Long): Habit {
        if (!starter && entries.values.none { it.sample }) return this
        val real = entries.filterValues { !it.sample }
        // An edited starter with no real check-ins has a fixed start date, even
        // when exported on different days. Unedited goals start when adopted.
        val start = real.keys.minOrNull() ?: if (starter) todayDay() else entries.keys.maxOrNull() ?: since
        val first = minOf(start, restDays.keys.minOrNull() ?: start)
        return copy(starter = false, entries = real, since = first, modified = if (starter) now else modified)
    }
}

// History uses each day's saved goal. A trend only combines comparable measurements,
// so changing units or switching to percentages never reinterprets older entries.
class HabitTrend(val habit: Habit, val end: Long, val length: Int, monday: Boolean, val goal: Goal = habit.goalAt(end)) {
    val first = end - length + 1
    val dates = (first..end).toList()
    private fun comparable(day: Long): Boolean {
        val original = habit.goalAt(day)
        return original.kind == goal.kind && (goal.kind != Kind.NUMBER || original.unit == goal.unit)
    }
    private val recorded = dates.filter { day ->
        val entry = habit.entries[day] ?: return@filter false
        day >= habit.since && !habit.isRest(day) && when {
            entry.goal.manual -> habit.done(day)
            entry.goal.logOnly -> habit.logged(day)
            else -> !entry.cleared && (!entry.sample || entry.amount > 0)
        }
    }
    val entries = recorded.filter(::comparable)
    // An explicit zero is data. A blank date, a cleared log or a check-in without a value isn't zero.
    val values = entries.filter { !goal.manual && !habit.checkOnly(it) }.associateWith(habit::value)
    val average = values.values.takeIf { it.isNotEmpty() }?.average()
    val averageLabel = average?.let { format(if (it < .1) it else BigDecimal.valueOf(it).setScale(2, RoundingMode.HALF_UP).toDouble()) }
    val total = values.values.takeIf { goal.kind == Kind.NUMBER && it.isNotEmpty() }?.sum()
    val targets = if (goal.target == null || goal.manual) emptyMap() else dates.mapNotNull { d ->
        if (comparable(d) && habit.planned(d, monday)) habit.goalAt(d).target?.let { d to it } else null
    }.toMap()
    val goals = if (goal.target == null) emptyList() else dates.filter { comparable(it) && habit.countsAsGoal(it, monday) }
    val met = goals.count(habit::done)
    val history = dates.asReversed().filter { it in recorded || it in goals || habit.isRest(it) }
    val checkInCount get() = if (entries.size == 1) "1 check-in" else "${entries.size} check-ins"
    fun format(value: Double) = if (goal.kind == Kind.PERCENT) "${value.pretty()}%" else "${value.pretty()} ${goal.unit}".trim()
    fun label(day: Long): String = when {
        habit.isRest(day) -> "Planned rest"
        day in recorded -> habit.status(day)
        day in goals && habit.goalAt(day).manual -> "No check-in"
        else -> "No entry"
    }
}

@Serializable
enum class Frequency { DAILY, WEEKLY, HOURLY }

// Half-open local clock ranges, including ranges that cross midnight.
@Serializable
data class TimeWindow(val start: Int, val end: Int, val enabled: Boolean = true) : java.io.Serializable {
    val length get() = (end - start + 1440) % 1440
    val label get() = "${timeText(start)} – ${timeText(end)}"
    fun valid() = start in 0..1439 && end in 0..1439 && (!enabled || start != end)
    fun contains(minute: Int) = enabled && (minute - start + 1440) % 1440 < length
}

enum class ReminderAction { SNOOZE, SKIP, DONE, UNDO }

@Serializable
data class AlertChange(val revision: Long, val until: Long, val snoozed: Boolean)

@Serializable
data class AlertSettings(
    val quiet: TimeWindow = TimeWindow(22 * 60, 7 * 60, false),
    val changes: Map<String, AlertChange> = emptyMap(),
) {
    fun pending(rule: Reminder, now: Long) = changes[rule.id]?.takeIf { rule.enabled && it.revision == rule.modified && it.until > now }
}

@Serializable
data class Schedule(
    val frequency: Frequency = Frequency.DAILY,
    val minute: Int = 540,
    val weekdays: List<Int> = listOf(1),
    val interval: Int = 60,
    val window: TimeWindow = TimeWindow(8 * 60, 20 * 60, false),
) {
    val limited get() = frequency == Frequency.HOURLY && window.enabled
    fun valid() = minute in 0..1439 && interval in 1..5999 && weekdays.isNotEmpty() && weekdays.size <= 7 &&
        weekdays.all { it in 1..7 } && weekdays.distinct().size == weekdays.size && window.valid() && (!limited || interval <= 1440)
    fun mutedBy(quiet: TimeWindow): Boolean = when {
        !quiet.enabled -> false
        frequency != Frequency.HOURLY -> quiet.contains(minute)
        !limited -> false
        else -> (0 until window.length step interval).all { quiet.contains((window.start + it) % 1440) }
    }
    fun overlaps(plan: HabitSchedule): Boolean {
        if (frequency != Frequency.WEEKLY) return true
        if (plan.mode == RepeatMode.WEEKDAYS) return plan.weekdays.any { it in weekdays }
        // A cycle that shifts weekday each time eventually visits every weekday.
        if (plan.mode != RepeatMode.INTERVALS || plan.gaps.sum() % 7 != 0) return true
        var day = plan.startDay
        for (gap in plan.gaps) {
            if (day.date.dayOfWeek.value in weekdays) return true
            day += gap
        }
        return false
    }
    fun labelFor(plan: HabitSchedule) = if (frequency == Frequency.DAILY && plan.mode != RepeatMode.DAILY)
        "Scheduled days at ${timeText(minute)}" else label
    fun next(after: Long, anchor: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
        if (limited) {
            val local = Instant.ofEpochMilli(after).atZone(zone)
            val clock = local.hour * 60 + local.minute
            val elapsed = (clock - window.start + 1440) % 1440
            var start = local.toLocalDate().atTime(window.start / 60, window.start % 60)
            if (clock < window.start) start = start.minusDays(1)
            var offset = (elapsed / interval + 1) * interval
            // Each window starts a fresh sequence in wall-clock time. Skip nonexistent DST slots.
            while (true) {
                if (offset >= window.length) { start = start.plusDays(1); offset = 0 }
                val slot = start.plusMinutes(offset.toLong())
                val candidate = slot.atZone(zone)
                val millis = candidate.toInstant().toEpochMilli()
                if (millis > after && candidate.toLocalDateTime() == slot) return millis
                offset += interval
            }
        }
        if (frequency == Frequency.HOURLY) {
            val duration = interval * 60_000L
            return anchor + ((after - anchor).coerceAtLeast(0L) / duration + 1) * duration
        }
        val start = Instant.ofEpochMilli(after).atZone(zone).toLocalDate()
        for (add in 0L..7L) {
            val day = start.plusDays(add)
            if (frequency == Frequency.WEEKLY && day.dayOfWeek.value !in weekdays) continue
            val millis = day.atTime(minute / 60, minute % 60).atZone(zone).toInstant().toEpochMilli()
            if (millis > after) return millis
        }
        return after + 86_400_000L
    }
    val label: String get() = when (frequency) {
        Frequency.DAILY -> "Daily at ${timeText(minute)}"
        Frequency.WEEKLY -> weekdays.sorted().joinToString(", ") { listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")[it - 1] } + " at ${timeText(minute)}"
        Frequency.HOURLY -> {
            val h = interval / 60; val m = interval % 60
            when { h == 0 -> "Every $m min"; m == 0 -> if (h == 1) "Every hour" else "Every $h hours"; else -> "Every $h hr $m min" }
        }
    }
}

@Serializable
data class Reminder(
    val id: String, val habitId: String, val schedule: Schedule, val enabled: Boolean,
    val anchor: Long, val modified: Long, val deleted: Boolean = false,
) {
    fun next(after: Long = System.currentTimeMillis()) = schedule.next(after, anchor)
    fun canDeliver(habit: Habit, monday: Boolean, at: Long, alerts: AlertSettings, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        val local = Instant.ofEpochMilli(at).atZone(zone)
        val minute = local.hour * 60 + local.minute
        return enabled && !deleted && habit.id == habitId && alerts.pending(this, at) == null && !alerts.quiet.contains(minute) &&
            (!schedule.limited || schedule.window.contains(minute)) &&
            (schedule.frequency != Frequency.WEEKLY || local.dayOfWeek.value in schedule.weekdays) &&
            habit.canRemind(local.toLocalDate().toEpochDay(), monday)
    }
    fun nextFor(habit: Habit, monday: Boolean, after: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault(),
                alerts: AlertSettings = AlertSettings()): Long? {
        if (!enabled || deleted || habit.deleted || habit.archived || habit.id != habitId || !schedule.overlaps(habit.schedule)) return null
        val change = alerts.pending(this, after)
        if (change?.snoozed == true && canDeliver(habit, monday, change.until, alerts, zone)) return change.until
        val quiet = alerts.quiet
        if (schedule.mutedBy(quiet)) return null
        var cursor = change?.until ?: after
        // Keep the original cadence after a one-off change. Jump over quiet periods
        // and days off instead of stepping through each minute of a frequent rule.
        repeat(2 * (7 * 12 + 7 + habit.restDays.size)) {
            val next = schedule.next(cursor, anchor, zone)
            val local = Instant.ofEpochMilli(next).atZone(zone)
            val day = local.toLocalDate().toEpochDay()
            val minute = local.hour * 60 + local.minute
            if (!habit.canRemind(day, monday)) {
                val upcoming = habit.nextPlanned(day + 1, monday)
                cursor = upcoming.date.atStartOfDay(zone).toInstant().toEpochMilli() - 1
            } else if (quiet.contains(minute)) {
                val date = if (minute >= quiet.end) day + 1 else day
                val end = date.date.atTime(quiet.end / 60, quiet.end % 60).atZone(zone).toInstant().toEpochMilli()
                cursor = max(next, end - 1)
            } else return next
        }
        return null
    }
}

// These fields are always present in v1. An incomplete object must never decode as an empty book.
@Serializable
data class Book(
    @Required val format: String = "daymark-habits-v1",
    @Required val habits: List<Habit> = emptyList(),
    @Required val reminders: List<Reminder> = emptyList(),
) {
    val active: List<Habit> get() = habits.filter { !it.archived && !it.deleted }.sortedWith(compareBy({ it.order }, { it.id }))
    val archived: List<Habit> get() = habits.filter { it.archived && !it.deleted }
    val rules: List<Reminder> get() {
        val ids = active.mapTo(hashSetOf()) { it.id }
        return reminders.filter { !it.deleted && it.habitId in ids }
    }
    val hasExamples: Boolean get() = habits.any { it.starter || it.entries.values.any { v -> v.sample } }
    fun change(id: String, block: (Habit) -> Habit) = copy(habits = habits.map { if (it.id == id && !it.deleted) block(it) else it })
    fun withReminder(rule: Reminder): Book {
        val adopted = change(rule.habitId) { if (it.starter) it.copy(starter = false, modified = rule.modified) else it }
        return adopted.copy(reminders = reminders.filterNot { it.id == rule.id } + rule)
    }
    fun cleanExamples(keep: Boolean, now: Long = System.currentTimeMillis()): Book {
        val cleaned = habits.filter { keep || !it.starter }.map { it.clearSamples(now) }
        val ids = cleaned.mapTo(hashSetOf()) { it.id }
        return copy(habits = cleaned, reminders = reminders.filter { it.habitId in ids })
    }
    fun portable(): Book = cleanExamples(false).let { clean ->
        clean.copy(habits = clean.habits.sortedBy { it.id }, reminders = clean.reminders.sortedBy { it.id })
    }
    fun merge(remote: Book) = MergePlan(this, listOf(MergeInput("Backup", remote.portable()))).preview
}

data class MergeInput(val name: String, val book: Book, val base: Book? = null, val sourceId: String? = null)
data class EditVersion(val source: String, val description: String, val time: Long, val icon: Int?)
data class EditConflict(val habit: String, val field: String, val versions: List<EditVersion>)

// Compare each connected copy with its own last successful sync, not with the
// device clock. Missing records are additive; only explicit deletions remove data.
class MergePlan(val local: Book, val inputs: List<MergeInput>, val importing: Boolean = false, val importAddress: String? = null) {
    private class Index(book: Book) {
        val habits = book.habits.associateBy { it.id }
        val rules = book.reminders.associateBy { it.id }
    }
    private val names = listOf("This device") + inputs.map { it.name }
    private val copies = listOf(Index(local.portable())) + inputs.map { Index(it.book) }
    private val bases = inputs.map { it.base?.let(::Index) }
    private val differences = mutableListOf<EditConflict>()
    val conflicts: List<EditConflict> get() = differences
    val preview = combine(null, 0L)

    fun resolve(choices: List<Int>, now: Long = System.currentTimeMillis()): Book {
        require(choices.size == conflicts.size && choices.indices.all { choices[it] in conflicts[it].versions.indices })
        return if (conflicts.isEmpty()) preview else combine(choices, now)
    }

    private fun combine(choices: List<Int>?, now: Long): Book {
        var decision = 0
        fun <T : Any> pick(name: String, field: String, get: (Index) -> T?, time: (T) -> Long,
                           stamp: (T, Long) -> T, describe: (T) -> String): T {
            val records = copies.mapIndexedNotNull { i, index -> get(index)?.let { i to it } }
            if (records.size == 1) return records.first().second
            fun deleted(v: T) = (v as? Habit)?.deleted == true || (v as? Reminder)?.deleted == true
            val order = compareBy<Pair<Int, T>> { deleted(it.second) }.thenBy { time(it.second) }.thenBy { it.second.toString() }
            if (records.all { it.second == records.first().second }) return records.first().second
            val deleting = records.any { deleted(it.second) }
            fun unchanged(index: Int, against: Int): Boolean {
                val base = bases[against - 1] ?: return false
                val current = get(copies[index]) ?: return false
                val before = get(base) ?: return false
                if (stamp(current, 0L) != stamp(before, 0L)) return false
                // A deletion also conflicts with new history or reminders on the other device.
                if (deleting && current is Habit) {
                    val id = current.id
                    return copies[index].habits[id] == base.habits[id] &&
                        copies[index].rules.values.filter { it.habitId == id } == base.rules.values.filter { it.habitId == id }
                }
                return true
            }
            val changed = records.filter { (i, _) -> i > 0 && !unchanged(i, i) }
            val mine = records.firstOrNull { it.first == 0 }
            val candidates = if (mine != null && changed.none { unchanged(0, it.first) }) listOf(mine) + changed else changed
            val groups = candidates.ifEmpty { records }.groupBy { stamp(it.second, 0L) }.values.toList()
            if (groups.size == 1) return groups.first().maxWith(order).second
            if (choices == null) {
                differences += EditConflict(name, field, groups.map { group ->
                    val v = group.maxWith(order).second
                    EditVersion(group.joinToString(" · ") { names[it.first] }, describe(v), time(v), (v as? Habit)?.icon)
                })
                return candidates.ifEmpty { records }.maxWith(order).second
            }
            val selected = groups[choices[decision++]].maxWith(order).second
            // Choosing even an older value is a new edit, not a rollback of its version.
            return stamp(selected, maxOf(now, records.maxOf { time(it.second) } + 1L).coerceAtMost(4102444800000L))
        }
        val original = local.habits.associateBy { it.id }
        val habits = copies.flatMap { it.habits.keys }.distinct().map { id ->
            val variants = copies.mapNotNull { it.habits[id] }
            if (variants.all { it == variants.first() }) return@map original[id]?.takeUnless { it.starter } ?: variants.first()
            val title = variants.firstOrNull { !it.deleted }?.name ?: "Deleted habit"
            val start = variants.minOf { it.since }
            val habit = pick(title, "Habit details", { it.habits[id]?.copy(entries = emptyMap(), restDays = emptyMap(), since = start) },
                Habit::modified, { h, t -> h.copy(modified = t) }) { h ->
                if (h.deleted) "Delete habit, history and reminders" else buildString {
                    if (variants.any { it.deleted }) append("Keep ")
                    append(h.name); if (h.archived) append(" · Archived")
                    append("\n${h.goal.caption} · ${h.schedule.label}")
                    if (!h.goal.manual) append(" · +${h.goal.step.pretty()}${if (h.goal.kind == Kind.PERCENT) "%" else " ${h.goal.unit}"} per tap")
                }
            }
            val logs = variants.flatMap { it.entries.keys }.distinct().sortedDescending().associateWith { day ->
                pick(title, "Check-in · ${day.dateText("MMM d, yyyy")}", { it.habits[id]?.entries?.get(day) },
                    CheckIn::modified, { e, t -> e.copy(modified = t) }) { e ->
                    when {
                        e.cleared && e.alertDone -> "Checked in"
                        e.cleared -> "Entry cleared"
                        e.alertDone -> "${e.goal.progress(e.amount)} · Alerts paused"
                        e.goal.manual && e.amount < 1 -> "Not checked in"
                        else -> e.goal.progress(e.amount)
                    }
                }
            }
            val rest = variants.flatMap { it.restDays.keys }.distinct().sortedDescending().associateWith { day ->
                pick(title, "Rest day · ${day.dateText("MMM d, yyyy")}", { it.habits[id]?.restDays?.get(day) },
                    RestDay::modified, { r, t -> r.copy(modified = t) }) { if (it.active) "Planned rest" else "Rest removed" }
            }
            val result = if (habit.deleted) habit else habit.copy(entries = logs, restDays = rest)
            if (result == copies.first().habits[id]) original.getValue(id) else result
        }
        val byId = habits.associateBy { it.id }
        val reminders = copies.flatMap { it.rules.keys }.distinct().map { id ->
            // Deleting a habit also marks its reminders deleted. That cascade must
            // follow the habit decision, not erase reminders when the user picks Keep.
            fun independent(copy: Index) = copy.rules[id]?.takeUnless { copy.habits[it.habitId]?.deleted == true }
            val live = copies.firstNotNullOfOrNull(::independent)
            val rule = pick(live?.let { byId[it.habitId]?.name } ?: "Reminder", "Reminder",
                { if (live == null) it.rules[id] else independent(it) }, Reminder::modified, { r, t -> r.copy(modified = t) }) { r ->
                if (r.deleted) "Delete reminder" else listOfNotNull(byId[r.habitId]?.name, r.schedule.label,
                    r.schedule.window.label.takeIf { r.schedule.limited }, if (r.enabled) "On" else "Paused").joinToString(" · ")
            }
            val parent = byId.getValue(rule.habitId)
            if (parent.deleted) rule.copy(enabled = false, deleted = true, modified = maxOf(rule.modified, parent.modified)) else rule
        }
        return local.copy(habits = habits + local.habits.filter { it.starter && it.id !in byId }, reminders = reminders)
    }
}

fun readBook(json: String): Book {
    val book = Codec.decodeFromString<Book>(json)
    require(book.habits.size <= 1500 && book.reminders.size <= 1500)
    return book.validated()
}

internal fun Book.validated(): Book {
    val book = this
    require(book.format == "daymark-habits-v1")
    val validId = Regex("[a-zA-Z0-9_-]{1,80}")
    val reserved = setOf("day-header", "empty", "examples", "new", "choose")
    val ids = book.habits.map { it.id }.toSet()
    require(ids.none { it in reserved } && book.reminders.none { it.id in reserved })
    require(ids.size == book.habits.size && book.reminders.map { it.id }.toSet().size == book.reminders.size)
    for (h in book.habits) {
        require(validId.matches(h.id) && h.name.isNotBlank() && h.name.length <= 100 && h.icon in 0..17 && h.goal.valid())
        require(h.since in -100000L..100000L && h.modified in 0..4102444800000L)
        require(h.priorGoals.all { (day, goal) -> day in -100000L..100000L && goal.valid() })
        require(h.schedule.valid() && h.priorSchedules.all { (day, plan) -> day in -100000L..100000L && plan.valid() })
        require(h.restDays.all { (day, rest) -> day in -100000L..100000L && rest.modified in 0..4102444800000L })
        require(h.entries.all { (day, e) -> day in -100000L..100000L && e.amount in 0.0..e.goal.ceiling && e.goal.valid() &&
            (!e.cleared || e.amount == 0.0) && (!e.goal.manual || e.amount == 0.0 || e.amount == 1.0) &&
            (!e.alertDone || e.goal.logOnly) && e.modified in 0..4102444800000L })
    }
    for (r in book.reminders) require(validId.matches(r.id) && r.habitId in ids && r.schedule.valid() && r.anchor in 0..4102444800000L && r.modified in 0..4102444800000L)
    return book
}

fun Book.toJson(): String = Codec.encodeToString(this)

fun exampleBook(today: Long = todayDay()): Book {
    val names = listOf("Drink water", "Morning walk", "Read a book", "Meditate", "Move goal")
    val goals = listOf(Goal(Kind.NUMBER, 8.0, "glasses"), Goal(Kind.NUMBER, 30.0, "min", 5.0), Goal(Kind.NUMBER, 20.0, "pages"), Goal(Kind.BOOLEAN), Goal(Kind.PERCENT, 100.0, step = 5.0))
    val current = listOf(5.0, 30.0, 12.0, 1.0, 100.0)
    val streaks = listOf(12, 7, 5, 21, 3)
    return Book(habits = names.indices.map { i ->
        val goal = goals[i]
        val target = requireNotNull(goal.target)
        val gap = streaks[i] + if (current[i] < target) 1 else 0
        val entries = (0..34).associate { n ->
            val amount = when {
                n == 0 -> current[i]
                n < gap -> target
                n == gap || (n + i * 3) % 7 in 0..1 -> 0.0
                else -> target
            }
            (today - n) to CheckIn(amount, goal, 0, true)
        }
        Habit("starter-$i", names[i], i, goal, today - 34, i.toLong(), 0L, entries, starter = true)
    })
}
