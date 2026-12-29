package com.toddvibeslop.tjinformationaggregation.notices

import com.toddvibeslop.tjinformationaggregation.campusZone
import com.toddvibeslop.tjinformationaggregation.notices.data.*
import com.toddvibeslop.tjinformationaggregation.school.web.canResumeLogin
import java.time.LocalDate
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class SyncPolicyTest {
    private val event = Todo("sample", "例会", MEETING, "2027-01-11", "14:00", "15:00", "南楼")
    private val now = event.epoch!! - 48 * 3600000L

    @Test fun oneInterruptedAttemptCanResumeOnce() {
        val start = 10L
        val later = start + 1800000L
        assertFalse(canResumeLogin("pending", 1, start, later - 1))
        assertTrue(canResumeLogin("pending", 1, start, later))
        assertFalse(canResumeLogin("pending", 2, start, later))
        for (reason in listOf(null, "sms", "captcha", "rejected"))
            assertFalse(canResumeLogin(reason, 1, start, later))
    }

    @Test fun editedRoomSurvivesRestartAndRescheduling() {
        val edit = event.copy(place = "北楼").savedOver(event)
        val restored = Json.decodeFromString<Todo>(Json.encodeToString(edit))
        val changed = event.copy(time = "16:00", end = "18:00").applyLocal(restored, false)
        assertEquals("北楼", changed.schedule()?.room)
        assertEquals("16:00", changed.schedule()?.startTime)
        assertEquals("18:00", changed.schedule()?.endTime)
        assertNull(changed.applyLocal(restored, true).schedule())
        assertNotNull(changed.applyLocal(restored, false).schedule())
    }

    @Test fun clearingDateResistsLaterSourceChanges() {
        val edit = event.copy(day = null, time = null, end = null).savedOver(event)
        val updated = event.copy(time = "15:00").applyLocal(edit, false)
        assertNull(updated.time)
        assertNull(updated.schedule())
    }

    @Test fun onlyTimedEventsEnterSchedule() {
        for (item in listOf(event, event.copy(kind = TALK))) {
            assertNotNull(item.schedule())
            assertNull(item.copy(done = true).schedule())
            assertNull(item.copy(dismissed = true).schedule())
            assertNull(item.copy(time = null).schedule())
            assertNull(item.copy(kind = HOMEWORK).schedule())
            assertNull(item.copy(kind = OTHER).schedule())
        }
    }

    @Test fun onlyActiveHomeworkGetsDeadlines() {
        val work = event.copy(kind = HOMEWORK)
        fun times(t: Todo) = Reminders.homeworkTimes(t, now, listOf(2,24), false)
        assertEquals(listOf(now + 24*3600000L, now + 46*3600000L), times(work))
        for (item in listOf(event, event.copy(kind = TALK), event.copy(kind = OTHER),
            work.copy(done = true), work.copy(dismissed = true), work.copy(day = null),
            work.copy(day = "2026-10-01"))) assertTrue(times(item).isEmpty())
        assertEquals(listOf(LocalDate.parse(work.day).atTime(9,0).atZone(campusZone)
            .toInstant().toEpochMilli()), times(work.copy(time = null)))
    }

    @Test fun calendarPlaceholderUpgradeKeepsLocalEditAndNewDeadline() {
        val original = AssignmentEntity(CANVAS_SOURCE_ID, "owner", "calendar:12", "calendar",
            "课程", "作业", "", event.epoch, null, null, null, "", "", false, null, null, null, "", now, now)
        fun board(a: AssignmentEntity, edits: List<Todo>) = inbox(emptyList(), listOf(a), emptyList(), edits, now)
        val before = board(original, emptyList()).tasks.single().task
        val edit = before.copy(title = "实验报告").savedOver(before)
        val changed = original.copy(remoteId = "3:12", courseId = "3", dueAtEpochMs = event.epoch!! + 3600000)
        val after = board(changed, listOf(edit)).byAssignment.getValue("owner" to "3:12").task
        assertEquals(edit.title, after.title)
        assertEquals(changed.dueAtEpochMs, after.homeworkDue(now))
        assertNull(board(changed.copy(submittedAtEpochMs = now), listOf(edit)).tasks.single().task.homeworkDue(now))
        assertEquals("作业", board(changed.copy(accountKey = "other"), listOf(edit)).tasks.single().task.title)
    }

    @Test fun legacyEditsAreNotLost() {
        val local = event.copy(edited = true)
        assertEquals(local, event.copy(title = "改名", time = "13:00").applyLocal(local, false))
    }

    @Test fun chatRejectsSensitiveStringsEvenWithCourseTerms() {
        for (marker in listOf("短信验证码", "动态口令", "登录密码", "OTP", "verification code"))
            assertNull(recognize("明天开会 $marker", LocalDate.parse(event.day), sender = "助教", chat = true))
    }

    @Test fun encodedFeedEscapesRejected() {
        val base = "https://canvas.tongji.edu.cn/feeds/"
        val feeds = CanvasFeeds(base + "calendars/test.ics", listOf(CanvasRss("1","测试",base+"1.rss")), 1)
        feeds.validate()
        for (bad in listOf("%2e%2e/", "%252e%252e/", "..%2F", "..%5c"))
            assertTrue(runCatching { feeds.copy(calendar = base + bad + "test.ics").validate() }.isFailure)
    }
}
