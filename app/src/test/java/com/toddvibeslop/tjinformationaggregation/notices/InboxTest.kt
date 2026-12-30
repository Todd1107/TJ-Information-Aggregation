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

    @Test fun trustedClarificationStaysInOneThread() {
        val start = message(PushSource.QQ, "明天开班会，请大家准时参加", now, "材料学一班").copy(author = "周老师")
        val detail = message(PushSource.QQ, "地点：南楼 202", now + 500, start.title).copy(author = "组长")
        val rules = RecognitionRules(listOf(FilterRule(FilterType.Trusted, "组长", "QQ", start.title)))
        val board = inbox(listOf(start, detail), emptyList(), emptyList(), emptyList(), now, rules)
        assertEquals("南楼 202", board.tasks.single().task.place)
        assertEquals(listOf(start, detail), board.originals(start))
        assertEquals(1, inbox(listOf(start, detail), emptyList(), emptyList(), emptyList(), now).originals(start).size)
        assertEquals(1, inbox(listOf(start, detail.copy(body = "老师，地点是南楼 202 吗？")), emptyList(),
            emptyList(), emptyList(), now, rules).originals(start).size)
    }

    @Test fun manualChildIsReversibleAndCreatesNoSecondAlarm() {
        val a = Todo(title = "例会", kind = MEETING, day = day.toString(), time = "13:00")
        val b = a.copy(id = "local:child", parent = a.id, title = "补充")
        fun project(vararg tasks: Todo) = inbox(emptyList(), emptyList(), emptyList(), tasks.toList(), now)
        val board = project(a, b)
        assertEquals(listOf(b), board.tasks.single().children)
        assertEquals(1, board.appointments.size)
        assertEquals(0, project(a.copy(done = true), b).appointments.size)
        assertEquals(2, project(a, b.copy(parent = null)).tasks.size)
        assertEquals(1, project(b).tasks.size)
    }

    @Test fun separateOneRawFragmentAndRestoreOriginal() {
        val a = message(PushSource.QQ, "明天开班会，请大家准时参加", now, "材料学一班").copy(author = "周老师")
        val b = message(PushSource.QQ, "地点：南楼 202", now + 500, a.title).copy(author = a.author)
        val patch = Todo(b.taskId(), "去南楼", MEETING, edited = true, standalone = true)
        val board = inbox(listOf(a,b), emptyList(), emptyList(), listOf(patch), now)
        assertEquals(2, board.tasks.size)
        assertEquals(listOf(a), board.originals(a))
        val separated = requireNotNull(board.byNotice[b.identity]).task
        assertEquals(patch.id, separated.id)
        assertTrue(separated.review.isNotBlank())
        assertNull(separated.schedule())
    }

    @Test fun customLeadTimesRespectQuietAndDateOnly() {
        val task = Todo(title = "课程练习", kind = HOMEWORK, day = day.toString(), time = "15:00", leads = listOf(10,60,60))
        assertEquals(listOf(now + 5 * 3600000, now + 6 * 3600000 - 600000), Reminders.homeworkTimes(task, now, emptyList(), true))
        assertTrue(Reminders.homeworkTimes(task.copy(leads = emptyList()), now, listOf(2), true).isEmpty())
        assertTrue(Reminders.homeworkTimes(task.copy(done = true), now, listOf(2), true).isEmpty())
        assertEquals(listOf(now), Reminders.homeworkTimes(task.copy(time = null), now, listOf(2), true))
    }

    @Test fun completionResolvesTheLatestVersionByIdAndCannotUndoOrRevive() {
        val original = Todo(title = "计划", kind = MEETING, day = day.toString(), time = "10:00")
        val changed = original.copy(title = "新计划", time = "11:00")
        fun board(vararg items: Todo) = Inbox(items.map { TaskRow(it) })
        assertEquals(changed, board(Todo(), changed).completionTarget(original.id, now)?.task)
        assertNull(board().completionTarget(original.id, now))
        assertNull(board(original.copy(done = true)).completionTarget(original.id, now))
        assertNull(board(original.copy(dismissed = true)).completionTarget(original.id, now))
        assertNull(board(original, changed).completionTarget(original.id, now))
    }

    @Test fun overdueTasksStillAllowManualConfirmation() {
        val row = TaskRow(Todo(title = "补交", day = day.toString(), time = "08:00"))
        assertTrue(row.task.inHistory(now))
        assertEquals(row, Inbox(listOf(row)).completionTarget(row.task.id, now))
    }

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

    @Test fun looseWordsAndPersonalPlansAreNotAnnouncements() {
        for (text in listOf("我已经到考场了", "考场", "你准备好明天开会了吗", "我今晚7点开会",
            "我想申请奖学金", "我也要选课", "谁去听明天的讲座", "今天作业好难", "考场在哪",
            "下周的论文好难写", "我明天去签到", "他明天参加会议", "听说停课了")) {
            assertNull(text, recognize(text, day, "课程群", "助教", chat = true))
        }
        assertNull(recognize("今晚7点开会", day, "周末闲聊", chat = true))
        assertNotNull(recognize("考场调整为南楼二层，请同学们查收", day, chat = true))
        assertNotNull(recognize("明天停课", day, chat = true))
        assertNotNull(recognize("请在周五前提交实验报告", day, chat = true))
    }

    @Test fun cachedChatRemovedBeforeGroupingAndSearchButManualCorrectionsAreSafe() {
        val stale = message(PushSource.QQ, "我今晚七点开会")
        val other = message(PushSource.Learning, stale.body)
        val board = inbox(listOf(stale, other), emptyList(), emptyList(), emptyList(), now)
        assertFalse(board.accepts(stale))
        assertTrue(board.accepts(other))
        assertEquals(listOf(other), board.tasks.single().notices)
        assertTrue(board.messages.isEmpty())
        val old = Todo(stale.taskId(), "会议", MEETING, day.toString(), "19:00")
        val removed = inbox(listOf(stale), emptyList(), emptyList(), listOf(old), now)
        assertTrue(removed.tasks.isEmpty())
        assertTrue(removed.appointments.isEmpty())
        val edited = inbox(listOf(stale), emptyList(), emptyList(), listOf(old.copy(edited = true)), now)
        assertTrue(edited.accepts(stale))
        assertEquals("19:00", edited.appointments.single().startTime)
    }

    @Test fun questionsToStaffNeverBecomeAnnouncementsOrTasks() {
        for (body in listOf(
            "@张老师 请问实训材料需要交电子版还是纸质版",
            "老师您好，明天的会议能否请假",
            "助教，实验报告要交到哪一个平台，后面还有很长的一段说明文字",
            "想确认一下本次作业的时间，可以在周末之前交",
            "老师好，刚刚发的材料需要我们每组准备两份",
            "请问什么时候提交预习报告",
            "本次作业需要在什么时间之前交",
            "实验报告要交几份吗", "考试时间是下周一吗，刚才没听清楚，麻烦再说一遍，谢谢",
            "明天的习题课需不需要提前报名",
        )) {
            assertNull(body, recognize(body, day, "材料学课程群", "学生", listOf("材料学"), true))
        }
        assertEquals(HOMEWORK, recognize("@全体成员 请同学们周四前提交作业，有问题请咨询助教", day,
            "材料学课程群", "老师", chat = true)?.kind)
        assertEquals(TALK, recognize("明天14:00习题课自愿报名，欢迎大家提问", day, chat = true)?.kind)
    }

    @Test fun eventFragmentsShareOneDetailAndOneScheduleSlot() {
        fun part(body: String, delay: Long) =
            message(PushSource.QQ, body, now + delay, "材料学一班").copy(author = "助教")
        val first = part("明天开班会，请大家准时参加", 0)
        val time = part("时间：下午2:00-3:00", 5000)
        val place = part("地点：南楼 202", 10000)
        val question = part("老师您好，会议需要签到吗", 12000).copy(author = "学生")
        val board = inbox(listOf(place, first, question, time), emptyList(), emptyList(), emptyList(), now)
        val task = board.tasks.single().task
        assertEquals(first.taskId(), task.id)
        assertEquals(day.plusDays(1).toString(), task.day)
        assertEquals("14:00", task.time)
        assertEquals("15:00", task.end)
        assertEquals("南楼 202", task.place)
        assertEquals(1, board.appointments.size)
        assertEquals(listOf(first, time, place), board.originals(first))
        assertTrue(board.display(first).body.endsWith(place.body))
        assertFalse(board.accepts(question))
        assertFalse(board.accepts(time))
    }

    @Test fun keepIndependentSpeakersAndTasksSeparate() {
        val first = message(PushSource.WeChat, "请同学们提交实验报告", now).copy(author = "陈老师")
        val deadline = first.copy(body = "截止时间：明天 18:00", remoteId = "part", postedAtEpochMs = now + 500)
        for (unrelated in listOf(deadline.copy(author = "学生"), deadline.copy(author = null),
            deadline.copy(title = "另一个群"), deadline.copy(courseId = PushSource.QQ.packageName),
            deadline.copy(body = "老师，截止时间是否要提前"), deadline.copy(postedAtEpochMs = now + CHAT_WINDOW + 1),
            deadline.copy(body = "请同学们上传课程论文"), deadline.copy(body = "另一个任务，提交预习报告"))) {
            val buffer = ChatSeriesBuffer()
            buffer.add(first, emptyList())
            assertEquals(listOf(unrelated), buffer.add(unrelated, emptyList()).rows)
        }
        val merged = inbox(listOf(first,deadline),emptyList(),emptyList(),emptyList(),now)
        assertEquals("18:00", merged.tasks.single().task.time)
        assertEquals(day.plusDays(1).toString(), merged.tasks.single().task.day)
        val other = deadline.copy(body = "请同学们提交课程论文")
        assertEquals(2, inbox(listOf(first,other),emptyList(),emptyList(),emptyList(),now).tasks.size)
    }

    @Test fun followUpParagraphWithRelativeHandInTimeIsNotAnotherHomework() {
        val first = message(PushSource.WeChat, "大家按作业要求完成预习报告，写清实验流程并列好表格。").copy(author = "助教")
        val second = message(PushSource.WeChat,
            "有关作业交的时间，本周实验开始之前把报告放在讲台，大家按小组顺序整理好，记得写清班级和组号，不用单独提交电子版。",
            now + 144000).copy(author = "助教")
        val batch = inbox(listOf(second, first), emptyList(), emptyList(), emptyList(), now)
        val item = batch.tasks.single()
        assertEquals(first.taskId(), item.task.id)
        assertNull(item.task.epoch)
        assertEquals(first.body + "\n" + second.body, item.notices.single().body)
        assertEquals(listOf(first, second), batch.originals(first))
        val another = second.copy(body = "下一次作业交的时间是周四，请提交新作业")
        assertEquals(2, inbox(listOf(first,another), emptyList(), emptyList(), emptyList(), now).tasks.size)
    }

    @Test fun weakFragmentNeedsARealFollowUpBeforeBeingRetained() {
        val first = message(PushSource.QQ, "研究组例会", now).copy(author = "小组长")
        val buffer = ChatSeriesBuffer()
        assertNull(buffer.add(first, emptyList()).hit)
        val details = first.copy(body = "时间：明天 09:00", remoteId = "time", postedAtEpochMs = now + 5000)
        val merged = buffer.add(details, emptyList())
        assertEquals(MEETING, merged.hit?.kind)
        assertEquals("09:00", merged.hit?.time)
        assertEquals(2, merged.rows.size)
        buffer.expire(now + CHAT_WINDOW + 1)
        assertFalse(buffer.pending)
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
