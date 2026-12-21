package com.agon.app

import com.agon.app.data.*
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class BookTest {
    private val day = LocalDate.of(2026, 12, 21).toEpochDay()
    private val habit = Habit("h1", "Walk", 1, Goal(Kind.NUMBER, 2.5, "km", 0.5), day - 4, 0, 50)
    private val first = Book(habits = listOf(habit))

    @Test fun anIsolatedMissPausesTheRunWithoutCountingAsSuccess() {
        val h = habit.record(day - 3, 3.0, 51).record(day - 2, 2.5, 52).record(day - 1, 2.5, 53).record(day, 1.0, 54)
        assertEquals(3, h.streak(day, day))
        assertEquals(3, h.streak(day + 1, day + 1))
        assertEquals(0, h.streak(day + 2, day + 2))
        assertEquals(3, h.best(day + 2))
        val updated = h.record(day, 2.5, 55)
        assertEquals(4, updated.streak(day, day))
        assertEquals(4, updated.best(day))
        assertEquals(2, h.record(day - 2, 0.0, 56).streak(day, day))
        val resumed = h.record(day + 1, 3.0, 57)
        assertEquals(4, resumed.streak(day + 1, day + 1))
        assertEquals(Consistency(4, 6), resumed.consistency(day + 1, 7, true))
        assertEquals(67, resumed.consistency(day + 1, 7, true).percent)
    }

    @Test fun plannedBreaksAreNeutralReversibleAndSkipReminders() {
        val h = habit.record(day - 1, 2.5, 51).record(day, 1.0, 52)
            .planRest(mapOf(day to true, day + 1 to true, day + 2 to true), 60)
        assertFalse(h.planned(day, true))
        assertFalse(h.canCheckIn(day, true))
        assertFalse(h.canRemind(day, true))
        assertFalse(h.countsAsGoal(day, true))
        assertEquals(day + 3, h.nextPlanned(day, true))
        assertEquals(1, h.streak(day + 3, day + 3))
        assertEquals(Consistency(1, 3), h.consistency(day + 3, 7, true))
        val zone = ZoneId.of("UTC")
        fun at(d: Long, hour: Int) = d.date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
        val clock = Reminder("r", h.id, Schedule(), true, at(day, 7), 60)
        assertEquals(at(day + 3, 9), clock.nextFor(h, true, at(day, 8), zone))
        val resumed = h.planRest(mapOf(day to false), 61)
        assertEquals(1.0, resumed.value(day), 0.0)
        assertTrue(resumed.canCheckIn(day, true))
        assertEquals(at(day, 9), clock.nextFor(resumed, true, at(day, 8), zone))
        assertEquals(0, resumed.streak(day + 4, day + 4))
    }

    @Test fun restEditsMergeByDateAndKeepIndependentLogs() {
        val a = first.change(habit.id) { it.planRest(mapOf(day to true, day + 1 to true), 51) }
        val b = a.change(habit.id) { it.planRest(mapOf(day to false), 52).record(day, 2.5, 53) }
        val c = a.change(habit.id) { it.planRest(mapOf(day + 2 to true), 60) }
        val merged = b.merge(c)
        assertEquals(merged, c.merge(b))
        assertEquals(merged, readBook(merged.toJson()))
        val h = merged.merge(a).active.single()
        assertFalse(h.isRest(day))
        assertTrue(h.done(day))
        assertTrue(h.isRest(day + 1))
        assertTrue(h.isRest(day + 2))
    }

    @Test fun consistencyRespectsZeroLogsRestDatesAndDifferentWindows() {
        val h = habit.copy(goal = Goal(target = null), since = day - 9)
            .record(day - 9, 1.0, 51).record(day - 3, 0.0, 52).record(day - 1, 2.0, 53)
            .planRest(mapOf(day - 2 to true), 54)
        assertEquals(Consistency(2, 5), h.consistency(day, 7, true))
        assertEquals(Consistency(3, 8), h.consistency(day, 30, true))
        assertFalse(h.done(day - 3))
        assertNull(habit.copy(since = day).consistency(day, 7, true).percent)
        assertNull(habit.copy(goal = Goal(Kind.REMINDER)).consistency(day, 7, true).percent)
    }

    @Test fun targetFreeTrendsKeepZeroAndDistinguishCheckInsFromMeasurements() {
        val free = habit.copy(goal = Goal(target = null, unit = "km"), since = day - 12)
            .record(day - 5, 0.0, 53).record(day - 4, null, 54)
            .planRest(mapOf(day - 3 to true), 55).record(day - 2, 4.5, 56)
            .finishFromReminder(day - 1, true, 57)
        val trend = HabitTrend(free, day, 7, true)
        assertEquals(listOf(day - 1, day - 2, day - 3, day - 5), trend.history)
        assertEquals(listOf(0.0, 4.5), trend.values.values.toList())
        assertEquals(2.25, trend.average!!, 0.0)
        assertEquals(4.5, trend.total!!, 0.0)
        assertEquals("0 km logged", trend.label(day - 5))
        assertEquals("Checked in", trend.label(day - 1))
        assertEquals("3 check-ins", trend.checkInCount)
        assertTrue(trend.goals.isEmpty() && trend.targets.isEmpty())
        assertNull(HabitTrend(free, day - 6, 7, true).average)
    }

    @Test fun trendsUseHistoricalUnitsTargetsAndSchedules() {
        val h = habit.record(day - 4, 3.0, 51).adjustGoal(Goal(target = null, unit = "mi"), day - 3, 52)
            .record(day - 3, 1.25, 53).adjustGoal(Goal(target = 2.0, unit = "mi"), day - 1, 54)
            .record(day - 1, 2.25, 55).adjustGoal(Goal(target = 3.0, unit = "mi"), day, 56)
            .record(day, 1.0, 57)
        val trend = HabitTrend(h, day, 7, true)
        assertEquals("3 / 2.5 km", trend.label(day - 4))
        assertEquals(4.5, trend.total!!, 0.0)
        assertEquals(mapOf(day - 1 to 2.0, day to 3.0), trend.targets)
        assertEquals(1, trend.met)
        assertEquals(Consistency(2, 2), h.consistency(day, 7, true))
        val percent = h.adjustGoal(Goal(Kind.PERCENT, null), day, 58).record(day, 45.0, 59)
        val pct = HabitTrend(percent, day, 7, true)
        assertEquals("45%", pct.format(pct.average!!))
        assertNull(pct.total)
        assertEquals(4, pct.history.size)
        assertTrue(pct.targets.isEmpty() && pct.goals.isEmpty())
    }

    @Test fun checkInTrendsDistinguishScheduledGoalsFromOptionalReminders() {
        val plan = HabitSchedule(RepeatMode.PER_WEEK, times = 2)
        val weekly = habit.copy(goal = Goal(Kind.BOOLEAN), schedule = plan, since = day).record(day, 1.0, 52)
        val trend = HabitTrend(weekly, day + 6, 7, true)
        assertEquals(listOf(day, day + 6), trend.goals)
        assertEquals(1, trend.met)
        val reminder = weekly.copy(goal = Goal(Kind.REMINDER), entries = emptyMap()).record(day, 1.0, 53)
        val optional = HabitTrend(reminder, day + 6, 7, true)
        assertTrue(optional.goals.isEmpty())
        assertEquals(listOf(day), optional.history)
        assertEquals("1 check-in", optional.checkInCount)
    }

    @Test fun weeklyRestSkipsWithoutMovingTheNextWeekOrAnIntervalAnchor() {
        val week = habit.copy(schedule = HabitSchedule(RepeatMode.PER_WEEK, times = 2), since = day)
            .record(day, 3.0, 65).record(day + 2, 3.0, 66)
            .planRest((day + 7..day + 13).associateWith { true }, 67)
        assertEquals(0, week.weekTarget(day + 7, true))
        assertEquals("Rest week", week.weekProgress(day + 7, true))
        assertEquals(day + 14, week.nextPlanned(day + 7, true))
        assertEquals(1, week.streak(day + 14, day + 14))
        assertEquals(Consistency(2, 2), week.consistency(day + 14, 30, true))
        val oneDay = week.planRest(mapOf(day + 10 to false), 68)
        assertEquals(1, oneDay.weekTarget(day + 10, true))
        assertEquals(day + 10, oneDay.nextPlanned(day + 7, true))
        assertEquals(2, oneDay.record(day + 10, 2.5, 69).streak(day + 14, day + 14))
        val pattern = HabitSchedule(RepeatMode.INTERVALS, gaps = listOf(3, 2), startDay = day)
        val cycle = habit.copy(schedule = pattern).planRest(mapOf(day + 3 to true), 60)
        assertEquals(day + 5, cycle.nextPlanned(day + 1, true))
    }

    @Test fun goalsAndTypesAreSnapshottedByDay() {
        val h = habit.record(day - 1, 2.5, 51).copy(goal = Goal(Kind.PERCENT, 80.0, step = 10.0)).record(day, 70.0, 52)
        assertTrue(h.done(day - 1))
        assertFalse(h.done(day))
        assertEquals(0.875f, h.ratio(day), 0.0001f)
        assertEquals(100.0, h.record(day, 200.0, 54).value(day), 0.0)
        assertEquals("70% of 80%", h.goalAt(day).progress(h.value(day)))
        assertEquals("2.5 / 2.5 km", h.goalAt(day - 1).progress(h.value(day - 1)))
        assertTrue(habit.copy(goal = Goal(Kind.BOOLEAN)).record(day, 1.0, 52).done(day))
        assertFalse(Goal(Kind.PERCENT, 120.0).valid())
        assertFalse(Goal(Kind.NUMBER, 0.0).valid())
    }

    @Test fun logsAreNotGoalsAndClearingSurvivesAMerge() {
        val log = habit.copy(goal = Goal(Kind.NUMBER, null, "km", 0.25))
            .record(day - 1, 1.5, 60).record(day, 0.0, 65)
        assertTrue(log.logged(day))
        assertFalse(log.done(day))
        assertEquals(2, log.streak(day, day))
        assertEquals("0 km logged", log.status(day))
        val clear = log.record(day, null, 66)
        val merged = Book(habits = listOf(log)).merge(readBook(Book(habits = listOf(clear)).toJson())).active.single()
        assertFalse(merged.logged(day))
        assertEquals(1, merged.streak(day, day))
        assertEquals("No log yet", merged.status(day))
        val pct = habit.copy(goal = Goal(Kind.PERCENT, null)).record(day, 100.0, 61)
        assertFalse(pct.done(day))
        assertEquals("100% logged", pct.status(day))
        assertEquals(1, pct.streak(day, day))
    }

    @Test fun optInReminderStreaksOnlyCountManualCheckIns() {
        val logged = habit.record(day - 1, 4.0, 51).record(day, 4.0, 52)
        val reminder = logged.adjustGoal(Goal(Kind.REMINDER), day, 53)
        assertFalse(reminder.showStreak(day))
        assertFalse(reminder.done(day))
        assertEquals(0, reminder.streak(day, day))
        val checked = reminder.record(day, 1.0, 54)
        assertTrue(checked.showStreak(day))
        assertEquals(1, checked.streak(day, day))
        assertEquals(1, checked.best(day))
        assertFalse(checked.record(day, 0.0, 55).showStreak(day))
        assertEquals(checked, readBook(Book(habits = listOf(checked)).toJson()).active.single())
    }

    @Test fun addingChangingAndRemovingATargetPreservesValues() {
        val free = habit.copy(goal = Goal(Kind.PERCENT, null)).record(day - 1, 35.0, 60).record(day, 75.0, 61)
        val targeted = free.adjustGoal(Goal(Kind.PERCENT, 70.0), day, 62)
        assertTrue(targeted.done(day))
        assertTrue(targeted.logged(day - 1))
        val raised = targeted.adjustGoal(Goal(Kind.PERCENT, 90.0), day, 63)
        assertFalse(raised.done(day))
        assertTrue(raised.goalAt(day - 2).logOnly)
        assertEquals(raised, readBook(Book(habits = listOf(raised)).toJson()).active.single())
        val log = raised.adjustGoal(free.goal, day, 64)
        assertEquals(75.0, log.value(day), 0.0)
        assertFalse(log.done(day))
        assertEquals(2, log.streak(day, day))
    }

    @Test fun backupMergesSeparateDaysAndUsesNewestEditForConflicts() {
        val a = first.change("h1") { it.record(day - 1, 2.5, 60).record(day, 1.0, 65) }
        val b = first.change("h1") { it.copy(name = "Walk home", modified = 70).record(day, 2.0, 75) }
            .withReminder(Reminder("r1", "h1", Schedule(), true, 71, 72))
        val merged = a.merge(b).portable()
        assertEquals(merged, b.merge(a).portable())
        assertEquals(merged, merged.merge(b).portable())
        assertEquals(merged, readBook(merged.toJson()))
        assertEquals("Walk home", merged.active.single().name)
        assertEquals(2.5, merged.active.single().value(day - 1), 0.0)
        assertEquals(2.0, merged.active.single().value(day), 0.0)
        assertEquals(1, merged.rules.size)
        val removed = a.change("h1") { it.copy(deleted = true, modified = 82) }
        assertTrue(removed.merge(b).active.isEmpty())
        assertTrue(removed.merge(b).rules.isEmpty())
    }

    @Test fun threeWaySyncMergesDifferentFieldsAndOnlyAsksAboutTheSameDay() {
        val base = first.change("h1") { it.record(day, 1.0, 60) }
        val left = base.change("h1") { it.record(day, 2.0, 90).record(day - 1, 3.0, 91) }
        val right = base.change("h1") { it.copy(name = "Hike", modified = 62).record(day, 4.0, 63).planRest(mapOf(day + 1 to true), 64) }
        val edits = MergePlan(left, listOf(MergeInput("Tablet", right, base)))
        val conflict = edits.conflicts.single()
        assertTrue(conflict.field.startsWith("Check-in"))
        assertEquals(listOf("This device", "Tablet"), conflict.versions.map { it.source })
        val resolved = edits.resolve(listOf(1), 73)
        val saved = resolved.active.single()
        assertEquals(4.0, saved.value(day), 0.0)
        assertTrue(saved.entries.getValue(day).modified > 90)
        assertEquals("Hike", saved.name)
        assertEquals(3.0, saved.value(day - 1), 0.0)
        assertTrue(saved.isRest(day + 1))
        assertEquals(2.0, edits.resolve(listOf(0)).active.single().value(day), 0.0)
        assertTrue(MergePlan(resolved, listOf(MergeInput("Tablet", resolved, resolved))).conflicts.isEmpty())
    }

    @Test fun oneSidedUpdatesDoNotNeedAChoiceAndDeletionChecksForLocalWork() {
        val local = first.change("h1") { it.record(day, 0.0, 100) }
        val renamed = first.change("h1") { it.copy(name = "Jog", modified = 85) }
        val plan = MergePlan(local, listOf(MergeInput("Drive", renamed, first)))
        assertTrue(plan.conflicts.isEmpty())
        assertEquals("Jog", plan.preview.active.single().name)
        assertEquals(0.0, plan.preview.active.single().entries.getValue(day).amount, 0.0)
        val deleted = first.change("h1") { it.copy(name = "Deleted habit", deleted = true, modified = 87) }
        val deletion = MergeInput("Drive", deleted, first)
        assertTrue(MergePlan(first, listOf(deletion)).resolve(emptyList()).active.isEmpty())
        val disputed = MergePlan(local, listOf(deletion))
        assertEquals("Habit details", disputed.conflicts.single().field)
        assertTrue(disputed.resolve(listOf(0)).active.single().entries.containsKey(day))
        assertTrue(disputed.resolve(listOf(1)).active.isEmpty())
        val rule = Reminder("walk", "h1", Schedule(), true, 51, 51)
        val removed = deleted.withReminder(rule.copy(deleted = true, enabled = false, modified = 87))
        val withRule = MergePlan(local.withReminder(rule), listOf(MergeInput("Drive", removed, first.withReminder(rule))))
        assertEquals(rule, withRule.resolve(listOf(0)).rules.single())
        assertTrue(withRule.resolve(listOf(1)).reminders.single().deleted)
    }

    @Test fun differentSourcesMayEachHaveAValueAndClearingIsExplicit() {
        val base = first.change("h1") { it.record(day, 1.0, 51) }
        val mine = base.change("h1") { it.record(day, null, 55) }
        val a = base.change("h1") { it.record(day, 2.0, 55) }
        val b = base.change("h1") { it.record(day, 3.0, 55) }
        val merge = MergePlan(mine, listOf(MergeInput("Drive", a, base), MergeInput("File", b, base)))
        assertEquals(3, merge.conflicts.single().versions.size)
        assertTrue(merge.resolve(listOf(0)).active.single().entries.getValue(day).cleared)
        assertEquals(3.0, merge.resolve(listOf(2)).active.single().value(day), 0.0)
        val reminders = first.withReminder(Reminder("r", "h1", Schedule(), true, 52, 52))
        val old = reminders.rules.single()
        val changed = reminders.withReminder(old.copy(enabled = false, modified = 56))
        val moved = reminders.withReminder(old.copy(schedule = Schedule(minute = 720), modified = 60))
        val rules = MergePlan(changed, listOf(MergeInput("File", moved, reminders)))
        assertEquals("Reminder", rules.conflicts.single().field)
        assertFalse(rules.resolve(listOf(0)).rules.single().enabled)
        assertEquals(720, rules.resolve(listOf(1)).rules.single().schedule.minute)
    }

    @Test fun examplesAreLocalAndCanBeRemovedWithoutLosingRealCheckIns() {
        val examples = exampleBook(day)
        assertEquals(listOf(12, 10, 6, 25, 8), examples.active.map { it.streak(day, day) })
        assertEquals(3, examples.active.count { it.done(day) })
        assertEquals(Book(), examples.portable())
        val active = examples.change("starter-0") { it.record(day, 6.0, 1000) }
        assertEquals(1, active.portable().habits.size)
        assertEquals(1, active.portable().habits.single().entries.size)
        assertEquals(6.0, active.cleanExamples(false).active.single().value(day), 0.0)
        assertEquals(5, active.cleanExamples(true).active.size)
        assertFalse(active.cleanExamples(false).hasExamples)
        val synced = examples.merge(active.portable())
        assertEquals(1, synced.active.first().entries.size)
        assertEquals(active.portable(), synced.portable())
        val adopted = examples.cleanExamples(true)
        val imported = examples.merge(adopted)
        assertFalse(imported.hasExamples)
        assertTrue(imported.active.none { it.done(day) })
    }

    @Test(expected = IllegalArgumentException::class) fun unrelatedJsonIsRejected() { readBook("{}") }

    @Test fun selectedWeekdaysSkipRestDaysAndBridgeOneMiss() {
        val plan = HabitSchedule(RepeatMode.WEEKDAYS, weekdays = listOf(1, 3, 5))
        assertFalse(HabitSchedule(RepeatMode.WEEKDAYS).valid())
        val h = habit.copy(schedule = plan).record(day - 4, 3.0, 51).record(day - 3, 3.0, 52).record(day, 3.0, 53)
        assertTrue(h.planned(day, true))
        assertFalse(h.planned(day + 1, true))
        assertFalse(h.countsAsGoal(day + 1, true))
        assertEquals(day + 2, h.nextPlanned(day + 1, true))
        assertEquals(2, h.streak(day + 2, day + 2))
        assertEquals(2, h.streak(day + 3, day + 3))
        assertEquals(0, h.streak(day + 5, day + 5))
        assertEquals(2, h.best(day + 3))
        assertEquals(3, h.record(day + 2, 3.0, 54).streak(day + 3, day + 3))
    }

    @Test fun weeklyCountsUseDistinctDatesAndFollowTheWeekStartSetting() {
        val plan = HabitSchedule(RepeatMode.PER_WEEK, times = 2)
        assertFalse(plan.copy(times = 0).valid())
        assertFalse(plan.copy(times = 8).valid())
        val start = habit.copy(schedule = plan, since = day).record(day, 3.0, 60).record(day, 4.0, 61)
        assertEquals(1, start.weekHits(day + 2, true))
        assertTrue(start.planned(day + 2, true))
        assertFalse(start.countsAsGoal(day + 1, true))
        assertEquals(2, (day..day + 6).count { start.countsAsGoal(it, true) })
        val h = start.record(day + 2, 2.5, 62)
        assertTrue(h.planned(day + 2, true))
        assertFalse(h.planned(day + 3, true))
        assertTrue(h.planned(day + 6, false))
        assertEquals(day + 7, h.nextPlanned(day + 3, true))
        assertEquals(2, (day..day + 6).count { h.countsAsGoal(it, true) })
        assertEquals(1, h.streak(day + 13, day + 13))
        assertEquals(0, h.streak(day + 14, day + 14))
        assertTrue(h.record(day, null, 70).planned(day + 3, true))
        val secondWeek = h.record(day + 7, 4.0, 71).record(day + 11, 3.0, 72)
        assertEquals(2, secondWeek.streak(day + 11, day + 11))
        assertEquals(2, secondWeek.best(day + 23))
        val log = habit.copy(schedule = plan, goal = Goal(target = null)).record(day, 0.0, 61).record(day + 1, 1.0, 62)
        assertEquals(2, log.weekHits(day + 1, true))
        assertFalse(log.canRemind(day + 1, true))
        assertFalse(log.countsAsGoal(day + 1, true))
        val reminderOnly = log.adjustGoal(Goal(Kind.REMINDER), day + 7, 65)
        assertFalse(reminderOnly.showStreak(day + 7))
        assertEquals(0, reminderOnly.streak(day + 7, day + 7))
    }

    @Test fun intervalPatternsRemainAnchoredAcrossEditsAndBackups() {
        val pattern = HabitSchedule(RepeatMode.INTERVALS, gaps = listOf(2, 4, 3), startDay = day + 1)
        assertFalse(pattern.copy(gaps = emptyList()).valid())
        assertFalse(pattern.copy(gaps = listOf(2, 0)).valid())
        val h = habit.adjustSchedule(pattern, day)
        assertEquals(RepeatMode.DAILY, h.scheduleAt(day - 1).mode)
        assertEquals(listOf(1, 3, 7, 10, 12, 16, 19), (0..20).filter { h.planned(day + it, true) })
        assertEquals(day + 10, h.nextPlanned(day + 8, true))
        val changed = h.adjustSchedule(HabitSchedule(RepeatMode.WEEKDAYS, listOf(5)), day + 4)
        assertEquals(day + 4, changed.nextPlanned(day + 4, true))
        assertTrue(changed.planned(day + 3, true))
        assertFalse(changed.planned(day + 7, true))
        assertEquals(changed, readBook(Book(habits = listOf(changed)).toJson()).active.single())
        val legacy = """{"format":"daymark-habits-v1","habits":[{"id":"test","name":"Water","icon":0,"goal":{},"since":0,"order":1,"modified":10}],"reminders":[]}"""
        assertEquals(HabitSchedule(), readBook(legacy).active.single().schedule)
    }

    @Test fun alertsUseHabitDaysAndStopAfterTheWeeklyCount() {
        val zone = ZoneId.of("UTC")
        fun at(d: Long, hour: Int) = d.date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
        val clock = Reminder("r", habit.id, Schedule(), true, at(day, 7), 51)
        val weekdays = habit.copy(schedule = HabitSchedule(RepeatMode.WEEKDAYS, weekdays = listOf(3)))
        assertEquals(at(day + 2, 9), clock.nextFor(weekdays, true, at(day, 8), zone))
        assertNull(clock.copy(schedule = Schedule(Frequency.WEEKLY, weekdays = listOf(2))).nextFor(weekdays, true, at(day, 8), zone))
        val week = habit.copy(schedule = HabitSchedule(RepeatMode.PER_WEEK, times = 1)).record(day, 2.5, 61)
        assertEquals(at(day + 7, 9), clock.nextFor(week, true, at(day, 8), zone))
        val alternating = habit.copy(schedule = HabitSchedule(RepeatMode.INTERVALS, gaps = listOf(2, 4), startDay = day))
        assertEquals(at(day + 6, 9), clock.nextFor(alternating, true, at(day + 2, 10), zone))
        val cycle = alternating.schedule.copy(gaps = listOf(2, 5))
        assertTrue(Schedule(Frequency.WEEKLY, weekdays = listOf(3)).overlaps(cycle))
        assertFalse(Schedule(Frequency.WEEKLY, weekdays = listOf(2)).overlaps(cycle))
    }

    @Test fun intervalWindowsStartAtTheSelectedTimeAndExcludeTheEnd() {
        val zone = ZoneId.of("UTC")
        fun at(hour: Int, minute: Int = 0, offset: Long = 0) = (day + offset).date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
        val times = Schedule(Frequency.HOURLY, interval = 75, window = TimeWindow(8 * 60 + 15, 12 * 60))
        assertTrue(times.valid())
        assertFalse(times.copy(window = TimeWindow(500, 500)).valid())
        assertFalse(times.copy(window = TimeWindow(-1, 100)).valid())
        assertEquals(at(8, 15), times.next(at(7), 0, zone))
        assertEquals(at(9, 30), times.next(at(8, 15), 0, zone))
        assertEquals(at(10, 45), times.next(at(9, 30), 0, zone))
        assertEquals(at(8, 15, 1), times.next(at(10, 45), 0, zone))
        assertEquals(times, Codec.decodeFromString<Schedule>(Codec.encodeToString(times)))
        val overnight = times.copy(interval = 90, window = TimeWindow(22 * 60, 3 * 60))
        assertEquals(at(1, 0, 1), overnight.next(at(23, 40), 0, zone))
        assertEquals(at(2, 30), overnight.next(at(1), 0, zone))
        assertEquals(at(22), overnight.next(at(2, 30), 0, zone))
        val old = Codec.decodeFromString<Schedule>("""{"frequency":"HOURLY","interval":20}""")
        assertFalse(old.limited)
        assertEquals(at(23, 55), old.next(at(23, 35), at(23, 35), zone))
    }

    @Test fun quietPeriodsSuppressAlertsAndPreserveCadenceAndRestDays() {
        val zone = ZoneId.of("UTC")
        fun at(hour: Int, minute: Int = 0, offset: Long = 0) = (day + offset).date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
        val quiet = TimeWindow(22 * 60, 7 * 60)
        val settings = AlertSettings(quiet)
        assertTrue(quiet.contains(22 * 60))
        assertTrue(quiet.contains(0))
        assertFalse(quiet.contains(7 * 60))
        val clock = Reminder("clock", habit.id, Schedule(minute = 6 * 60 + 30), true, 0, 90)
        assertNull(clock.nextFor(habit, true, at(0), zone, settings))
        assertFalse(clock.canDeliver(habit, true, at(6, 35), settings, zone))
        val rule = clock.copy(schedule = Schedule(Frequency.HOURLY, interval = 30, window = TimeWindow(6 * 60, 23 * 60)))
        assertEquals(at(7), rule.nextFor(habit, true, at(5, 30), zone, settings))
        assertEquals(at(7, 0, 1), rule.nextFor(habit, true, at(21, 30), zone, settings))
        assertFalse(rule.canDeliver(habit, true, at(5, 30), AlertSettings(), zone))
        assertFalse(rule.canDeliver(habit, true, at(22), settings, zone))
        assertTrue(rule.canDeliver(habit, true, at(7), settings, zone))
        val resting = habit.planRest(mapOf(day + 1 to true), 92)
        assertEquals(at(7, 0, 2), rule.nextFor(resting, true, at(21, 30), zone, settings))
        val lunch = AlertSettings(TimeWindow(12 * 60, 13 * 60 + 10))
        assertEquals(at(13, 30), rule.nextFor(habit, true, at(11, 45), zone, lunch))
        assertTrue(rule.schedule.mutedBy(TimeWindow(300, 0)))
        val continuous = clock.copy(schedule = Schedule(Frequency.HOURLY, interval = 45), anchor = at(21, 45))
        assertEquals(at(7, 30, 1), continuous.nextFor(habit, true, at(21, 45), zone, settings))
    }

    @Test fun oneOffReminderActionsDoNotShiftRegularTimes() {
        val zone = ZoneId.of("UTC")
        fun at(hour: Int, minute: Int = 0) = day.date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
        val rule = Reminder("clock", habit.id, Schedule(Frequency.HOURLY, interval = 15, window = TimeWindow(8 * 60, 20 * 60)), true, 0, 90)
        val snooze = AlertSettings(changes = mapOf(rule.id to AlertChange(90, at(10, 25), true)))
        val skip = AlertSettings(changes = mapOf(rule.id to AlertChange(90, at(10), false)))
        assertEquals(at(10, 25), rule.nextFor(habit, true, at(9, 58), zone, snooze))
        assertFalse(rule.canDeliver(habit, true, at(10, 15), snooze, zone))
        assertTrue(rule.canDeliver(habit, true, at(10, 25), snooze, zone))
        assertEquals(at(10, 30), rule.nextFor(habit, true, at(10, 25), zone, snooze))
        assertEquals(at(10, 15), rule.nextFor(habit, true, at(9, 58), zone, skip))
        assertEquals(at(10), rule.copy(modified = 91).nextFor(habit, true, at(9, 58), zone, skip))
        assertEquals(at(11), rule.nextFor(habit, true, at(9, 58), zone, snooze.copy(quiet = TimeWindow(600, 660))))
    }

    @Test fun reminderCompletionRespectsGoalKindAndPreservesAnyLoggedValue() {
        val marked = habit.record(day, 1.25, 51).finishFromReminder(day, true, 55)
        assertTrue(marked.done(day))
        assertEquals(2.5, marked.value(day), 0.0)
        assertSame(marked, marked.finishFromReminder(day, true, 56))
        assertTrue(habit.copy(goal = Goal(Kind.REMINDER)).finishFromReminder(day, true, 55).done(day))
        val log = habit.copy(goal = Goal(target = null))
        val check = log.finishFromReminder(day, true, 60)
        assertEquals("Checked in", check.status(day))
        assertTrue(check.logged(day))
        assertFalse(check.done(day))
        assertFalse(check.canRemind(day, true))
        assertTrue(check.record(day, null, 61).canRemind(day, true))
        val value = log.record(day, 3.25, 62).finishFromReminder(day, true, 63)
        assertEquals(3.25, value.value(day), 0.0)
        assertFalse(value.canRemind(day, true))
        assertTrue(value.canRemind(day + 1, true))
        assertFalse(log.planRest(mapOf(day to true), 63).finishFromReminder(day, true, 64).logged(day))
    }

    @Test fun editedExamplesStayPrivateUntilAnActualCheckIn() {
        val sample = exampleBook(day).active.first()
        val goal = Goal(target = 3.0, unit = "glasses")
        val changed = sample.adjustGoal(goal, day, 56).copy(starter = false)
            .planRest(mapOf(day - 13 to true), 58)
        val clean = Book(habits = listOf(changed)).portable().active.single()
        assertEquals(goal, clean.goal)
        assertTrue(clean.entries.isEmpty())
        assertTrue(clean.since <= day - 13)
        assertTrue(clean.isRest(day - 13))
        val real = changed.record(day, 2.0, 70).clearSamples(71)
        assertEquals(1, real.entries.size)
        assertEquals("2 / 3 glasses", real.status(day))
        assertEquals(real, readBook(Book(habits = listOf(real)).toJson()).active.single())
    }

    @Test fun invalidRecordsAndOrphanRemindersAreRejected() {
        val standard = Reminder("clock", habit.id, Schedule(), true, 23, 24)
        val manual = Goal(Kind.BOOLEAN)
        val bad = listOf(
            first.copy(habits = listOf(habit, habit)), first.copy(format = "unknown"),
            first.copy(reminders = listOf(standard, standard)), first.copy(reminders = listOf(standard.copy(habitId = "missing"))),
            first.copy(reminders = listOf(standard.copy(schedule = Schedule(weekdays = listOf(1, 1))))),
            first.change(habit.id) { it.copy(id = "day-header") },
            first.change(habit.id) { it.copy(entries = mapOf(day to CheckIn(0.5, manual, 29))) },
            first.change(habit.id) { it.copy(entries = mapOf(day to CheckIn(1.0, it.goal, 29, cleared = true))) },
            first.change(habit.id) { it.copy(priorSchedules = mapOf(day to HabitSchedule(gaps = listOf(0)))) }
        )
        bad.forEach { assertTrue(runCatching { readBook(it.toJson()) }.isFailure) }
    }

    @Test fun remindersRespectActivationAndParentEvenOutsideTheActiveList() {
        val rule = Reminder("clock", habit.id, Schedule(), true, 33, 55)
        val time = day.date.atTime(8, 0).atZone(ZoneId.of("UTC")).toInstant().toEpochMilli()
        for (inactive in listOf(habit.copy(deleted = true), habit.copy(archived = true))) {
            assertFalse(inactive.canCheckIn(day, true))
            assertFalse(inactive.canRemind(day, true))
            assertNull(rule.nextFor(inactive, true, time))
        }
        for (inactive in listOf(rule.copy(enabled = false), rule.copy(deleted = true), rule.copy(habitId = "other"))) {
            assertNull(inactive.nextFor(habit, true, time))
            assertFalse(inactive.canDeliver(habit, true, time, AlertSettings()))
        }
    }

    @Test fun customCyclesStayAnchoredThroughLeapYearsAndLongGaps() {
        val start = LocalDate.of(2024, 2, 28).toEpochDay()
        for (gaps in listOf(listOf(1), listOf(365), listOf(1, 2, 14, 7), listOf(1, 365, 4))) {
            val s = HabitSchedule(RepeatMode.INTERVALS, gaps = gaps, startDay = start)
            var expected = start
            var index = 0
            for (d in start - 4..start + 2000) {
                if (expected < d) expected += gaps[index++ % gaps.size]
                assertEquals(expected, s.nextFrom(d))
            }
        }
    }

    @Test fun repeatedHourIsNotDoubledAndSkippedHourIsNotInvented() {
        val zone = ZoneId.of("America/New_York")
        val hourly = Schedule(Frequency.HOURLY, interval = 30, window = TimeWindow(60, 240))
        val spring = ZonedDateTime.of(2026, 3, 8, 1, 30, 0, 0, zone)
        val fall = ZonedDateTime.of(2026, 11, 1, 1, 30, 0, 0, zone).withEarlierOffsetAtOverlap()
        fun next(t: ZonedDateTime) = java.time.Instant.ofEpochMilli(hourly.next(t.toInstant().toEpochMilli(), 0, zone)).atZone(zone)
        assertEquals(spring.withHour(3).withMinute(0), next(spring))
        assertEquals(fall.withHour(2).withMinute(0), next(fall))
        assertEquals(next(fall), next(fall.withLaterOffsetAtOverlap()))
    }

    @Test fun clockSchedulesUseLocalTimeAndIntervalsStayAnchored() {
        val zone = ZoneId.of("America/New_York")
        val start = ZonedDateTime.of(2026, 3, 7, 9, 0, 0, 0, zone)
        val millis = start.toInstant().toEpochMilli()
        val morning = Schedule(Frequency.DAILY, 540)
        assertEquals(start.plusDays(1).toInstant().toEpochMilli(), morning.next(millis, 0, zone))
        val weekdays = Schedule(Frequency.WEEKLY, 540, listOf(1, 3))
        assertEquals(start.plusDays(2).toInstant().toEpochMilli(), weekdays.next(millis, 0, zone))
        val interval = Schedule(Frequency.HOURLY, interval = 95)
        assertEquals(millis + 95 * 60000, interval.next(millis, millis, zone))
        assertEquals(millis + 190 * 60000, interval.next(millis + 121 * 60000, millis, zone))
        assertFalse(Schedule(Frequency.HOURLY, interval = 0).valid())
        assertEquals(day, day.weekFirst(true))
        assertEquals(day - 1, day.weekFirst(false))
    }
}
