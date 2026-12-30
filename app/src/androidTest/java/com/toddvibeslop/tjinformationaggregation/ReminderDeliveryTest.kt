package com.toddvibeslop.tjinformationaggregation

import android.app.NotificationManager
import androidx.test.platform.app.InstrumentationRegistry
import com.toddvibeslop.tjinformationaggregation.notices.Reminders
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.UUID

class ReminderDeliveryTest {
    // NotificationManager publishes asynchronously, particularly on a freshly booted device.
    private fun waitFor(manager: NotificationManager, tag: String, timeout: Long): android.app.Notification? {
        val limit = android.os.SystemClock.elapsedRealtime() + timeout
        do {
            manager.activeNotifications.firstOrNull { it.tag == tag }?.let { return it.notification }
            android.os.SystemClock.sleep(50)
        } while (android.os.SystemClock.elapsedRealtime() < limit)
        return null
    }

    @Test fun unsupportedSourcesNeverReachTheNotificationManager() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(Reminders.allowed(context))
        val manager = context.getSystemService(NotificationManager::class.java)
        val tag = "blocked-test-" + UUID.randomUUID()
        try {
            for (channel in listOf("device", "chat", "lessons", "other")) {
                Reminders.send(context, tag, channel, "测试", "测试", "test", "test", true)
            }
            org.junit.Assert.assertNull(waitFor(manager, tag, 1000))
        } finally {
            manager.cancel(tag, 1)
        }
    }

    @Test fun deadlineOnlyOffersSnoozeIfThereIsStillTime() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(Reminders.allowed(ctx))
        val manager = ctx.getSystemService(NotificationManager::class.java)
        for (ttl in listOf(120000L, 1200000L)) {
            val tag = "action-test-" + UUID.randomUUID()
            try {
                Reminders.send(ctx, tag, "deadline", "测试", "测试", "test", "test", true, ttl)
                val note = requireNotNull(waitFor(manager, tag, 5000))
                val actions = note.actions.orEmpty()
                if (ttl < 600000L) assertTrue(actions.isEmpty())
                else {
                    assertTrue(actions.single().title.toString().contains("10 分钟"))
                    assertTrue(!actions.single().actionIntent.isActivity)
                }
            } finally { manager.cancel(tag, 1) }
        }
    }

    @Test fun testNotificationReachesSystemWithTapAction() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        assumeTrue(Reminders.allowed(context))
        val manager = context.getSystemService(NotificationManager::class.java)
        val tag = "delivery-test-" + UUID.randomUUID()
        try {
            Reminders.send(context, tag, "deadline", "聚·济测试", "测试提醒", "test", "test", true)
            val notification = waitFor(manager, tag, 5000)
            assertNotNull(notification)
            assertNotNull(notification!!.contentIntent)
            assertTrue(notification.channelId == "deadline")
            assertTrue(notification.contentIntent.isActivity)
            val alias = android.content.ComponentName(context, context.packageName + ".ReminderTarget")
            assertTrue(!context.packageManager.getActivityInfo(alias, 0).exported)
        } finally {
            manager.cancel(tag, 1)
        }
    }
}
