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

    @Test fun minuteGridScalesLunchAndOutsideHours() {
        val changes = listOf("06:20" to "07:20", "12:05" to "12:35", "21:00" to "21:15").map {
            personal(monday).copy(startTime = it.first, endTime = it.second)
        }
        val plan = base.adjusted(changes)
        val events = plan.onDate(monday).filter { it.personal }
        val axis = MinuteAxis(base.periods, events)
        assertEquals(380,axis.origin)
        assertEquals(1275,axis.limit)
        assertEquals(axis.span(events[0]), axis.span(events[1])*2, 0.001f)
        assertEquals(725,axis.at(axis.offset(725)))
        assertFalse(plan.hasConflict(monday))
        val first = plan.timeline().first()
        assertEquals(monday.atTime(6,20).atZone(campusZone).toInstant().toEpochMilli(),first.start)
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
}
