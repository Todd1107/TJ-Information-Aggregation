package com.toddvibeslop.tjinformationaggregation

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString

class PlannerTest {
    private val monday = LocalDate.parse("2026-09-14")
    private val sunday = monday.plusDays(13)
    private val one = ScheduleEntry("a","A","", "101", 1,1,2,setOf(1,3),"08:00 – 09:35","A")
    private val other = one.copy(id = "b", title = "B", day = 7, weeks = setOf(2))
    private val base = calendarScheduleDisplay(monday).copy(entries = listOf(one, other))
    private val transfer = Change(ChangeKind.Transfer, monday.toString(), sunday.toString())
    private val holiday = Change(ChangeKind.Holiday, monday.toString(), monday.plusDays(6).toString())

    @Test fun makeupUsesSourceWeekAndLeavesOtherWeeksAlone() {
        val plan = base.adjusted(listOf(holiday, transfer))
        assertTrue(plan.onDate(monday).isEmpty())
        assertEquals(setOf("A","B"), plan.onDate(sunday).map { it.title }.toSet())
        assertTrue(plan.hasConflict(sunday))
        assertEquals("补", plan.dayLabel(sunday))
        assertEquals("休", plan.dayLabel(monday))
        assertEquals("A", plan.onDate(monday.plusWeeks(2)).single().title)
        assertEquals(2, base.entries.first().weeks.size)
    }

    @Test fun personalSurvivesReplacementAndBreak() {
        val event = personal(sunday).copy(title = "C")
        val plan = base.adjusted(listOf(event, transfer.copy(replaceDay = true), holiday.copy(target = sunday.toString())))
        assertEquals(listOf("A", "C"), plan.onDate(sunday).map { it.title })
    }

    @Test fun exchangingTwoDatesDoesNotCascade() {
        val reverse = transfer.copy(id = "reverse", date = transfer.target, target = transfer.date)
        val plan = base.adjusted(listOf(reverse, transfer))
        assertEquals("B", plan.onDate(monday).single().title)
        assertEquals("A", plan.onDate(sunday).single().title)
    }

    @Test fun individualChangeOverridesTransferAndCanBeUndone() {
        val update = ScheduleOccurrence(one,1,monday).draft().copy(first = 3,last = 4,room = "202", target = sunday.toString())
        val plan = base.adjusted(listOf(transfer,update))
        assertFalse(plan.hasConflict(sunday))
        val updated = plan.onDate(sunday).first { it.title == "A" }
        assertEquals("10:00 – 11:35", updated.time)
        assertEquals("202", updated.room)
        assertEquals("101", base.adjusted(emptyList()).onDate(monday).single().room)
    }

    @Test fun cancelledDoesNotAlert() {
        val cancel = Change(ChangeKind.Cancel, monday.toString(), original = "a")
        val timeline = base.adjusted(listOf(cancel,transfer)).timeline()
        assertEquals(2,timeline.size)
        assertEquals("B", timeline.first().entry.title)
    }

    @Test fun lessonAlarmUsesAdjustedCampusTime() {
        val lesson = base.adjusted(listOf(transfer.copy(replaceDay = true))).timeline().first()
        assertEquals(sunday.atTime(7,45).atZone(campusZone).toInstant().toEpochMilli(), lesson.alertTime(15))
        assertNotEquals(lesson.alertKey("1"),lesson.alertKey("2"))
    }

    @Test fun changesSurviveSerialization() {
        val data = listOf(holiday, transfer, personal(monday))
        assertEquals(data,Json.decodeFromString<List<Change>>(Json.encodeToString(data)))
    }

    @Test fun multipleTransfersAndBreaksAreValidatedTogether() {
        val otherMove = Change(ChangeKind.Transfer, sunday.toString(), monday.toString())
        assertNull(base.batchIssue(listOf(transfer, holiday, otherMove), emptyList()))
        assertNotNull(base.batchIssue(listOf(transfer, transfer), emptyList()))
        assertNotNull(base.batchIssue(listOf(transfer), listOf(transfer)))
        assertNotNull(base.batchIssue(listOf(holiday, holiday), emptyList()))
    }

    private fun event(start: String, end: String) =
        base.adjusted(listOf(personal(monday).copy(startTime = start, endTime = end))).entries.single { it.personal }

    @Test fun defaultGridNeverStretchesForPersonalEvents() {
        val events = listOf(event("06:20","07:20"), event("09:35","10:00"), event("21:00","21:15"), event("10:15","10:30"))
        val grid = PeriodGrid(base.periods, events)
        assertEquals(base.periods.indices.toList(), grid.positions)
        assertEquals(11, grid.rows)
        assertEquals(2f + 1f/3, grid.top(events.last()), .001f)
        assertEquals(1f/3, grid.span(events.last()), .001f)
        assertEquals(2f, grid.span(one), .001f)
        assertTrue(events.take(3).all { grid.span(it) == 0f })
        val lesson = base.adjusted(listOf(events.first().adjustment!!)).timeline().first()
        assertEquals(monday.atTime(6,20).atZone(campusZone).toInstant().toEpochMilli(), lesson.start)
    }

    @Test fun eachOccupiedLongBreakAddsOnlyOneRow() {
        val lunch = event("12:10","12:50")
        val grid = PeriodGrid(base.periods, listOf(lunch,event("12:30","14:00")))
        assertEquals(12,grid.rows)
        assertEquals(listOf(4),grid.breaks)
        assertEquals(4f + 35f/115,grid.top(lunch),.001f)
        assertEquals(40f/115, grid.span(lunch),.001f)
        assertEquals(5,grid.positions[4])
        assertEquals("11:35",grid.draft(monday,4).startTime)
        assertEquals(5,grid.draft(monday,5).first)
        val both = PeriodGrid(base.periods, listOf(event("11:30","19:00")))
        assertEquals(13,both.rows)
        assertEquals(10,both.positions[8])
        assertEquals("18:30",both.draft(monday,9).endTime)
    }

    @Test fun exactBreakBoundariesKeepCompactLayout() {
        val grid = PeriodGrid(base.periods, listOf(event("11:00","11:35"),event("13:30","17:05"),event("18:30","20:00")))
        assertEquals(11,grid.rows)
        assertTrue(grid.breaks.isEmpty())
    }

    @Test fun minuteBoundariesAreExclusive() {
        val event = personal(monday).copy(startTime = "09:35", endTime = "10:00")
        val plan = base.adjusted(listOf(event))
        assertFalse(plan.hasConflict(monday))
        assertTrue(minuteBlocks(plan.onDate(monday)).all { it.lanes == 1 })
        val overlap = base.adjusted(listOf(event.copy(startTime = "09:34")))
        assertTrue(overlap.hasConflict(monday))
        assertTrue(minuteBlocks(overlap.onDate(monday)).all { it.lanes == 2 })
    }

    @Test fun onlyStrictlyNewerReleases() {
        assertTrue(newer("alpha-0.10.0","alpha-0.5.1"))
        assertFalse(newer("alpha-0.5.0","alpha-0.5.0"))
        assertFalse(newer("alpha-0.4.9","alpha-0.5.0"))
        assertFalse(newer("alpha-0.5.1/other","alpha-0.5.0"))
    }

    @Test fun emptySlotsMergeNestedAndAdjacentEventsAndClipAtBothEnds() {
        val busy = listOf(Interval(600,660), Interval(540,615), Interval(550,590),
            Interval(660,680), Interval(400,485), Interval(770,820))
        assertEquals(listOf(Interval(485,540), Interval(680,770)), freeSlots(busy, 50, 480, 780))
        assertTrue(freeSlots(busy, 91, 480, 780).isEmpty())
        assertEquals(listOf(Interval(480,780)), freeSlots(emptyList(), 300, 480, 780))
    }

    @Test fun seriesRespectsTeachingWeekParityInclusiveEndAndTermLimit() {
        val series = personal(monday).copy(title = "复习", intervalDays = 7, parity = 2,
            until = monday.plusWeeks(3).toString(), examKey = "exam")
        assertEquals(listOf(monday.plusWeeks(1), monday.plusWeeks(3)), base.datesOf(series))
        assertEquals(listOf(monday, monday.plusWeeks(2)), base.datesOf(series.copy(parity = 1)))
        assertEquals(listOf(base.lastDay), base.datesOf(personal(base.lastDay).copy(intervalDays = 1)))
        assertEquals(series, Json.decodeFromString<Change>(Json.encodeToString(series)))
        assertEquals(0, Json.decodeFromString<Change>("""{"kind":"Personal","date":"2026-09-14"}""").intervalDays)
    }

    @Test fun seriesExpandsOncePerDateAndDoesNotChangeSource() {
        val series = personal(monday).copy(title = "活动", intervalDays = 3, until = monday.plusDays(7).toString())
        val plan = base.adjusted(listOf(series))
        val events = plan.timeline().filter { it.entry.personal }
        assertEquals(listOf(monday, monday.plusDays(3), monday.plusDays(6)), events.map { it.date })
        assertEquals(3, events.map { it.entry.id }.distinct().size)
        assertTrue(events.all { it.entry.adjustment == series })
        assertEquals(2, plan.onDate(monday).size)
        assertEquals(1, base.onDate(monday).size)
        assertNotNull(plan.conflictHint(listOf(series)))
        assertEquals(1, plan.changes.size)
    }

    @Test fun conflictsAreScopedToTheDraftAndIncludeExamsAndLinkedMeetings() {
        val exam = com.toddvibeslop.tjinformationaggregation.school.model.Exam("B", "考试课",
            "2026-09-14T09:35", "2026-09-14T11:00", "101")
        val imported = base.copy(examsByWeek = mapOf(1 to listOf(exam)))
        assertFalse(imported.hasConflict(monday))
        val meeting = personal(monday).copy(title = "讨论", id = "todo:1", startTime = "10:00", endTime = "11:00")
        val free = personal(monday).copy(title = "午间", startTime = "11:00", endTime = "12:00")
        val plan = imported.adjusted(listOf(meeting, free))
        assertTrue(plan.hasConflict(monday))
        assertNull(plan.conflictHint(listOf(free)))
        assertTrue(plan.conflictHint(listOf(meeting))!!.contains("考试课"))
        assertEquals(4, plan.widgetTimeline().count { it.date == monday })
        assertEquals(listOf(Interval(720,1320)), freeSlots(plan.busy(monday), 60))
    }

    @Test fun countdownFollowsSingleChangesAndIgnoresPersonalEvents() {
        val before = monday.atTime(7, 55)
        assertEquals("5 分后上课", base.countdown(before))
        assertEquals("5 分后下课", base.countdown(monday.atTime(9,30)))
        assertNull(base.countdown(monday.atTime(9,35)))
        val changed = base.adjusted(listOf(transfer, personal(monday)))
        assertNull(changed.countdown(before))
        assertEquals("5 分后上课", changed.countdown(sunday.atTime(7,55)))
    }
}
