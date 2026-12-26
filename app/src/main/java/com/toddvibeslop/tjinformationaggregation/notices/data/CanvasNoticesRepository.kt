package com.toddvibeslop.tjinformationaggregation.notices.data

import android.content.Context
import androidx.room.withTransaction
import com.toddvibeslop.tjinformationaggregation.notices.CanvasApiClient
import com.toddvibeslop.tjinformationaggregation.notices.CanvasApiResult
import com.toddvibeslop.tjinformationaggregation.notices.CanvasCourse
import com.toddvibeslop.tjinformationaggregation.notices.CanvasErrorCategory
import com.toddvibeslop.tjinformationaggregation.notices.CanvasRetryPolicy
import com.toddvibeslop.tjinformationaggregation.notices.CanvasSyncOutcome
import com.toddvibeslop.tjinformationaggregation.notices.CanvasSyncPolicy
import com.toddvibeslop.tjinformationaggregation.notices.AssignmentMerge
import com.toddvibeslop.tjinformationaggregation.notices.NoticeMerge
import java.util.UUID
import kotlin.random.Random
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
    suspend fun connect(rawToken: String, reuseLegacy: Boolean? = null): CanvasSyncOutcome
    suspend fun syncNow(): CanvasSyncOutcome
    suspend fun removeCredential()
    suspend fun markRead(remoteId: String, read: Boolean)
    suspend fun markAllRead()
    suspend fun setAssignmentCompletion(assignment: AssignmentEntity, completed: Boolean): Boolean
}

@OptIn(ExperimentalCoroutinesApi::class)
class CanvasNoticesRepository(
    private val context: Context,
    private val client: CanvasApiClient = CanvasApiClient(),
    private val now: () -> Long = System::currentTimeMillis,
    private val jitterMs: () -> Long = { Random.nextLong(0L, 5_000L) },
) : NoticesRepository {
    private val credentialStore by lazy { CanvasCredentialStore(context) }
    private val database by lazy { NoticesDatabase.get(context) }
    private val dao by lazy { database.noticeDao() }
    private val mutex = Mutex()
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
            _accountKey.value = credentialStore.load()?.accountKey
            initialized = true
        }
    }

    override suspend fun connect(rawToken: String, reuseLegacy: Boolean?): CanvasSyncOutcome = mutex.withLock {
        val token = rawToken.trim()
        if (token.isEmpty() || token.length > 4_096) {
            return@withLock CanvasSyncOutcome(false, "请输入有效的 Canvas 访问令牌")
        }
        val nowMs = now()
        val existing = credentialStore.load()
        val userId = when (val identity = client.fetchIdentity(token)) {
            is CanvasApiResult.Success -> identity.value
            is CanvasApiResult.Failure -> return@withLock failureOutcome(identity.category)
        }
        val sameAccount = if (existing == null) false else {
            existing.matchesAccount(userId, token, reuseLegacy) ?: return@withLock CanvasSyncOutcome(
                false, "旧版记录未绑定账号。请确认新令牌是否属于原账号。", needsLegacyChoice = true,
            )
        }
        val coursesResult = client.fetchCourses(token)
        val courses = when (coursesResult) {
            is CanvasApiResult.Failure -> return@withLock failureOutcome(coursesResult.category)
            is CanvasApiResult.Success -> coursesResult.value
        }
        val accountKey = if (sameAccount) requireNotNull(existing).accountKey else UUID.randomUUID().toString()
        try {
            credentialStore.save(CanvasCredential(token = token, accountKey = accountKey, userId = userId))
        } catch (_: Exception) {
            return@withLock CanvasSyncOutcome(false, "无法安全保存访问令牌，请重试")
        }
        _accountKey.value = accountKey
        if (existing != null && existing.accountKey != accountKey) deleteAccountData(existing.accountKey)
        dao.syncState(CANVAS_SOURCE_ID, accountKey)?.let {
            dao.upsertSyncState(it.copy(requiresReauth = false, cooldownUntilEpochMs = null))
        }
        performSync(
            accountKey = accountKey,
            token = token,
            nowMs = nowMs,
            prefetchedCourses = courses,
            prefetchedAtMs = nowMs,
        )
    }

    override suspend fun syncNow(): CanvasSyncOutcome = mutex.withLock {
        val credential = credentialStore.load()
            ?: return@withLock CanvasSyncOutcome(false, "尚未设置 Canvas 访问令牌")
        if (_accountKey.value != credential.accountKey) _accountKey.value = credential.accountKey
        val nowMs = now()
        val state = dao.syncState(CANVAS_SOURCE_ID, credential.accountKey)
        val cooldown = state?.cooldownUntilEpochMs
        if (cooldown != null && nowMs < cooldown) {
            val seconds = ((cooldown - nowMs + 999L) / 1000L).coerceAtLeast(1L)
            return@withLock CanvasSyncOutcome(false, "请稍后再试（约 $seconds 秒）")
        }
        if (state?.requiresReauth == true || credential.userId == null) {
            when (val identity = client.fetchIdentity(credential.token)) {
                is CanvasApiResult.Failure -> {
                    val previous = state ?: NoticeSyncEntity(CANVAS_SOURCE_ID, credential.accountKey)
                    val message = recordFailure(credential.accountKey, previous, nowMs, identity.category, identity.retryAfterSeconds)
                    return@withLock CanvasSyncOutcome(false, message)
                }
                is CanvasApiResult.Success -> {
                    if (credential.userId != null && credential.userId != identity.value) {
                        return@withLock CanvasSyncOutcome(false, "Canvas 账号与本机记录不一致，请重新验证")
                    }
                    if (credential.userId == null) credentialStore.save(credential.copy(userId = identity.value))
                    if (state?.requiresReauth == true) dao.upsertSyncState(state.copy(requiresReauth = false))
                }
            }
        }
        performSync(
            accountKey = credential.accountKey,
            token = credential.token,
            nowMs = nowMs,
            prefetchedCourses = null,
            prefetchedAtMs = null,
        )
    }

    override suspend fun removeCredential() = mutex.withLock {
        val key = _accountKey.value ?: credentialStore.load()?.accountKey
        if (key != null) deleteAccountData(key)
        credentialStore.clear()
        _accountKey.value = null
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
            dao.setAssignmentCompletion(CANVAS_SOURCE_ID, assignment.accountKey, assignment.remoteId, completed) == 1
        }

    private suspend fun performSync(
        accountKey: String,
        token: String,
        nowMs: Long,
        prefetchedCourses: List<CanvasCourse>?,
        prefetchedAtMs: Long?,
    ): CanvasSyncOutcome {
        val previousState = dao.syncState(CANVAS_SOURCE_ID, accountKey)
            ?: NoticeSyncEntity(sourceId = CANVAS_SOURCE_ID, accountKey = accountKey)
        var courses: List<CanvasCourse>
        var coursesCachedAt: Long
        var courseEntities: List<CanvasCourseEntity>? = null

        if (prefetchedCourses != null) {
            courses = prefetchedCourses
            coursesCachedAt = prefetchedAtMs ?: nowMs
            courseEntities = courses.map { it.toEntity(accountKey, coursesCachedAt) }
        } else if (!CanvasSyncPolicy.shouldRefreshCourses(previousState.coursesCachedAtEpochMs, nowMs)) {
            val cached = dao.courses(CANVAS_SOURCE_ID, accountKey)
            if (cached.isNotEmpty()) {
                courses = cached.map { it.toCourse() }
                coursesCachedAt = previousState.coursesCachedAtEpochMs ?: nowMs
            } else {
                return fetchAndPerformCourses(accountKey, token, nowMs, previousState)
            }
        } else {
            return fetchAndPerformCourses(accountKey, token, nowMs, previousState)
        }

        val usableCourses = courses.filter { it.workflowState == "available" && !it.accessRestrictedByDate }
        if (usableCourses.isEmpty()) {
            val message = recordFailure(accountKey, previousState, nowMs, CanvasErrorCategory.NO_COURSES)
            return CanvasSyncOutcome(false, message)
        }
        val startAt = if (previousState.lastSuccessAtEpochMs != null) {
            CanvasSyncPolicy.incrementalStartEpochMs(previousState.lastSuccessAtEpochMs)
        } else {
            CanvasSyncPolicy.initialStartEpochMs(nowMs)
        }.coerceAtMost(nowMs - 3_600_000L)

        val fetched = client.fetchAnnouncements(token, usableCourses, startAt, nowMs)
        val incoming = when (fetched) {
            is CanvasApiResult.Failure -> {
                val message = recordFailure(accountKey, previousState, nowMs, fetched.category, fetched.retryAfterSeconds)
                return CanvasSyncOutcome(false, message)
            }
            is CanvasApiResult.Success -> fetched.value
        }
        val fetchedAssignments = client.fetchAssignments(token, usableCourses)
        val incomingAssignments = when (fetchedAssignments) {
            is CanvasApiResult.Failure -> {
                val message = recordFailure(
                    accountKey,
                    previousState,
                    nowMs,
                    fetchedAssignments.category,
                    fetchedAssignments.retryAfterSeconds,
                )
                return CanvasSyncOutcome(false, message)
            }
            is CanvasApiResult.Success -> fetchedAssignments.value
        }
        val merge = NoticeMerge.merge(
            accountKey = accountKey,
            incoming = incoming,
            existing = dao.listNotices(CANVAS_SOURCE_ID, accountKey),
            nowEpochMs = nowMs,
        )
        val merged = merge.notices
        val newCount = merge.newCount
        val updatedCount = merge.updatedCount
        val assignmentMerge = AssignmentMerge.merge(
            accountKey = accountKey,
            incoming = incomingAssignments,
            existing = dao.listAssignments(CANVAS_SOURCE_ID, accountKey),
            nowEpochMs = nowMs,
        )
        val mergedAssignments = assignmentMerge.assignments
        val newAssignmentCount = assignmentMerge.newCount
        val updatedAssignmentCount = assignmentMerge.updatedCount
        val successState = NoticeSyncEntity(
            sourceId = CANVAS_SOURCE_ID,
            accountKey = accountKey,
            lastAttemptAtEpochMs = nowMs,
            lastSuccessAtEpochMs = nowMs,
            lastErrorCategory = null,
            lastErrorMessage = null,
            consecutiveFailures = 0,
            cooldownUntilEpochMs = null,
            requiresReauth = false,
            coursesCachedAtEpochMs = coursesCachedAt,
        )
        database.withTransaction {
            if (courseEntities != null) {
                dao.deleteCourses(CANVAS_SOURCE_ID, accountKey)
                dao.upsertCourses(courseEntities)
            }
            if (merged.isNotEmpty()) dao.upsertNotices(merged)
            // Assignments are fetched as a complete published list for all active courses;
            // replacing the partition removes assignments that were unpublished or deleted.
            dao.deleteAssignments(CANVAS_SOURCE_ID, accountKey)
            if (mergedAssignments.isNotEmpty()) dao.upsertAssignments(mergedAssignments)
            dao.upsertSyncState(successState)
        }
        val noticeDetail = if (updatedCount > 0) "，更新 $updatedCount 条" else ""
        val assignmentDetail = if (updatedAssignmentCount > 0) "，更新 $updatedAssignmentCount 项" else ""
        return CanvasSyncOutcome(
            success = true,
            message = "同步完成：公告 ${incoming.size} 条（新增 $newCount 条$noticeDetail），" +
                "作业 ${incomingAssignments.size} 项（新增 $newAssignmentCount 项$assignmentDetail）",
            fetchedCount = incoming.size,
            newCount = newCount,
            updatedCount = updatedCount,
            assignmentCount = incomingAssignments.size,
            newAssignmentCount = newAssignmentCount,
            updatedAssignmentCount = updatedAssignmentCount,
        )
    }

    private suspend fun fetchAndPerformCourses(
        accountKey: String,
        token: String,
        nowMs: Long,
        state: NoticeSyncEntity,
    ): CanvasSyncOutcome {
        return when (val fetched = client.fetchCourses(token)) {
            is CanvasApiResult.Failure -> {
                val message = recordFailure(accountKey, state, nowMs, fetched.category, fetched.retryAfterSeconds)
                CanvasSyncOutcome(false, message)
            }
            is CanvasApiResult.Success -> performSync(
                accountKey = accountKey,
                token = token,
                nowMs = nowMs,
                prefetchedCourses = fetched.value,
                prefetchedAtMs = nowMs,
            )
        }
    }

    private suspend fun recordFailure(
        accountKey: String,
        previous: NoticeSyncEntity,
        nowMs: Long,
        category: CanvasErrorCategory,
        retryAfterSeconds: Long? = null,
    ): String {
        val failures = previous.consecutiveFailures + 1
        val cooldown = when (category) {
            CanvasErrorCategory.AUTH -> null
            CanvasErrorCategory.RATE_LIMIT -> nowMs + (retryAfterSeconds ?: 60L).coerceAtLeast(1L) * 1000L
            CanvasErrorCategory.NETWORK, CanvasErrorCategory.SERVER ->
                nowMs + CanvasRetryPolicy.backoffMillis(failures, jitterMs())
            CanvasErrorCategory.FORBIDDEN, CanvasErrorCategory.FORMAT,
            CanvasErrorCategory.NO_COURSES, CanvasErrorCategory.UNKNOWN -> nowMs + 5L * 60L * 1000L
        }
        val message = failureMessage(category)
        dao.upsertSyncState(
            previous.copy(
                lastAttemptAtEpochMs = nowMs,
                lastErrorCategory = category.name,
                lastErrorMessage = message,
                consecutiveFailures = failures,
                cooldownUntilEpochMs = cooldown,
                requiresReauth = category == CanvasErrorCategory.AUTH,
            ),
        )
        return message
    }

    private fun failureOutcome(category: CanvasErrorCategory): CanvasSyncOutcome =
        CanvasSyncOutcome(false, failureMessage(category))

    private fun failureMessage(category: CanvasErrorCategory): String = when (category) {
        CanvasErrorCategory.AUTH -> "访问令牌无效或已过期，请重新输入"
        CanvasErrorCategory.FORBIDDEN -> "Canvas 拒绝访问此资源，请检查课程权限"
        CanvasErrorCategory.RATE_LIMIT -> "Canvas 请求过于频繁，请稍后再试"
        CanvasErrorCategory.NETWORK -> "无法连接 Canvas，请检查网络后重试"
        CanvasErrorCategory.SERVER -> "Canvas 服务暂时不可用，请稍后重试"
        CanvasErrorCategory.FORMAT -> "Canvas 返回的数据格式不符合预期，已保留本地缓存"
        CanvasErrorCategory.NO_COURSES -> "Canvas 未返回在修课程"
        CanvasErrorCategory.UNKNOWN -> "同步失败，请稍后重试"
    }

    private suspend fun deleteAccountData(accountKey: String) {
        database.withTransaction {
            dao.deleteNotices(CANVAS_SOURCE_ID, accountKey)
            dao.deleteAssignments(CANVAS_SOURCE_ID, accountKey)
            dao.deleteCourses(CANVAS_SOURCE_ID, accountKey)
            dao.deleteSyncState(CANVAS_SOURCE_ID, accountKey)
        }
    }

    private fun CanvasCourse.toEntity(accountKey: String, cachedAt: Long) = CanvasCourseEntity(
        sourceId = CANVAS_SOURCE_ID,
        accountKey = accountKey,
        courseId = id,
        name = name,
        courseCode = courseCode,
        workflowState = workflowState,
        accessRestrictedByDate = accessRestrictedByDate,
        cachedAtEpochMs = cachedAt,
    )

    private fun CanvasCourseEntity.toCourse() = CanvasCourse(
        id = courseId,
        name = name,
        courseCode = courseCode,
        workflowState = workflowState,
        accessRestrictedByDate = accessRestrictedByDate,
    )
}
