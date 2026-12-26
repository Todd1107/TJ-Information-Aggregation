package com.toddvibeslop.tjinformationaggregation.notices

import com.toddvibeslop.tjinformationaggregation.notices.data.NoticeEntity
import com.toddvibeslop.tjinformationaggregation.notices.data.NoticeSyncEntity
import com.toddvibeslop.tjinformationaggregation.notices.data.NoticesRepository
import com.toddvibeslop.tjinformationaggregation.notices.data.AssignmentEntity
import com.toddvibeslop.tjinformationaggregation.school.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NoticesViewModelTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private class FakeRepository : NoticesRepository {
        override val accountKey = MutableStateFlow<String?>(null)
        override val notices = MutableStateFlow<List<NoticeEntity>>(emptyList())
        override val assignments = MutableStateFlow<List<AssignmentEntity>>(emptyList())
        override val syncState = MutableStateFlow<NoticeSyncEntity?>(null)
        override val courseCount = MutableStateFlow(0)
        var initialized = 0
        var connectCalls = 0
        var syncCalls = 0
        var removeCalls = 0
        val readCalls = mutableListOf<Pair<String, Boolean>>()
        var markAllReadCalls = 0
        var connectOutcome = CanvasSyncOutcome(true, "已连接", 2, 2, 0)
        var syncOutcome = CanvasSyncOutcome(true, "同步完成")

        override suspend fun initialize() {
            initialized += 1
        }

        override suspend fun connect(rawToken: String, reuseLegacy: Boolean?): CanvasSyncOutcome {
            connectCalls += 1
            accountKey.value = "account"
            return connectOutcome
        }

        override suspend fun subscribe(feeds: CanvasFeeds) = CanvasSyncOutcome(true, "已订阅")
        override suspend fun syncNow(): CanvasSyncOutcome {
            syncCalls += 1
            return syncOutcome
        }

        override suspend fun removeCredential() {
            removeCalls += 1
            accountKey.value = null
            notices.value = emptyList()
        }

        override suspend fun markRead(remoteId: String, read: Boolean) {
            readCalls += remoteId to read
        }

        override suspend fun setAssignmentCompletion(assignment: AssignmentEntity, completed: Boolean): Boolean {
            assignments.value = assignments.value.map {
                if (it == assignment) it.copy(locallyCompleted = completed) else it
            }
            return true
        }

        override suspend fun markAllRead() {
            markAllReadCalls += 1
        }
    }

    @Test fun initializeAndConnectExposeStateAndMessage() = runTest(mainDispatcher.dispatcher) {
        val repo = FakeRepository()
        val vm = NoticesViewModel(repo)
        vm.ensureInitialized()
        vm.ensureInitialized()
        vm.ensureInitialized()
        advanceUntilIdle()
        assertEquals(1, repo.initialized)
        assertFalse(vm.state.value.loading)
        assertFalse(vm.state.value.connected)

        vm.connect("token")
        vm.connect("another-token")
        advanceUntilIdle()
        assertEquals(1, repo.connectCalls)
        assertTrue(vm.state.value.connected)
        assertEquals("已连接", vm.state.value.message)
        assertFalse(vm.state.value.syncing)
        vm.dismissMessage()
        advanceUntilIdle()
        assertNull(vm.state.value.message)
    }

    @Test fun duplicateSyncIsGuardedAndReadActionsReachRepository() = runTest(mainDispatcher.dispatcher) {
        val repo = FakeRepository()
        val vm = NoticesViewModel(repo)
        advanceUntilIdle()
        vm.syncNow()
        vm.syncNow()
        advanceUntilIdle()
        assertEquals(1, repo.syncCalls)
        assertEquals("同步完成", vm.state.value.message)

        vm.markRead("course_1:2", true)
        vm.markAllRead()
        advanceUntilIdle()
        assertEquals(listOf("course_1:2" to true), repo.readCalls)
        assertEquals(1, repo.markAllReadCalls)
    }

    @Test fun removeCredentialReturnsToSetupState() = runTest(mainDispatcher.dispatcher) {
        val repo = FakeRepository()
        val vm = NoticesViewModel(repo)
        advanceUntilIdle()
        vm.connect("token")
        advanceUntilIdle()
        assertTrue(vm.state.value.connected)
        vm.removeCredential()
        advanceUntilIdle()
        assertEquals(1, repo.removeCalls)
        assertFalse(vm.state.value.connected)
        assertTrue(vm.state.value.message?.contains("已移除") == true)
    }

    @Test fun initializeRunsOnceEvenWhenItFails() = runTest(mainDispatcher.dispatcher) {
        var initializeCalls = 0
        val repo = object : NoticesRepository {
            override val accountKey = MutableStateFlow<String?>(null)
            override val notices = MutableStateFlow<List<NoticeEntity>>(emptyList())
            override val assignments = MutableStateFlow<List<AssignmentEntity>>(emptyList())
            override val syncState = MutableStateFlow<NoticeSyncEntity?>(null)
            override val courseCount = MutableStateFlow(0)

            override suspend fun initialize() {
                initializeCalls += 1
                throw IllegalStateException("initialize failed")
            }

            override suspend fun connect(rawToken: String, reuseLegacy: Boolean?): CanvasSyncOutcome =
                CanvasSyncOutcome(true, "已连接")

            override suspend fun subscribe(feeds: CanvasFeeds) = CanvasSyncOutcome(true, "已订阅")
            override suspend fun syncNow(): CanvasSyncOutcome =
                CanvasSyncOutcome(true, "同步完成")

            override suspend fun removeCredential() {}

            override suspend fun markRead(remoteId: String, read: Boolean) {}

            override suspend fun markAllRead() {}

            override suspend fun setAssignmentCompletion(assignment: AssignmentEntity, completed: Boolean) = false
        }
        val vm = NoticesViewModel(repo)
        vm.ensureInitialized()
        vm.ensureInitialized()
        advanceUntilIdle()
        assertEquals(1, initializeCalls)
        assertFalse(vm.state.value.loading)
    }

    @Test fun repositoryFailuresSurfaceFallbackMessages() = runTest(mainDispatcher.dispatcher) {
        val repo = object : NoticesRepository {
            override val accountKey = MutableStateFlow<String?>(null)
            override val notices = MutableStateFlow<List<NoticeEntity>>(emptyList())
            override val assignments = MutableStateFlow<List<AssignmentEntity>>(emptyList())
            override val syncState = MutableStateFlow<NoticeSyncEntity?>(null)
            override val courseCount = MutableStateFlow(0)

            override suspend fun initialize() {}

            override suspend fun connect(rawToken: String, reuseLegacy: Boolean?): CanvasSyncOutcome {
                throw IllegalStateException("connect failed")
            }

            override suspend fun subscribe(feeds: CanvasFeeds) = CanvasSyncOutcome(true, "已订阅")
            override suspend fun syncNow(): CanvasSyncOutcome {
                throw IllegalStateException("sync failed")
            }

            override suspend fun removeCredential() {
                throw IllegalStateException("remove failed")
            }

            override suspend fun markRead(remoteId: String, read: Boolean) {}

            override suspend fun markAllRead() {}

            override suspend fun setAssignmentCompletion(assignment: AssignmentEntity, completed: Boolean) = false
        }
        val vm = NoticesViewModel(repo)
        vm.connect("token")
        advanceUntilIdle()
        assertEquals("无法保存或验证访问令牌，请重试", vm.state.value.message)
        assertFalse(vm.state.value.syncing)
        vm.syncNow()
        advanceUntilIdle()
        assertEquals("同步失败，请稍后重试", vm.state.value.message)
        vm.removeCredential()
        advanceUntilIdle()
        assertEquals("移除访问令牌失败，请重试", vm.state.value.message)
    }
}
