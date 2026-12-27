package com.toddvibeslop.tjinformationaggregation.notices

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.toddvibeslop.tjinformationaggregation.SecondaryScreen
import com.toddvibeslop.tjinformationaggregation.ChipAction
import com.toddvibeslop.tjinformationaggregation.HyperChip
import com.toddvibeslop.tjinformationaggregation.fonts
import com.toddvibeslop.tjinformationaggregation.press
import com.toddvibeslop.tjinformationaggregation.scheme
import top.yukonga.miuix.kmp.basic.Text

@Composable
internal fun CanvasSettingsPage(
    state: NoticesUiState,
    onOpenSubscriptions: () -> Unit,
    onSync: () -> Unit,
    onRemoveCredential: () -> Unit,
    onDismissMessage: () -> Unit,
    onClose: () -> Unit,
) {
    var confirmRemove by remember { mutableStateOf(false) }
    val subscribed = state.syncState?.lastErrorCategory?.startsWith("FEEDS") == true
    SecondaryScreen("Canvas 通知", onClose) {
        Column(Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(20.dp))
            .padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (subscribed) "课程与日历订阅" else "连接 Canvas", color = scheme.onSurface,
                style = fonts.body1, fontWeight = FontWeight.Medium)
            Text("公告和日历每 6 小时同步。作业提交状态和具体截止时间通过 Canvas 网页登录获取。",
                color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HyperChip(if (subscribed) "重新检查订阅" else "连接订阅", action = ChipAction.Primary,
                    enabled = !state.syncing, click = onOpenSubscriptions)
                if (subscribed) HyperChip(if (state.syncing) "同步中…" else "同步",
                    enabled = !state.syncing, click = onSync)
            }
            state.message?.let {
                Text(it, Modifier.press(click = onDismissMessage), color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
            }
        }
        val syncing = state.syncing
        if (state.connected) {
            if (confirmRemove) {
                Text(
                    "移除后将删除本机 Canvas 公告、作业、课程缓存和同步状态。课表、考试和其他数据不受影响。",
                    color = scheme.onSurface,
                    style = fonts.footnote1,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HyperChip("取消", click = { confirmRemove = false })
                    HyperChip("确认移除", action = ChipAction.Destructive, enabled = !syncing) {
                        confirmRemove = false
                        onRemoveCredential()
                    }
                }
            } else {
                HyperChip("移除订阅", action = ChipAction.Destructive, enabled = !syncing) {
                    confirmRemove = true
                }
            }
        }
    }
}
