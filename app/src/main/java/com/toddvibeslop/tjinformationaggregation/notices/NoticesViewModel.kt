package com.toddvibeslop.tjinformationaggregation.notices

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.toddvibeslop.tjinformationaggregation.notices.data.CanvasNoticesRepository
import com.toddvibeslop.tjinformationaggregation.notices.data.AssignmentEntity
import com.toddvibeslop.tjinformationaggregation.notices.data.NoticeEntity
import com.toddvibeslop.tjinformationaggregation.notices.data.NoticeSyncEntity
import com.toddvibeslop.tjinformationaggregation.notices.data.NoticesRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class NoticesUiState(
    val loading: Boolean = true,
    val connected: Boolean = false,
    val notices: List<NoticeEntity> = emptyList(),
    val assignments: List<AssignmentEntity> = emptyList(),
    val syncState: NoticeSyncEntity? = null,
    val courseCount: Int = 0,
    val syncing: Boolean = false,
    val message: String? = null,
    val needsLegacyChoice: Boolean = false,
)

class NoticesViewModel(
    private val repository: NoticesRepository,
) : ViewModel() {
    private val loading = MutableStateFlow(true)
    private val syncing = MutableStateFlow(false)
    private val message = MutableStateFlow<String?>(null)
    private val legacyChoice = MutableStateFlow(false)

    private data class CoreState(
        val connected: Boolean,
        val notices: List<NoticeEntity>,
        val assignments: List<AssignmentEntity>,
        val syncState: NoticeSyncEntity?,
        val courseCount: Int,
    )

    private val core = combine(
        repository.accountKey,
        repository.notices,
        repository.assignments,
        repository.syncState,
        repository.courseCount,
    ) { accountKey, notices, assignments, syncState, courseCount ->
        CoreState(accountKey != null, notices, assignments, syncState, courseCount)
    }

    val state: StateFlow<NoticesUiState> = combine(core, loading, syncing, message, legacyChoice) {
            coreState, isLoading, isSyncing, currentMessage, needsChoice ->
        NoticesUiState(
            loading = isLoading,
            connected = coreState.connected,
            notices = coreState.notices,
            assignments = coreState.assignments,
            syncState = coreState.syncState,
            courseCount = coreState.courseCount,
            syncing = isSyncing,
            message = currentMessage,
            needsLegacyChoice = needsChoice,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, NoticesUiState())

    private var initialized = false

    /** Deferred until the notification page or Canvas settings is actually opened. */
    fun ensureInitialized() {
        if (initialized) return
        initialized = true
        viewModelScope.launch {
            runCatching { repository.initialize() }
            loading.value = false
        }
    }

    fun connect(rawToken: String, reuseLegacy: Boolean? = null) {
        if (syncing.value) return
        message.value = null
        syncing.value = true
        viewModelScope.launch {
            val outcome = runCatching { repository.connect(rawToken, reuseLegacy) }
                .getOrElse { CanvasSyncOutcome(false, "无法保存或验证访问令牌，请重试") }
            legacyChoice.value = outcome.needsLegacyChoice
            message.value = outcome.message
            syncing.value = false
        }
    }

    fun subscribe(feeds: CanvasFeeds) {
        if (syncing.value) return
        message.value = null
        syncing.value = true
        viewModelScope.launch {
            val result = runCatching { repository.subscribe(feeds) }
                .getOrElse { CanvasSyncOutcome(false, "订阅保存或同步失败，请重试") }
            message.value = result.message
            syncing.value = false
        }
    }

    fun syncNow() {
        if (syncing.value) return
        message.value = null
        syncing.value = true
        viewModelScope.launch {
            val outcome = runCatching { repository.syncNow() }
                .getOrElse { CanvasSyncOutcome(false, "同步失败，请稍后重试") }
            message.value = outcome.message
            syncing.value = false
        }
    }

    fun removeCredential() {
        if (syncing.value) return
        message.value = null
        syncing.value = true
        viewModelScope.launch {
            val ok = runCatching { repository.removeCredential() }.isSuccess
            message.value = if (ok) "已移除访问令牌并清除 Canvas 本地数据" else "移除访问令牌失败，请重试"
            syncing.value = false
        }
    }

    fun markRead(remoteId: String, read: Boolean) {
        viewModelScope.launch {
            runCatching { repository.markRead(remoteId, read) }
        }
    }

    fun setAssignmentCompletion(assignment: AssignmentEntity, completed: Boolean) {
        viewModelScope.launch {
            val saved = runCatching { repository.setAssignmentCompletion(assignment, completed) }.getOrDefault(false)
            if (!saved) message.value = "作业状态已变化或保存失败，请重新打开作业"
        }
    }

    fun markAllRead() {
        viewModelScope.launch {
            runCatching { repository.markAllRead() }
        }
    }

    fun dismissMessage() {
        legacyChoice.value = false
        message.value = null
    }

    class Factory(private val repository: NoticesRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(NoticesViewModel::class.java)) {
                "Unknown ViewModel: ${modelClass.name}"
            }
            return NoticesViewModel(repository) as T
        }
    }

    companion object {
        fun factory(context: Context): ViewModelProvider.Factory =
            Factory(CanvasNoticesRepository(context.applicationContext))
    }
}
