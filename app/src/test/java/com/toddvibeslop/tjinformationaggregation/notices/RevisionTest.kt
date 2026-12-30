package com.toddvibeslop.tjinformationaggregation.notices

import com.toddvibeslop.tjinformationaggregation.campusZone
import com.toddvibeslop.tjinformationaggregation.notices.data.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class RevisionTest {
    private val now = LocalDate.of(2026, 11, 9).atTime(10,0).atZone(campusZone).toInstant().toEpochMilli()
    private fun chat(body: String, offset: Long = 0, group: String = "测试课程群",
                     author: String = "助教", source: PushSource = PushSource.QQ) =
        NoticeEntity(DEVICE_SOURCE, DEVICE_ACCOUNT, source.name + offset, source.packageName, source.label,
            group, body, body, author, "", now + offset, now + offset, now, now, "$offset", false, null)
    private val work = chat("请在本周五 20:00 前提交第一次作业")
    private val event = chat("明天 14:00-15:00 召开班会，地点：南楼 102")
    private val later = chat("第一次作业截止时间从本周五延期至下周一 22:30", 3600000)
    private val rules = RecognitionRules(listOf(FilterRule(FilterType.Alias, "测试", course = "模拟课程")))
    private fun read(vararg rows: NoticeEntity, edits: List<Todo> = emptyList(),
                     config: RecognitionRules = rules, assignments: List<AssignmentEntity> = emptyList()) =
        inbox(rows.toList(), assignments, listOf("模拟课程"), edits, now, config)

    @Test fun longSequenceKeepsRequirementsAndAttachmentButExcludesQuestions() {
        val parts = listOf("请大家完成第一次作业", "截止时间：周五", "晚上 9:00", "格式：PDF",
            "要求：写清步骤", "文件名：组号", "附件：习题.pdf", "提交方式：线上上传")
            .mapIndexed { i, t -> chat(t, i * 65000L) }
        val question = chat("老师，作业是否能延期到下周一", 80000, author = "学生")
        val board = read(*(parts.reversed() + question).toTypedArray())
        val row = board.tasks.single()
        assertEquals(parts, board.originals(row.notices.single()))
        assertEquals("2026-11-13", row.task.day)
        assertEquals("21:00", row.task.time)
        assertFalse(board.accepts(question))
    }

    @Test fun splitMeetingReceiptSurvivesARebuild() {
        val parts = listOf("请大家准时参加组会", "下周一", "下午三点半", "南楼302", "会议号：123456")
            .mapIndexed { i, s -> chat(s, i * 20000L) }
        val board = read(*parts.toTypedArray())
        val t = board.tasks.single().task
        assertEquals("2026-11-16", t.day)
        assertEquals("15:30", t.time)
        assertEquals("南楼302", t.place)
        assertEquals(1, board.appointments.size)
    }

    @Test fun postponeUsesNewDateAndKeepsIdentityAndLocalEdits() {
        val before = read(work).tasks.single().task
        val corrected = before.copy(title = "第一份任务", note = "个人备注").savedOver(before)
        val row = read(later, work, edits = listOf(corrected)).tasks.single()
        assertEquals(before.id, row.task.id)
        assertEquals(corrected.title, row.task.title)
        assertEquals(corrected.note, row.task.note)
        assertEquals("2026-11-16", row.task.day)
        assertEquals("22:30", row.task.time)
        assertNotEquals(before.homeworkDue(now), row.task.homeworkDue(now))
        assertEquals(1, row.changes.size)
        val custom = before.copy(time = "13:00").savedOver(before)
        assertEquals("13:00", read(work, later, edits = listOf(custom)).tasks.single().task.time)
    }

    @Test fun movedRoomThenRescheduleThenCancellationStopsAgenda() {
        val room = chat("班会地点改为北楼 303", 500)
        val time = chat("班会改到周三 16:00-17:30", 2000)
        val board = read(event,room,time)
        val row = board.tasks.single()
        assertEquals("北楼 303", row.task.place)
        assertEquals("2026-11-11", row.task.day)
        assertEquals("17:30", row.task.end)
        assertEquals(2,row.changes.size)
        val last = chat("本次班会取消", 4000)
        val cancelled = read(last, room, time, event)
        assertTrue(cancelled.tasks.single().task.cancelled)
        assertTrue(cancelled.appointments.isEmpty())
        assertNull(cancelled.completionTarget(row.task.id))
        val restored = row.task.copy(acceptedRevision = last.taskId()).savedOver(row.task)
        assertEquals(1,read(event,room,time,last,edits=listOf(restored)).appointments.size)
    }

    @Test fun indefiniteDelayNeverLeavesOldAlarm() {
        val row = read(work, chat("第一次作业延期，时间另行通知", 500)).tasks.single()
        assertTrue(row.task.review.isNotEmpty())
        assertNull(row.task.homeworkDue(now))
        assertTrue(Reminders.homeworkTimes(row.task, now, listOf(2), false).isEmpty())
    }

    @Test fun ambiguousOrDifferentAuthorCannotReplaceDeadline() {
        val second = chat("请在周三18:00前提交第二次作业", 300)
        val change = chat("作业延期至周六", 500)
        val board = read(work, second, change)
        assertEquals(2,board.tasks.size)
        assertTrue(change.identity in board.unmatched)
        assertTrue(board.tasks.all { it.changes.isEmpty() })
        assertEquals(1,read(work, second, later).tasks.count { it.changes.isNotEmpty() })
        assertTrue(read(work, later.copy(author = "同学")).tasks.single().changes.isEmpty())
        assertTrue(read(work, later.copy(title = "别的群")).tasks.single().changes.isEmpty())
    }

    @Test fun partialThenCompleteAndManualConfirmation() {
        val start = chat("明天召开组会，请大家准时参加")
        val missing = read(start)
        assertTrue(missing.tasks.single().task.review.isNotBlank())
        assertTrue(missing.appointments.isEmpty())
        val draft = missing.tasks.single().task
        val fixed = draft.copy(time="14:00").savedOver(draft)
        assertEquals(1,read(start, edits = listOf(fixed)).appointments.size)
        assertEquals(1,read(start, chat("时间：下午三点", 500)).appointments.size)
    }

    @Test fun aliasBridgesCanvasWechatAndQQButNotOtherNumbers() {
        val canvas = AssignmentEntity(CANVAS_SOURCE_ID, "test", "2:1", "2", "模拟课程", "作业1", "",
            read(work).tasks.single().task.epoch, null, null, null, "", "", false, null, null, null, "test", now, now)
        val copy = chat("作业1请在周五20:00前提交", 300, "模拟课程教学群", source=PushSource.WeChat)
        val second = chat("第二次作业请于周五20:00前提交", 400)
        val board = read(work,copy,second,later, assignments = listOf(canvas))
        assertEquals(2,board.tasks.size)
        val t = board.byAssignment.getValue("test" to "2:1")
        assertEquals(3,t.notices.size)
        assertEquals("2026-11-16",t.task.day)
    }

    @Test fun rulesApplyPerPlatformAndSenderWithBlockPrecedence() {
        val allowed = FilterRule(FilterType.AllowGroup,work.title,"QQ")
        val speaker = FilterRule(FilterType.AllowSender, "助教","QQ",work.title)
        val rules = RecognitionRules(listOf(allowed,speaker))
        assertTrue(rules.allows(work))
        assertFalse(rules.allows(work.copy(title = work.title+"2")))
        assertFalse(rules.allows(work.copy(author = "其他助教")))
        assertTrue(rules.allows(work.copy(courseId = PushSource.WeChat.packageName, author = "其他人")))
        for (block in listOf(FilterRule(FilterType.BlockSender,"助教"), FilterRule(FilterType.BlockGroup,work.title),
            FilterRule(FilterType.Ignore,"第一次"))) {
            val board = read(work,config = RecognitionRules(rules.entries + block))
            assertFalse(board.accepts(work))
            assertTrue(board.tasks.isEmpty())
        }
        assertTrue(read(work.copy(sourceId = ONE_SOURCE_ID)).tasks.isEmpty())
    }

    @Test fun timeAndLocationBeforeTheTopicAreKeptOnlyWhenValidated() {
        val first = chat("时间：明天下午两点")
        val room = chat("地点：北楼 101", 1000)
        val topic = chat("请大家准时参加班会", 2000)
        assertFalse(read(first,room).accepts(first))
        val board = read(first,room,topic)
        assertEquals("14:00", board.appointments.single().startTime)
        assertEquals("北楼 101",board.tasks.single().task.place)
        assertEquals(3,board.originals(first).size)
        assertFalse(read(first,room,topic.copy(author = "其他人")).accepts(first))
    }

    @Test fun targetMustMatchEventAndGroup() {
        val other = chat("明天 16:00 举行组会", 200)
        val move = chat("组会延期至周三 16:00", 900)
        val board = read(event,other,move)
        assertEquals(2,board.tasks.size)
        assertEquals("2026-11-11",board.tasks.single { it.changes.isNotEmpty() }.task.day)
        assertTrue(read(work,later.copy(title = "测试另一班")).tasks.single().changes.isEmpty())
        assertFalse(read(work,chat("老师，请问第一次作业是否延期？", 300)).accepts(chat("老师，请问第一次作业是否延期？", 300)))
    }

    @Test fun cancellationAndFollowUpDoNotCreateDuplicateTasks() {
        val change = chat("第一次作业延期至下周一", 600)
        val clock = chat("截止时间：晚上10点", 900)
        val row = read(work, change, clock).tasks.single()
        assertEquals("22:00", row.task.time)
        assertEquals("2026-11-16", row.task.day)
        val stop = chat("第一次作业取消", 3000)
        assertNull(read(work, change, clock, stop).tasks.single().task.homeworkDue(now))
    }

    @Test fun crossSourceMeetingsRequireAgreement() {
        val copy = chat("请大家明天下午两点参加班会", 900,source=PushSource.WeChat)
        assertEquals(1,read(event, copy).appointments.size)
        assertEquals(2,read(event,copy.copy(body="明天下午三点召开班会")).appointments.size)
    }

    @Test fun anyRuleCanBeRemovedWithoutDeletingCachedData() {
        val first = chat("明天 14:00 召开会议")
        val other = chat("地点：演示楼 203", 800)
        val blocked = RecognitionRules(listOf(FilterRule(FilterType.Ignore, "演示楼", "QQ")))
        assertEquals("", read(first,other,config=blocked).tasks.single().task.place)
        assertEquals("演示楼 203", read(first,other).tasks.single().task.place)
    }

    @Test fun labelledSupplementsDoNotDropAGroupMention() {
        val a = chat("明天开班会，请全体准时参加")
        val b = chat("@所有人 【时间】下午两点", 600)
        val c = chat("【地点】北楼 103", 900)
        val result = read(a,b,c)
        assertEquals(3, result.originals(a).size)
        assertEquals("14:00",result.appointments.single().startTime)
        assertEquals("北楼 103",result.tasks.single().task.place)
    }

    @Test fun casualCorrectionsAndSensitiveFragmentsAreNotArchived() {
        val stranger = chat("改到周五吧", author = "同学")
        val other = chat("时间改到周六", author = "同学")
        val sensitive = chat("补充：登录密码及验证码", 10)
        assertFalse(read(stranger).accepts(stranger))
        assertFalse(read(other).accepts(other))
        assertFalse(read(event,sensitive).accepts(sensitive))
    }

    @Test fun sameNumberDoesNotMergeDifferentKindsOfWork() {
        val report = chat("请在周五20:00前提交第一次实验报告", 300)
        val extend = chat("第一次实验报告截止时间延长到下周二18:00", 500)
        val board = read(work,report,extend)
        assertEquals(2,board.tasks.size)
        assertEquals("2026-11-17", board.tasks.single { "实验报告" in it.task.title }.task.day)
        assertTrue(board.tasks.single { "作业" in it.task.title }.changes.isEmpty())
    }

    @Test fun noSubmissionNoticeCancelsOnlyTheNamedAssignment() {
        val two = chat("请在周五提交第二次作业", 300)
        val stop = chat("第二次作业不用交了", 700)
        val board = read(work, two, stop)
        assertEquals(2, board.tasks.size)
        assertTrue(board.tasks.single { it.task.cancelled }.task.title.contains("第二次"))
        assertNotNull(board.tasks.single { !it.task.cancelled }.task.homeworkDue(now))
    }

    @Test fun genericHandInParagraphBelongsToTheSpecificReportEvenWhenShortTitleOmitsHomework() {
        val details = chat("预习报告要求列出仪器和假设，写好记录表。请按要求完成课前作业。")
        val delivery = chat("模板已经上传到课程平台，作业上交时间在本周上课之前，请交报告的纸质版。", 136000)
        val separateTitle = read(details).tasks.single().task.title
        assertTrue("预习报告" in separateTitle && "作业" !in separateTitle)
        val board = read(delivery, details)
        assertEquals(1, board.tasks.size)
        assertEquals(listOf(details, delivery), board.originals(details))
        assertEquals(details.taskId(), board.tasks.single().task.id)
        assertFalse(board.accepts(delivery))
        val local = board.tasks.single().task.copy(done = true)
        assertTrue(read(details, delivery, edits = listOf(local)).tasks.single().task.done)
        val another = delivery.copy(body = "请完成实验报告，提交时间在本周上课前")
        assertEquals(2, read(details, another).tasks.size)
    }

    @Test fun laterClocksAndDifferentNumbersRemainIndependentAcrossBatches() {
        val task = chat("第一次预习报告要求记录实验步骤。请完成作业，截止时间：周三 16:00")
        for (body in listOf("作业提交时间为周三 20:00", "第二次作业提交时间为周四 16:00")) {
            val other = chat(body, 65000)
            assertEquals(2, read(task, other).tasks.size)
            assertEquals(listOf(task), read(task, other).originals(task))
        }
    }
}
