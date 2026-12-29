package com.toddvibeslop.tjinformationaggregation.notices

import com.toddvibeslop.tjinformationaggregation.notices.data.NoticeEntity
import com.toddvibeslop.tjinformationaggregation.notices.data.ONE_SOURCE_ID
import com.toddvibeslop.tjinformationaggregation.campusZone
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class InboxTest {
    private val day = LocalDate.of(2026, 11, 9)
    private val now = day.atTime(9,0).atZone(campusZone).toInstant().toEpochMilli()
    private fun message(source: PushSource, body: String, at: Long = now, group: String = "测试群") =
        NoticeEntity(DEVICE_SOURCE, DEVICE_ACCOUNT, source.name + at, source.packageName, source.label,
            group, body, body, null, "", at, at, at, at, source.name + at, false, null)

    @Test fun academicBulletinsNeverBecomeTasksEvenWithOldEdits() {
        for (title in listOf("请在明天18:00前提交作业", "今晚7点开会", "下周三晚七点半举办讲座")) {
            val bulletin = message(PushSource.Learning, "").copy(
                sourceId = ONE_SOURCE_ID, courseId = "pinned", title = title, courseName = "1 系统")
            val edit = Todo(bulletin.taskId(), title, MEETING, day.toString(), "19:00", edited = true)
            assertNull(bulletin.asTodo())
            for (edits in listOf(emptyList(), listOf(edit))) {
                val result = inbox(listOf(bulletin), emptyList(), emptyList(), edits, now)
                assertTrue(result.tasks.isEmpty())
                assertTrue(result.messages.isEmpty())
                assertTrue(result.appointments.isEmpty())
                assertTrue(result.byNotice.isEmpty())
            }
        }
    }

    @Test fun matchingGroupHomeworkStillAppearsWithoutBulletin() {
        val message = message(PushSource.QQ, "请在明天18:00前提交作业")
        val school = message.copy(sourceId = ONE_SOURCE_ID, courseId = "list")
        val result = inbox(listOf(school, message), emptyList(), emptyList(), emptyList(), now)
        val row = result.tasks.single()
        assertEquals(HOMEWORK, row.task.kind)
        assertEquals(listOf(message), row.notices)
        assertNotNull(row.task.homeworkDue(now))
        assertTrue(result.messages.isEmpty())
    }

    @Test fun invitationsStayReadableWithoutAnAutomaticReminder() {
        for (body in listOf("欢迎大家参加明天下午两点的座谈会", "今晚19:00讲座，感兴趣的同学可以参加",
            "【群公告】明天 14:00 开会，自愿报名", "明天召开会议，非必须参加，欢迎旁听")) {
            val item = message(PushSource.WeChat, body)
            assertNull(requireNotNull(recognize(body, day, sender = "老师", chat = true)).kind)
            val prior = Todo(item.taskId(), "原自动待办", MEETING, day.toString(), "15:00", done = true)
            for (edits in listOf(emptyList(), listOf(prior))) {
                val board = inbox(listOf(item), emptyList(), emptyList(), edits, now)
                assertEquals(item, board.messages.single().single())
                assertTrue(board.tasks.isEmpty())
                assertTrue(board.appointments.isEmpty())
            }
            val manual = prior.copy(done = false, edited = true)
            assertEquals(1, inbox(listOf(item), emptyList(), emptyList(), listOf(manual), now).appointments.size)
        }
    }

    @Test fun optionalExerciseSessionsAreScheduledExceptForAcademicBulletins() {
        val offer = requireNotNull(recognize("习题课自愿报名", day, chat = true))
        assertEquals(TALK, offer.kind)
        assertNull(offer.day)
        val body = "明天 14:00-15:00 举行习题课，欢迎参加，自愿报名"
        val item = message(PushSource.QQ, body)
        val bulletin = item.copy(sourceId = ONE_SOURCE_ID)
        val board = inbox(listOf(bulletin, item), emptyList(), emptyList(), emptyList(), now)
        assertEquals(TALK, board.tasks.single().task.kind)
        assertEquals(listOf(item), board.tasks.single().notices)
        assertEquals("14:00", board.appointments.single().startTime)
        assertEquals("15:00", board.appointments.single().endTime)
        assertTrue(board.messages.isEmpty())
        assertEquals(TALK, recognize("时间：明晚七点，欢迎参加，自愿报名", day,
            group = "物理习题课", sender = "助教", chat = true)?.kind)
    }

    @Test fun requiredAttendanceAndActualHomeworkRemainActionable() {
        assertEquals(MEETING, recognize("欢迎新同学，明天开班会，全班务必到场", day, chat = true)?.kind)
        assertEquals(TALK, recognize("欢迎提问，明天的讲座必须参加", day, chat = true)?.kind)
        assertEquals(HOMEWORK, recognize("请明天提交作业，欢迎提问", day, chat = true)?.kind)
    }

    @Test fun noGreetingAdviceOrDiscussion() {
        for (s in listOf("大家晚安","在线会议结束了","有谁知道作业几点交？","有人发了新消息","请注意防范诈骗",
            "作业已收齐，谢谢大家","明天的班会取消了")) {
            assertNull(recognize(s, day, "测试", "助教", chat = true)?.kind)
        }
        assertNull(recognize("讲义更新", day, chat = true))
        assertNotNull(recognize("讲义更新", day, "材料学一班", "", listOf("材料学"),true))
        assertNotNull(recognize("讲义更新", day, sender = "助教", chat = true))
    }

    @Test fun exactTimesAndRooms() {
        val event = requireNotNull(recognize("研究组例会\n时间：12月8日下午2:00-3:30\n地点：东楼 202", day, chat = true))
        assertEquals(MEETING, event.kind)
        assertEquals("2026-12-08", event.day)
        assertEquals("14:00", event.time)
        assertEquals("15:30", event.end)
        assertEquals("东楼 202", event.place)
        val talk = requireNotNull(recognize("下周三晚七点半举办讲座", day, chat = true))
        assertEquals(TALK, talk.kind)
        assertEquals("2026-11-18", talk.day)
        assertEquals("19:30", talk.time)
    }

    @Test fun invalidDatesAndVagueDeadlinesStayUnscheduled() {
        val t = recognize("请提交实验报告，截止时间为2月31日",day,chat=true)
        assertEquals(HOMEWORK, t?.kind)
        assertNull(t?.day)
        assertNull(recognize("请下节课前完成作业",day,chat=true)?.day)
        assertNull(recognize("讲座安排在第3-4节", day,chat=true)?.day)
    }

    @Test fun forwardsMergeAndRetainCorrectionWhenSourceOrderChanges() {
        val content = "明天10:00开会，请各位准时参加"
        val a = message(PushSource.WeChat, "@所有人 $content")
        val b = message(PushSource.QQ, content, now+1000)
        val result = inbox(listOf(a,b), emptyList(), emptyList(), emptyList())
        val row = result.tasks.single()
        assertEquals(2,row.notices.size)
        assertTrue(result.messages.isEmpty())
        assertEquals("11:00", result.appointments.single().endTime)
        val changed = row.task.copy(time="14:00",edited=true)
        val moved = inbox(listOf(b,a), emptyList(), emptyList(),listOf(changed))
        assertEquals("14:00", moved.appointments.single().startTime)
        assertFalse(changed.inHistory(requireNotNull(changed.epoch)+1000))
        assertNull(changed.copy(done = true).schedule())
        val removed = inbox(listOf(a,b),emptyList(),emptyList(),listOf(changed.copy(dismissed=true)))
        assertEquals(2,removed.messages.single().size)
        assertTrue(removed.tasks.isEmpty())
    }

    @Test fun orderSeparatesUndatedAndMessages() {
        val notice = message(PushSource.Learning,"选课安排已调整，请查看通知")
        val later = message(PushSource.QQ,"请在明天18:00前提交作业",now+10)
        val earlier = message(PushSource.WeChat,"今晚7点开会",now+20)
        val copy = message(PushSource.QQ,"转发：选课安排已调整，请查看通知",now+30)
        val other = message(PushSource.Zhidao,"请查看新课程",now+15)
        val manual = Todo(title="待定")
        val batch = inbox(listOf(notice,later,earlier,copy,other),emptyList(),emptyList(),listOf(manual))
        assertEquals(listOf(MEETING,HOMEWORK,OTHER), batch.tasks.map { it.task.kind })
        assertEquals(listOf(2,1),batch.messages.map { it.size })
        val old = notice.copy(sourceId=ONE_SOURCE_ID,courseId="pinned",postedAtEpochMs=now-31L*86400000)
        assertFalse(old.recent(now))
        assertTrue(inbox(listOf(old),emptyList(),emptyList(),emptyList()).messages.isEmpty())
    }
}
