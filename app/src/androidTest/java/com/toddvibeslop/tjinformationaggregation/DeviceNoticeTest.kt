package com.toddvibeslop.tjinformationaggregation

import android.app.Notification
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.toddvibeslop.tjinformationaggregation.notices.*
import com.toddvibeslop.tjinformationaggregation.notices.data.NoticesDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceNoticeTest {
    @Test fun bothAppsReadExpandedLinesAndConversationSenders() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val inbox = Notification.Builder(context, "test").setContentTitle("课程")
            .setStyle(Notification.InboxStyle().addLine("课堂签到").addLine("请及时完成")).build()
        val sender = android.app.Person.Builder().setName("老师").build()
        val chat = Notification.Builder(context, "test").setStyle(
            Notification.MessagingStyle(android.app.Person.Builder().setName("我").build())
                .addMessage("作业已发布", 100L, sender)
        ).build()
        assertEquals(listOf(ChatLine(100L, "老师", "作业已发布")), compatLines(chat))
        assertEquals(messageLines(chat), compatLines(chat))
        for (source in PushSource.entries) {
            assertEquals("课堂签到\n请及时完成", deviceNotice(source, inbox, 100L)?.body)
            val row = requireNotNull(deviceNotice(source, chat, 200L))
            assertEquals("老师", row.author)
            assertTrue(row.body.contains("作业已发布"))
            assertEquals("作业", pushCategory(row.title, row.body))
        }
    }

    @Test fun chatMessagesAreFilteredIndividuallyAndCanBeRescanned() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val sender = android.app.Person.Builder().setName("助教").build()
        val notification = Notification.Builder(context, "test").setStyle(
            Notification.MessagingStyle(android.app.Person.Builder().setName("我").build())
                .setConversationTitle("材料科学")
                .addMessage("明天去吃什么", 100L, sender)
                .addMessage("明天班会，时间：14:00-15:00", 200L, sender)
                .addMessage("请提交作业", 300L, sender)
        ).build()
        for (source in listOf(PushSource.WeChat, PushSource.QQ)) {
            fun scan(at: Long) = chatParts(notification, requireNotNull(deviceNotice(source, notification, at)))
                .filter { recognize(it.body, java.time.LocalDate.now(), it.title, it.author.orEmpty(), chat = true) != null }
            val entries = scan(400L)
            assertEquals(2, entries.size)
            assertEquals("材料科学", entries.first().title)
            assertEquals("助教", entries.first().author)
            assertEquals(2, entries.map { it.remoteId }.distinct().size)
            assertEquals(entries.map { it.remoteId }, scan(600L).map { it.remoteId })
        }
    }

    @Test fun sameTimestampPartsSurviveStorageAndChangeOnlyTheIntendedEvent() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val teacher = android.app.Person.Builder().setName("助教").build()
        val stamp = 1_800_000_000_000L
        val test = Notification.Builder(context, "test").setStyle(
            Notification.MessagingStyle(android.app.Person.Builder().setName("我").build())
                .setConversationTitle("模拟课程群")
                .addMessage("明天召开班会，请准时参加", stamp, teacher)
                .addMessage("时间：下午两点", stamp, teacher)
                .addMessage("地点：南楼 103", stamp, teacher)
                .addMessage("班会地点改为北楼 202", stamp, teacher)
        ).build()
        for (source in listOf(PushSource.WeChat, PushSource.QQ)) {
            val db = Room.inMemoryDatabaseBuilder(context, NoticesDatabase::class.java).build()
            try {
                val buffer = ChatSeriesBuffer()
                val parts = chatParts(test, requireNotNull(deviceNotice(source, test, stamp)))
                for (part in parts) {
                    val batch = buffer.add(part, emptyList())
                    if (batch.hit != null) for (row in batch.rows) saveDeviceNotice(db, row)
                }
                val rows = db.noticeDao().recentDevice(DEVICE_SOURCE, DEVICE_ACCOUNT, stamp)
                assertEquals(4, rows.size)
                val board = inbox(rows, emptyList(), emptyList(), emptyList(), stamp)
                val row = board.tasks.single()
                assertEquals(3, board.originals(row.notices.first()).size)
                assertEquals(1, row.changes.size)
                assertEquals("北楼 202",row.task.place)
                assertEquals("14:00",board.appointments.single().startTime)
            } finally { db.close() }
        }
    }

    @Test fun plainTextSurvivesEmptyExpandedText() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val data = Notification.Builder(context, "test").setContentTitle("课程通知")
            .setContentText("期中考试安排").build()
        data.extras.putCharSequence(Notification.EXTRA_BIG_TEXT, " ")
        val row = requireNotNull(deviceNotice(PushSource.Learning, data, 100L))
        assertEquals("期中考试安排", row.body)
        assertEquals("考试", pushCategory(row.title, row.body))
    }

    @Test fun testNotificationsPreserveReadStateAndSeparateSources() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, NoticesDatabase::class.java).build()
        try {
            val message = Notification.Builder(context, "test")
                .setContentTitle("测试课程")
                .setContentText("摘要")
                .setStyle(Notification.BigTextStyle().bigText("测试通知正文"))
                .build()
            val first = requireNotNull(deviceNotice(PushSource.Learning, message, 100L))
            val second = requireNotNull(deviceNotice(PushSource.Zhidao, message, 200L))
            val dao = database.noticeDao()
            saveDeviceNotice(database, first)
            dao.setRead(DEVICE_SOURCE, DEVICE_ACCOUNT, first.remoteId, true, 150L)
            saveDeviceNotice(database, first.copy(postedAtEpochMs = 300L))
            saveDeviceNotice(database, second)
            val entries = dao.listNotices(DEVICE_SOURCE, DEVICE_ACCOUNT)
            assertEquals(2, entries.size)
            assertEquals("测试通知正文", entries.first().body)
            assertEquals("知到", entries.first().courseName)
            assertTrue(entries.last().isRead)
            val updated = first.copy(body = "新内容", contentHash = "changed", postedAtEpochMs = 400L)
            saveDeviceNotice(database, updated)
            val saved = dao.findNotice(DEVICE_SOURCE, DEVICE_ACCOUNT, first.remoteId)!!
            assertEquals("新内容", saved.body)
            assertEquals(100L, saved.firstSeenAtEpochMs)
            assertTrue(saved.isRead)
            assertEquals(2, dao.listNotices(DEVICE_SOURCE, DEVICE_ACCOUNT).size)
            message.flags = message.flags or Notification.FLAG_GROUP_SUMMARY
            assertNull(deviceNotice(PushSource.Learning, message, 400L))
        } finally {
            database.close()
        }
    }
}
