package com.toddvibeslop.tjinformationaggregation.notices

import android.app.Notification
import android.app.NotificationManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.lang.ref.WeakReference
import androidx.compose.runtime.mutableStateMapOf
import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.room.withTransaction
import com.toddvibeslop.tjinformationaggregation.notices.data.NoticeEntity
import com.toddvibeslop.tjinformationaggregation.notices.data.NoticesDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal enum class PushSource(val packageName: String, val label: String, val chat: Boolean = false) {
    Learning("com.chaoxing.mobile", "学习通"),
    Zhidao("com.able.wisdomtree", "知到"),
    WeChat("com.tencent.mm", "微信", true),
    QQ("com.tencent.mobileqq", "QQ", true),
}

internal const val DEVICE_SOURCE = "device"
internal const val DEVICE_ACCOUNT = "local"

internal fun pushSettings(context: Context) =
    context.getSharedPreferences("course_notifications", Context.MODE_PRIVATE)

internal fun hasNotificationAccess(context: Context): Boolean =
    context.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(
        ComponentName(context, CourseNotificationListener::class.java),
    )

private var listener = WeakReference<CourseNotificationListener>(null)
private var lastAttempt = -10_000L
private val checks = mutableStateMapOf<PushSource, String>()

internal fun pushStatus(source: PushSource, enabled: Boolean, access: Boolean): String = when {
    !enabled -> "监听已关闭"
    !access -> "需要通知访问权限"
    !connected -> "监听未连接 · 点刷新重试"
    else -> checks[source] ?: "监听已连接"
}

// Called on the main thread. A suspended or revoked listener cannot query the notification tray.
internal fun refreshDeviceNotices(context: Context, source: PushSource? = null) {
    val prefs = pushSettings(context)
    val capture = GroupCapture.get(context)
    if (capture.startedAt == 0L && !PushSource.entries.any {
            (source == null || source == it) && prefs.getBoolean(it.packageName, false)
        }) return
    if (!hasNotificationAccess(context)) return
    if (listener.get()?.scan(source) == true) return
    val now = SystemClock.elapsedRealtime()
    if (source == null && now - lastAttempt < 10_000) return
    lastAttempt = now
    val component = ComponentName(context, CourseNotificationListener::class.java)
    runCatching { NotificationListenerService.requestRebind(component) }
    // A failed OEM bind can remain registered as enabled. Reset only our own stale binding.
    if (android.os.Build.VERSION.SDK_INT >= 34) {
        val app = context.applicationContext
        Handler(Looper.getMainLooper()).postDelayed({
            if (!connected && lastAttempt == now && hasNotificationAccess(app) &&
                (capture.startedAt > 0L || PushSource.entries.any { prefs.getBoolean(it.packageName, false) })) {
                runCatching { NotificationListenerService.requestUnbind(component) }
                runCatching { NotificationListenerService.requestRebind(component) }
            }
        }, 1100L)
    }
}

internal fun pushCategory(title: String, body: String): String {
    val text = title + "\n" + body
    return when {
        "考试" in text || "测验" in text -> "考试"
        "签到" in text || "考勤" in text -> "签到"
        "作业" in text || "任务点" in text -> "作业"
        "公告" in text || "通知" in text || "课程" in text -> "课程通知"
        else -> "其他"
    }
}

class CourseNotificationListener : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val activeKeys = mutableMapOf<String, String>()
    private val handled = object : LinkedHashMap<String, String>(256, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 256
    }
    private val chatLock = Mutex()
    private var filters: List<FilterRule>? = null
    private var fragments = ChatSeriesBuffer()
    private var expiry: kotlinx.coroutines.Job? = null

    private fun trimFragments() {
        if (!fragments.pending || expiry?.isActive == true) return
        expiry = scope.launch {
            while (fragments.pending) {
                kotlinx.coroutines.delay(CHAT_WINDOW + 1)
                fragments.expire(System.currentTimeMillis())
            }
        }
    }

    private var coursesLoaded = -60_000L
    private var courseNames = emptyList<String>()
    private val changes = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)

    init {
        scope.launch {
            for (change in changes) {
                kotlinx.coroutines.delay(450)
                changes.tryReceive()
                com.toddvibeslop.tjinformationaggregation.AgendaReceiver.enqueue(applicationContext)
                try {
                    if (Reminders.settings(applicationContext).getBoolean("enabled", false))
                        Reminders.refresh(applicationContext)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // The records are already in Room. Rebuild on the next lifecycle refresh.
                }
            }
        }
    }

    private suspend fun courses(): List<String> {
        val now = SystemClock.elapsedRealtime()
        if (now - coursesLoaded >= 60_000) {
            courseNames = com.toddvibeslop.tjinformationaggregation.school.data.RoomSchoolRepository(applicationContext)
                .currentTimetable()?.courses.orEmpty().map { it.name }
            coursesLoaded = now
        }
        return courseNames
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        listener = WeakReference(this)
        connected = true
        scan(null)
    }

    internal fun scan(source: PushSource?): Boolean {
        val enabled = PushSource.entries.filter {
            (source == null || source == it) && pushSettings(this).getBoolean(it.packageName, false)
        }
        if (enabled.isEmpty() || !hasNotificationAccess(this)) return true
        val current = runCatching { activeNotifications }.getOrNull()
        if (current == null) {
            connected = false
            return false
        }
        connected = true
        for (platform in enabled) {
            val entries = current.filter { it.packageName == platform.packageName }.sortedBy { it.postTime }
            val count = entries.count { capture(platform, it) }
            checks[platform] = when {
                entries.isEmpty() -> "监听已连接 · 通知栏暂无消息"
                count == 0 -> "监听已连接 · 暂无可读正文"
                else -> "监听已连接 · 扫描到 ${count} 条"
            }
        }
        return true
    }

    private fun disconnected() {
        activeKeys.clear()
        if (listener.get() !== this) return
        listener.clear()
        activeActions.clear()
        checks.clear()
        connected = false
        val app = applicationContext
        val delay = (10_000 - (SystemClock.elapsedRealtime() - lastAttempt)).coerceAtLeast(1500L)
        Handler(Looper.getMainLooper()).postDelayed({
            if (!connected) refreshDeviceNotices(app)
        }, delay)
    }

    override fun onListenerDisconnected() {
        disconnected()
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val source = PushSource.entries.firstOrNull { it.packageName == sbn.packageName } ?: return
        val normal = pushSettings(this).getBoolean(source.packageName, false)
        val archive = if (source.chat) GroupCapture.get(this) else null
        val session = archive?.startedAt ?: 0L
        if ((!normal && session == 0L) || !hasNotificationAccess(this)) return
        // Developer capture is opt-in and independent. Manual tray scans never backfill it.
        if (archive != null && session > 0L) scope.launch {
            try {
                if (hasNotificationAccess(applicationContext))
                    archive.capture(source, sbn.notification, sbn.postTime, sbn.id, session)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                archive.reportFailure()
            }
        }
        if (!normal) return
        if (capture(source, sbn)) checks.remove(source)
    }

    private fun capture(source: PushSource, sbn: StatusBarNotification): Boolean {
        if (source.chat) {
            scope.launch {
                try {
                    chatLock.withLock {
                        val rules = recognitionRules(applicationContext)
                        val chat = messageLines(sbn.notification)
                        val base = deviceNotice(source, sbn.notification, sbn.postTime, chat) ?: return@launch
                        val parts = chatParts(sbn.notification, base, chat).filter { !handled.containsKey(it.remoteId) && rules.allows(it) }
                            .sortedBy { it.postedAtEpochMs }
                        if (parts.isEmpty()) return@launch
                        val courses = rules.names(courses())
                        val database = NoticesDatabase.get(applicationContext)
                        // Rebuild the short window after a listener restart or a rule change.
                        if (filters != rules.entries) {
                            val buffer = ChatSeriesBuffer()
                            for (item in database.noticeDao().recentDevice(DEVICE_SOURCE, DEVICE_ACCOUNT,
                                System.currentTimeMillis() - CHAT_WINDOW).asReversed()) {
                                if (item.isChat && rules.allows(item)) buffer.add(item, courses, rules)
                            }
                            filters = rules.entries
                            fragments = buffer
                        }
                        for (part in parts) {
                            if (!hasNotificationAccess(applicationContext) || !pushSettings(applicationContext)
                                    .getBoolean(source.packageName, false)) break
                            val batch = fragments.add(part, courses, rules)
                            trimFragments()
                            if (batch.hit == null) continue
                            for (row in batch.rows) {
                                if (handled.containsKey(row.remoteId)) continue
                                if (saveDeviceNotice(database, row)) changes.trySend(Unit)
                                handled[row.remoteId] = row.contentHash
                            }
                        }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    kotlinx.coroutines.withContext(Dispatchers.Main) { checks[source] = "保存失败 · 点刷新重试" }
                }
            }
            return true
        }
        val base = runCatching { deviceNotice(source, sbn.notification, sbn.postTime) }.getOrNull() ?: return false
        val id = activeKeys.getOrPut(sbn.key) { CanvasHtml.sha256(sbn.key + ":" + sbn.postTime) }
        val item = base.copy(remoteId = id)
        val action = sbn.notification.contentIntent?.takeIf { it.creatorPackage == source.packageName }
        if (action == null) activeActions.remove(id) else activeActions[id] = action
        scope.launch {
            if (hasNotificationAccess(applicationContext) && pushSettings(applicationContext).getBoolean(source.packageName, false)) {
                try {
                    if (handled[id] == item.contentHash) return@launch
                    if (saveDeviceNotice(NoticesDatabase.get(applicationContext), item)) changes.trySend(Unit)
                    handled[id] = item.contentHash
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    kotlinx.coroutines.withContext(Dispatchers.Main) { checks[source] = "保存失败 · 点刷新重试" }
                }
            }
        }
        return true
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        activeKeys.remove(sbn.key)?.let { activeActions.remove(it) }
        PushSource.entries.firstOrNull { it.packageName == sbn.packageName }?.let { checks.remove(it) }
    }

    override fun onDestroy() {
        disconnected()
        scope.cancel()
        super.onDestroy()
    }
}

@Suppress("DEPRECATION")
internal fun messageLines(notification: Notification): List<ChatLine> = runCatching {
    if (!notification.extras.containsKey(Notification.EXTRA_MESSAGES)) emptyList()
    else if (android.os.Build.VERSION.SDK_INT >= 30) {
        notification.extras.getParcelableArray(Notification.EXTRA_MESSAGES)?.let {
            Notification.MessagingStyle.Message.getMessagesFromBundleArray(it)
        }.orEmpty().map { ChatLine(it.timestamp, it.senderPerson?.name?.toString(), it.text?.toString()) }
    } else compatLines(notification)
}.getOrDefault(emptyList())

internal fun compatLines(notification: Notification): List<ChatLine> =
    androidx.core.app.NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
        ?.messages.orEmpty().map { ChatLine(it.timestamp, it.person?.name?.toString(), it.text?.toString()) }

internal fun deviceNotice(source: PushSource, notification: Notification, time: Long,
                          chat: List<ChatLine> = messageLines(notification)): NoticeEntity? {
    if (notification.flags and (Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_ONGOING_EVENT) != 0) return null
    val extras = notification.extras
    fun field(key: String) = extras.getCharSequence(key)?.toString()?.trim().orEmpty()
    val title = field(Notification.EXTRA_TITLE).ifBlank { field(Notification.EXTRA_TITLE_BIG) }
    val lines = chat.mapNotNull { message ->
        val body = message.text?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        message.sender?.takeIf { it.isNotBlank() }?.let { "$it：$body" } ?: body
    }
    val text = lines.joinToString("\n").ifBlank { field(Notification.EXTRA_BIG_TEXT) }
        .ifBlank { extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString("\n")?.trim().orEmpty() }
        .ifBlank { field(Notification.EXTRA_TEXT) }
        .ifBlank { field(Notification.EXTRA_SUB_TEXT) }
    if (title.isBlank() && text.isBlank()) return null
    val content = text.take(5000)
    val heading = title.ifBlank { source.label }.take(300)
    val hash = CanvasHtml.sha256("${source.packageName}\n$heading\n$content")
    return NoticeEntity(
        sourceId = DEVICE_SOURCE, accountKey = DEVICE_ACCOUNT, remoteId = hash,
        courseId = source.packageName, courseName = source.label, title = heading,
        summary = CanvasHtml.summary(content), body = content, author = chat.lastOrNull()?.sender?.take(120), originalUrl = "",
        postedAtEpochMs = time, createdAtEpochMs = time, fetchedAtEpochMs = time, firstSeenAtEpochMs = time,
        contentHash = hash, isRead = false, readAtEpochMs = null,
    )
}

// Never persist a whole MessagingStyle conversation or give one sender credit for other messages.
@Suppress("DEPRECATION")
internal fun chatParts(notification: Notification, base: NoticeEntity,
                       chat: List<ChatLine> = messageLines(notification)): List<NoticeEntity> {
    val extras = notification.extras
    val group = (extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
        ?.takeIf { it.isNotBlank() } ?: base.title).replace(Regex("""\s*[(（]\d+条.*?[)）]$"""), "").trim().take(160)
    val prefix = Regex("""^(?:\[\d+条]\s*)?([^：:\n]{1,24})[：:]\s*""")
    fun part(line: String, author: String?, timestamp: Long): NoticeEntity? {
        val value = line.trim().take(5000)
        val match = if (author == null) prefix.find(value)?.takeUnless {
            it.groupValues[1].contains(Regex("时间|截止|地点|通知|作业|会议|讲座|安排|附件|要求|格式|补充|提交|教室|地址|\\d$"))
        } else null
        val body = if (match != null) value.drop(match.value.length) else value
        if (body.isBlank() || sensitiveChat(group) || sensitiveChat(value) || sensitiveChat(author.orEmpty())) return null
        val sender = author ?: match?.groupValues?.get(1)
        val time = timestamp.takeIf { it > 0 } ?: base.postedAtEpochMs
        val stamp = if (chat.isEmpty()) java.time.Instant.ofEpochMilli(time)
            .atZone(com.toddvibeslop.tjinformationaggregation.campusZone).toLocalDate().toString() else time.toString()
        val hash = CanvasHtml.sha256("${base.courseId}\n$group\n$sender\n$body\n$stamp")
        return base.copy(remoteId = hash, contentHash = hash, title = group, author = sender?.take(100),
            body = body, summary = CanvasHtml.summary(body), postedAtEpochMs = time, createdAtEpochMs = time)
    }
    // Some senders use the same timestamp for every line. Preserve their original order
    // across Room reloads without modifying the publication time or the content identity.
    if (chat.isNotEmpty()) return chat.mapIndexedNotNull { index, message ->
        part(message.text.orEmpty(), message.sender, message.time)
            ?.let { it.copy(createdAtEpochMs = it.postedAtEpochMs + index) }
    }
    val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
    return if (lines.isNullOrEmpty()) listOfNotNull(part(base.body, null, base.postedAtEpochMs))
        else lines.mapIndexedNotNull { index, line ->
            part(line.toString(), null, base.postedAtEpochMs)?.copy(createdAtEpochMs = base.postedAtEpochMs + index)
        }
}

internal suspend fun saveDeviceNotice(database: NoticesDatabase, item: NoticeEntity): Boolean =
    database.withTransaction {
        val dao = database.noticeDao()
        val legacy = dao.findNotice(DEVICE_SOURCE, DEVICE_ACCOUNT, item.contentHash)
        if (legacy?.postedAtEpochMs == item.postedAtEpochMs) return@withTransaction false
        val prior = dao.findNotice(DEVICE_SOURCE, DEVICE_ACCOUNT, item.remoteId)
        if (prior?.contentHash == item.contentHash) return@withTransaction false
        val updated = if (prior == null) item else item.copy(
            firstSeenAtEpochMs = prior.firstSeenAtEpochMs,
            createdAtEpochMs = prior.createdAtEpochMs,
            isRead = prior.isRead,
            readAtEpochMs = prior.readAtEpochMs,
        )
        dao.upsertNotices(listOf(updated))
        true
    }

internal var connected by mutableStateOf(false)
private val activeActions = java.util.concurrent.ConcurrentHashMap<String, android.app.PendingIntent>()

internal fun openDeviceNotice(context: Context, item: NoticeEntity): Boolean {
    if (PushSource.entries.none { it.packageName == item.courseId }) return false
    val action = activeActions[item.remoteId]?.takeIf { it.creatorPackage == item.courseId && hasNotificationAccess(context) &&
        pushSettings(context).getBoolean(item.courseId, false) }
    if (action != null && runCatching { action.send() }.isSuccess) return true
    return com.toddvibeslop.tjinformationaggregation.openCourseApp(context, item.courseId)
}