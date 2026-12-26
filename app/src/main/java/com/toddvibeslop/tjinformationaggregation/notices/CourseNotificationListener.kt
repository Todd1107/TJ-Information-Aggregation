package com.toddvibeslop.tjinformationaggregation.notices

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.room.withTransaction
import com.toddvibeslop.tjinformationaggregation.notices.data.NoticeEntity
import com.toddvibeslop.tjinformationaggregation.notices.data.NoticesDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

internal enum class PushSource(val packageName: String, val label: String) {
    Learning("com.chaoxing.mobile", "学习通"),
    Zhidao("com.able.wisdomtree", "知到"),
}

internal const val DEVICE_SOURCE = "device"
internal const val DEVICE_ACCOUNT = "local"

internal fun pushSettings(context: Context) =
    context.getSharedPreferences("course_notifications", Context.MODE_PRIVATE)

internal fun hasNotificationAccess(context: Context): Boolean =
    context.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(
        ComponentName(context, CourseNotificationListener::class.java),
    )

class CourseNotificationListener : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onListenerConnected() {
        super.onListenerConnected()
        activeNotifications?.forEach(::onNotificationPosted)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val source = PushSource.entries.firstOrNull { it.packageName == sbn.packageName } ?: return
        if (!pushSettings(this).getBoolean(source.packageName, false)) return
        val item = deviceNotice(source, sbn.notification, sbn.postTime) ?: return
        scope.launch {
            if (pushSettings(applicationContext).getBoolean(source.packageName, false)) {
                saveDeviceNotice(NoticesDatabase.get(applicationContext), item)
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

internal fun deviceNotice(source: PushSource, notification: Notification, time: Long): NoticeEntity? {
    if (notification.flags and (Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_ONGOING_EVENT) != 0) return null
    val extras = notification.extras
    val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
    val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
        ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
    if (title.isBlank() && text.isBlank()) return null
    val content = text.take(5000)
    val heading = title.ifBlank { source.label }.take(300)
    val hash = CanvasHtml.sha256("${source.packageName}\n$heading\n$content")
    return NoticeEntity(
        sourceId = DEVICE_SOURCE, accountKey = DEVICE_ACCOUNT, remoteId = hash,
        courseId = source.packageName, courseName = source.label, title = heading,
        summary = CanvasHtml.summary(content), body = content, author = null, originalUrl = "",
        postedAtEpochMs = time, createdAtEpochMs = time, fetchedAtEpochMs = time, firstSeenAtEpochMs = time,
        contentHash = hash, isRead = false, readAtEpochMs = null,
    )
}

internal suspend fun saveDeviceNotice(database: NoticesDatabase, item: NoticeEntity) {
    database.withTransaction {
        val dao = database.noticeDao()
        if (dao.findNotice(DEVICE_SOURCE, DEVICE_ACCOUNT, item.remoteId) == null) {
            dao.upsertNotices(listOf(item))
        }
    }
}
