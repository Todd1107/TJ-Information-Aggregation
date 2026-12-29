package com.toddvibeslop.tjinformationaggregation.notices.data

import android.content.Context
import com.toddvibeslop.tjinformationaggregation.notices.CanvasHtml
import com.toddvibeslop.tjinformationaggregation.notices.assignmentDetails
import com.toddvibeslop.tjinformationaggregation.notices.Reminders
import com.toddvibeslop.tjinformationaggregation.notices.CanvasFeeds
import com.toddvibeslop.tjinformationaggregation.notices.CanvasFeedJob
import com.toddvibeslop.tjinformationaggregation.notices.CanvasFeedParser
import com.toddvibeslop.tjinformationaggregation.notices.CanvasIncomingNotice
import com.toddvibeslop.tjinformationaggregation.notices.UrlConnectionCanvasHttpTransport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import androidx.room.withTransaction
import com.toddvibeslop.tjinformationaggregation.notices.CanvasSyncOutcome
import com.toddvibeslop.tjinformationaggregation.notices.AssignmentMerge
import com.toddvibeslop.tjinformationaggregation.notices.NoticeMerge
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface NoticesRepository {
    val accountKey: StateFlow<String?>
    val notices: Flow<List<NoticeEntity>>
    val assignments: Flow<List<AssignmentEntity>>
    val syncState: Flow<NoticeSyncEntity?>
    val courseCount: Flow<Int>

    suspend fun initialize()
    suspend fun subscribe(feeds: CanvasFeeds): CanvasSyncOutcome
    suspend fun syncNow(): CanvasSyncOutcome
    suspend fun removeCredential()
    suspend fun markRead(remoteId: String, read: Boolean)
    suspend fun markAllRead()
    suspend fun setAssignmentCompletion(assignment: AssignmentEntity, completed: Boolean): Boolean
}

@OptIn(ExperimentalCoroutinesApi::class)
class CanvasNoticesRepository(
    private val context: Context,
    private val now: () -> Long = System::currentTimeMillis,
) : NoticesRepository {
    private val credentialStore by lazy { CanvasCredentialStore(context) }
    private val database by lazy { NoticesDatabase.get(context) }
    private val dao by lazy { database.noticeDao() }
    private companion object { val mutex = Mutex() }
    private val _accountKey = MutableStateFlow<String?>(null)
    private var initialized = false

    override val accountKey: StateFlow<String?> = _accountKey
    override val notices: Flow<List<NoticeEntity>> = _accountKey.flatMapLatest { key ->
        if (key == null) flowOf(emptyList()) else dao.observeNotices(CANVAS_SOURCE_ID, key)
    }
    override val assignments: Flow<List<AssignmentEntity>> = _accountKey.flatMapLatest { key ->
        if (key == null) flowOf(emptyList()) else dao.observeAssignments(CANVAS_SOURCE_ID, key)
    }
    override val syncState: Flow<NoticeSyncEntity?> = _accountKey.flatMapLatest { key ->
        if (key == null) flowOf(null) else dao.observeSyncState(CANVAS_SOURCE_ID, key)
    }
    override val courseCount: Flow<Int> = _accountKey.flatMapLatest { key ->
        if (key == null) flowOf(0) else dao.observeCourseCount(CANVAS_SOURCE_ID, key)
    }

    override suspend fun initialize() {
        if (initialized) return
        mutex.withLock {
            if (initialized) return@withLock
            val credential = credentialStore.load()
            _accountKey.value = credential?.accountKey
            if (credential?.feeds != null) CanvasFeedJob.schedule(context)
            initialized = true
        }
    }

    override suspend fun subscribe(feeds: CanvasFeeds): CanvasSyncOutcome = mutex.withLock {
        feeds.validate()
        if (feeds.userId == null) return@withLock CanvasSyncOutcome(false, "请在 Canvas 日历登录后重新检查课程")
        val existing = credentialStore.load()
        if (existing?.userId != null && feeds.userId != existing.userId) {
            return@withLock CanvasSyncOutcome(false, "网页账号和本机 Canvas 账号不一致，请核对登录账号")
        }
        val mergedFeeds = if (existing?.feeds != null && feeds.courses.size < feeds.total) {
            val courses = (feeds.courses + existing.feeds.courses).distinctBy { it.courseId }
            feeds.copy(courses = courses, total = maxOf(courses.size, feeds.total))
        } else feeds
        val credential = (existing ?: CanvasCredential(UUID.randomUUID().toString()))
            .copy(feeds = mergedFeeds, userId = existing?.userId ?: feeds.userId)
        credentialStore.save(credential)
        _accountKey.value = credential.accountKey
        CanvasFeedJob.schedule(context)
        syncFeeds(credential, mergedFeeds)
    }

    suspend fun refreshSubscriptions() = mutex.withLock {
        val credential = credentialStore.load() ?: return@withLock
        val feeds = credential.feeds ?: return@withLock
        val last = dao.syncState(CANVAS_SOURCE_ID, credential.accountKey)?.lastSuccessAtEpochMs
        if (last != null && now() - last in 0L until 30 * 60_000L) return@withLock
        syncFeeds(credential, feeds, scheduled = true)
    }

    private val feedVersions by lazy { context.getSharedPreferences("rss_versions", Context.MODE_PRIVATE) }

    private suspend fun syncFeeds(credential: CanvasCredential, feeds: CanvasFeeds, scheduled: Boolean = false): CanvasSyncOutcome {
        val key = credential.accountKey
        val previous = dao.syncState(CANVAS_SOURCE_ID, key) ?: NoticeSyncEntity(CANVAS_SOURCE_ID, key)
        val nowMs = now()
        val transport = UrlConnectionCanvasHttpTransport()
        val announcements = mutableListOf<CanvasIncomingNotice>()
        // Validators are committed only after the corresponding Room transaction succeeds.
        val versions = mutableMapOf<String, Long>()
        var successful = 0
        val calendar = withContext(Dispatchers.IO) {
            feeds.validate()
            for (course in feeds.courses) {
                ensureActive()
                try {
                    val id = CanvasHtml.sha256("$key|${course.url}")
                    val since = if (scheduled && nowMs - feedVersions.getLong("checked$id", 0) in 0L until 86400000L)
                        feedVersions.getLong(id, 0L) else 0L
                    val response = transport.readFeed(course.url, since)
                    response.text?.let {
                        announcements += CanvasFeedParser.announcements(it, course)
                        versions[id] = response.modified.coerceIn(0L, nowMs)
                    }
                    successful++
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                }
            }
            ensureActive()
            try {
                CanvasFeedParser.calendar(requireNotNull(transport.readFeed(feeds.calendar).text), feeds.courses)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                null
            }
        }
        val details = assignmentDetails(credential.userId)
        val anySuccess = calendar != null || successful > 0 || details.items.isNotEmpty()
        val complete = details.warning == null && calendar != null && successful == feeds.total
        val report = listOfNotNull(
            details.warning ?: if (!complete) "上次验证已登录" else null,
            if (calendar == null) "日历暂未更新" else null,
            if (successful < feeds.total) "公告更新 $successful/${feeds.total} 门，未覆盖的课程保留原缓存" else null,
            if (!anySuccess) "同步失败，请检查网络或重新连接订阅" else null,
        ).joinToString(" · ")
        database.withTransaction {
            val oldNotices = dao.listNotices(CANVAS_SOURCE_ID, key)
            val merge = NoticeMerge.merge(key, announcements.distinctBy { it.remoteId }, oldNotices, nowMs)
            if (merge.notices.isNotEmpty()) dao.upsertNotices(merge.notices)
            if (calendar != null || details.items.isNotEmpty()) {
                val old = dao.listAssignments(CANVAS_SOURCE_ID, key)
                val updated = AssignmentMerge.mergeFeeds(key, calendar.orEmpty(), details.items, old, nowMs)
                val retained = updated.mapTo(hashSetOf()) { it.remoteId }
                old.filterNot { it.remoteId in retained }.forEach {
                    dao.deleteAssignment(CANVAS_SOURCE_ID, key, it.remoteId)
                }
                if (updated.isNotEmpty()) dao.upsertAssignments(updated)
            }
            dao.upsertSyncState(previous.copy(
                lastAttemptAtEpochMs = nowMs,
                lastSuccessAtEpochMs = if (anySuccess) nowMs else previous.lastSuccessAtEpochMs,
                requiresReauth = details.warning?.let { "登录" in it || "账号不一致" in it } == true,
                lastErrorCategory = when {
                    complete -> "FEEDS"
                    anySuccess -> "FEEDS_PARTIAL"
                    else -> "FEEDS_FAILED"
                },
                consecutiveFailures = if (anySuccess) 0 else previous.consecutiveFailures + 1,
                lastErrorMessage = report,
                cooldownUntilEpochMs = null,
            ))
        }
        if (versions.isNotEmpty()) feedVersions.edit().apply {
            versions.forEach { (id, modified) ->
                putLong(id, modified)
                putLong("checked$id", nowMs)
            }
        }.apply()
        if (anySuccess) com.toddvibeslop.tjinformationaggregation.AgendaReceiver.enqueue(context)
        if (anySuccess) Reminders.refresh(context, key, previous.lastSuccessAtEpochMs == null)
        return CanvasSyncOutcome(anySuccess, report)
    }

    override suspend fun syncNow(): CanvasSyncOutcome = mutex.withLock {
        val credential = credentialStore.load()
            ?: return@withLock CanvasSyncOutcome(false, "请连接 Canvas 订阅")
        val feeds = credential.feeds ?: return@withLock CanvasSyncOutcome(false, "请检查课程与日历订阅以继续同步")
        _accountKey.value = credential.accountKey
        syncFeeds(credential, feeds)
    }

    override suspend fun removeCredential() = mutex.withLock {
        val key = _accountKey.value ?: credentialStore.load()?.accountKey
        if (key != null) deleteAccountData(key)
        CanvasFeedJob.cancel(context)
        credentialStore.clear()
        feedVersions.edit().clear().apply()
        _accountKey.value = null
        Reminders.refresh(context)
        com.toddvibeslop.tjinformationaggregation.AgendaReceiver.enqueue(context)
    }

    override suspend fun markRead(remoteId: String, read: Boolean) {
        val key = _accountKey.value ?: return
        dao.setRead(
            sourceId = CANVAS_SOURCE_ID,
            accountKey = key,
            remoteId = remoteId,
            read = read,
            readAt = if (read) now() else null,
        )
    }

    override suspend fun markAllRead() {
        val key = _accountKey.value ?: return
        dao.markAllRead(CANVAS_SOURCE_ID, key, now())
    }

    override suspend fun setAssignmentCompletion(assignment: AssignmentEntity, completed: Boolean): Boolean =
        mutex.withLock {
            if (assignment.accountKey != _accountKey.value || assignment.sourceId != CANVAS_SOURCE_ID) {
                return@withLock false
            }
            val saved = dao.setAssignmentCompletion(CANVAS_SOURCE_ID, assignment.accountKey, assignment.remoteId, completed) == 1
            if (saved) {
                com.toddvibeslop.tjinformationaggregation.AgendaReceiver.enqueue(context)
                Reminders.refresh(context)
            }
            saved
        }

    private suspend fun deleteAccountData(accountKey: String) {
        database.withTransaction {
            dao.deleteFlags(CANVAS_SOURCE_ID, accountKey)
            dao.deleteNotices(CANVAS_SOURCE_ID, accountKey)
            dao.deleteAssignments(CANVAS_SOURCE_ID, accountKey)
            dao.deleteCourses(CANVAS_SOURCE_ID, accountKey)
            dao.deleteSyncState(CANVAS_SOURCE_ID, accountKey)
        }
        Reminders.clear(context, accountKey)
    }
}
