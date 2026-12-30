package com.toddvibeslop.tjinformationaggregation.notices

import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.room.withTransaction
import com.toddvibeslop.tjinformationaggregation.*
import com.toddvibeslop.tjinformationaggregation.notices.data.*

internal val NoticeEntity.identity get() = Triple(sourceId, accountKey, remoteId)
internal val NoticeFlags.identity get() = Triple(sourceId, accountKey, remoteId)

internal class NoticeActions(
    val school: List<NoticeEntity>,
    val flags: List<NoticeFlags>,
    val channel: String?,
    val keywords: List<String>,
    val visible: Boolean,
    val oneStatus: OneStatus,
    val reading: Triple<String, String, String>?,
    val onUpdated: () -> Unit,
    val onSchool: (NoticeEntity?) -> Unit,
    val onChange: (List<NoticeEntity>, String) -> Unit,
) {
    private val byId = flags.associateBy { it.identity }
    fun flag(item: NoticeEntity) = byId[item.identity]
}

internal val LocalNoticeActions = staticCompositionLocalOf<NoticeActions> { error("Missing notice actions") }
internal val LocalSelection = staticCompositionLocalOf<MessageSelection> { error("Missing selection") }

internal class MessageSelection {
    var selected by mutableStateOf(emptySet<Triple<String, String, String>>())
    var savedOnly by mutableStateOf(false)
    fun toggle(item: NoticeEntity) {
        selected = if (item.identity in selected) selected - item.identity else selected + item.identity
    }
}

internal suspend fun updateMessages(context: Context, items: List<NoticeEntity>, action: String) {
    val now = System.currentTimeMillis()
    val db = NoticesDatabase.get(context)
    val dao = db.noticeDao()
    db.withTransaction {
        val byId = dao.currentFlags().associateBy { it.identity }
        for (item in items) {
            val old = byId[item.identity] ?: NoticeFlags(item.sourceId, item.accountKey, item.remoteId)
            when (action) {
                "置顶", "取消置顶" -> dao.saveFlags(old.copy(pinnedAt = now.takeIf { action == "置顶" }))
                "收藏", "取消收藏" -> dao.saveFlags(old.copy(savedAt = now.takeIf { action == "收藏" }))
                else -> dao.setRead(item.sourceId, item.accountKey, item.remoteId, action == "已读", now.takeIf { action == "已读" })
            }
        }
    }
    if (action == "已读" || action == "未读") Reminders.refresh(context)
}

@Composable
internal fun MessageControls(manager: MessageSelection, current: List<NoticeEntity>, actions: NoticeActions) {
    var confirm by remember { mutableStateOf(false) }
    val chosen = current.filter { it.identity in manager.selected }
    val unread = current.filterNot { it.isRead }
    if (current.isEmpty()) return
    var correct by remember { mutableStateOf<NoticeEntity?>(null) }
    correct?.let { item ->
        CorrectionDialog(item, { correct = null; manager.selected = emptySet() }, {})
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (chosen.isNotEmpty()) {
            HyperChip("取消 · " + chosen.size) { manager.selected = emptySet() }
            chosen.singleOrNull()?.takeUnless { it.sourceId == ONE_SOURCE_ID }?.let { item ->
                HyperChip("识别纠错", action = ChipAction.Primary) { correct = item }
            }
            val pin = if (chosen.all { actions.flag(it)?.pinnedAt != null }) "取消置顶" else "置顶"
            val save = if (chosen.all { actions.flag(it)?.savedAt != null }) "取消收藏" else "收藏"
            HyperChip("全选") { manager.selected = current.map { it.identity }.toSet() }
            val canPin = chosen.all { it.sourceId != ONE_SOURCE_ID || it.recent(System.currentTimeMillis()) }
            for (action in listOfNotNull("未读", "已读", pin.takeIf { canPin || it == "取消置顶" }, save)) {
                HyperChip(action) {
                    actions.onChange(chosen, action)
                    manager.selected = emptySet()
                }
            }
        } else {
            HyperChip(if (manager.savedOnly) "显示全部" else "只看收藏") { manager.savedOnly = !manager.savedOnly }
            if (unread.isNotEmpty()) HyperChip("全部已读") { confirm = !confirm }
        }
    }
    if (confirm && unread.isNotEmpty() && chosen.isEmpty()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HyperChip("确认本栏 ${unread.size} 条", action = ChipAction.Primary) {
                    actions.onChange(unread, "已读")
                    confirm = false
                }
                HyperChip("取消") { confirm = false }
        }
    }
}