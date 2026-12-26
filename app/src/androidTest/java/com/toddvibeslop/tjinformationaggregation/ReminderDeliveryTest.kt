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
    @Test fun testNotificationReachesSystemWithTapAction() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        assumeTrue(Reminders.allowed(context))
        val manager = context.getSystemService(NotificationManager::class.java)
        val tag = "delivery-test-" + UUID.randomUUID()
        try {
            Reminders.send(context, tag, "deadline", "聚·济测试", "测试提醒", "test", "test", true)
            val notification = manager.activeNotifications.firstOrNull { it.tag == tag }?.notification
            assertNotNull(notification)
            assertNotNull(notification!!.contentIntent)
            assertTrue(notification.channelId == "deadline")
        } finally {
            manager.cancel(tag, 1)
        }
    }
}
