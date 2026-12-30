package com.toddvibeslop.tjinformationaggregation.notices

import com.toddvibeslop.tjinformationaggregation.PlanField
import com.toddvibeslop.tjinformationaggregation.personal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeadlineTest {
    private fun calendar(date: String) = CanvasFeedParser.calendar(
        """BEGIN:VCALENDAR
BEGIN:VEVENT
UID:event-assignment-8
SUMMARY:课程作业
DTSTART:$date
END:VEVENT
END:VCALENDAR""", emptyList()
    ).single()

    private fun time(day: Int, hour: Int, minute: Int = 0) =
        LocalDateTime.of(2027, 1, day, hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test fun sameDayChangesReplaceOldTimeAndKeepSubmission() {
        val original = calendar("20270102T200000").copy(
            remoteId = "12:8", courseId = "12", submissionState = "submitted", submittedAtEpochMs = 123L)
        val old = AssignmentMerge.merge("a", listOf(original), emptyList(), 1L).assignments.single()
        val updated = AssignmentMerge.mergeCalendar("a", listOf(calendar("20270102T220000")), listOf(old), 2L).single()
        assertEquals(calendar("20270102T220000").dueAtEpochMs, updated.dueAtEpochMs)
        assertEquals(old.submittedAtEpochMs, updated.submittedAtEpochMs)
        assertEquals(old.remoteId, updated.remoteId)
        assertEquals(old.firstSeenAtEpochMs, updated.firstSeenAtEpochMs)
        assertTrue(updated.completedByCanvas(2L))
    }

    @Test fun dateOnlyPreservesSameDayPrecisionButNotAnotherDay() {
        val exact = calendar("20270102T200000")
        val original = AssignmentMerge.mergeCalendar("a", listOf(exact), emptyList(), 1L).single()
        val same = AssignmentMerge.mergeCalendar("a", listOf(calendar("20270102")), listOf(original), 2L).single()
        assertEquals(exact.dueAtEpochMs, same.dueAtEpochMs)
        val next = AssignmentMerge.mergeCalendar("a", listOf(calendar("20270103")), listOf(same), 3L).single()
        assertEquals("date_only", next.submissionTypes)
        val precise = AssignmentMerge.mergeCalendar("a", listOf(calendar("20270103T180000")), listOf(next), 4L).single()
        assertEquals(calendar("20270103T180000").dueAtEpochMs, precise.dueAtEpochMs)
        assertEquals("", precise.submissionTypes)
    }

    @Test fun deadlineUsesOneInstantAndKeepsLocation() {
        val date = LocalDate.of(2027, 1, 2)
        val work = Todo(title = "实验报告", kind = HOMEWORK, place = "北楼", end = "18:00")
        assertEquals(PlanField.Deadline, work.clockField)
        assertEquals("截止时间", work.clockField.label)
        val updated = work.withPickedClock(work.clockField, date, personal(date).copy(startTime = "23:59", endTime = "10:00"))
        assertEquals("23:59", updated.time)
        assertEquals("2027-01-02", updated.day)
        assertEquals("北楼", updated.place)
        assertEquals(null, updated.end)
        assertEquals(null, updated.schedule())
        assertEquals(PlanField.Deadline, Todo(kind = OTHER).clockField)
    }

    @Test fun eventRetainsRangeUntilConvertedToHomework() {
        val day = LocalDate.of(2027, 1, 2)
        for (kind in listOf(MEETING, TALK)) {
            val event = Todo(kind = kind, day = day.toString(), time = "18:00", leads = listOf(15))
            assertEquals(PlanField.Start, event.clockField)
            val edited = event.withPickedClock(PlanField.End, day, personal(day).copy(endTime = "20:30"))
            assertEquals("18:00", edited.schedule()?.startTime)
            assertEquals("20:30", edited.schedule()?.endTime)
            val work = edited.reclassify(HOMEWORK)
            assertEquals(null, work.end)
            assertEquals(null, work.leads)
        }
    }

    @Test fun preferExplicitDeadlineOverOpeningTime() {
        val day = LocalDate.of(2027, 1, 2)
        val work = requireNotNull(recognize("作业开放时间：今天 09:00，截止时间：明天 20:00", day))
        assertEquals("2027-01-03", work.day)
        assertEquals("20:00", work.time)
        val dateOnly = requireNotNull(recognize("作业开放时间：今天 09:00，截止日期：明天", day))
        assertEquals(null, dateOnly.time)
        val range = requireNotNull(recognize("请在明天 13:00-15:00 提交作业", day))
        assertEquals("15:00", range.time)
        assertEquals(null, range.end)
    }

    @Test fun exactQuietBoundaryStillSchedulesBeforeDue() {
        val due = time(2,8)
        assertEquals(listOf(time(1,22,55)), Reminders.reminderTimes(due, listOf(2,1), true))
        assertEquals(listOf(due), Reminders.reminderTimes(time(2,8,1), listOf(1), true))
    }

    @Test fun quietTimeMovesRemindersBeforeOvernightDeadline() {
        assertEquals(listOf(time(1, 22, 55)), Reminders.reminderTimes(time(2, 1), listOf(2, 1), true))
        assertEquals(listOf(time(2, 8)), Reminders.reminderTimes(time(2, 9), listOf(2, 1), true))
        assertEquals(listOf(time(1, 23), time(2, 0)), Reminders.reminderTimes(time(2, 1), listOf(2, 1), false))
    }

    @Test fun rescheduleAndCancelAfterSubmission() {
        val now = time(1, 10)
        val original = AssignmentMerge.mergeCalendar("a", listOf(calendar("20270102T200000")), emptyList(), now).single()
        val changed = AssignmentMerge.mergeCalendar("a", listOf(calendar("20270102T220000")), listOf(original), now).single()
        fun plan(item: com.toddvibeslop.tjinformationaggregation.notices.data.AssignmentEntity) =
            Reminders.deadlinePlan(item, now, listOf(24, 2), false)
        val oldPlan = requireNotNull(plan(original))
        val newPlan = requireNotNull(plan(changed))
        assertTrue(oldPlan.tag != newPlan.tag)
        assertEquals(7200000L, newPlan.next - oldPlan.next)
        assertEquals(null, plan(changed.copy(submittedAtEpochMs = now)))
        assertEquals(null, plan(changed.copy(excused = true)))
        assertEquals(null, plan(changed.copy(locallyCompleted = true)))
        assertEquals(null, plan(changed.copy(submissionTypes = "date_only")))
        assertEquals(null, plan(changed.copy(dueAtEpochMs = now)))
    }
}
