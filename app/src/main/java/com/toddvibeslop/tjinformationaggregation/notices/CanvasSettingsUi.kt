package com.toddvibeslop.tjinformationaggregation.notices

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.toddvibeslop.tjinformationaggregation.SecondaryScreen
import com.toddvibeslop.tjinformationaggregation.ChipAction
import com.toddvibeslop.tjinformationaggregation.HyperChip
import com.toddvibeslop.tjinformationaggregation.fonts
import com.toddvibeslop.tjinformationaggregation.press
import com.toddvibeslop.tjinformationaggregation.scheme
import top.yukonga.miuix.kmp.basic.Text

private const val CANVAS_TOKEN_SETTINGS_URL = "https://canvas.tongji.edu.cn/profile/settings"
private val tokenPattern = Regex("""[A-Za-z0-9_~.\-]{40,128}""")

private fun readClipboardToken(context: Context): String? {
    return runCatching {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
        text?.takeIf { tokenPattern.matches(it) }
    }.getOrNull()
}

private class TokenEditorState {
    var awaitingClipboard = false
    var token by mutableStateOf("")
    var clipboardMessage by mutableStateOf<String?>(null)
    val hasToken by derivedStateOf { token.isNotBlank() }

    fun acceptClipboard(candidate: String?): Boolean {
        if (candidate == null) return false
        if (candidate != token) {
            token = candidate
            clipboardMessage = "已从剪贴板读取令牌，点“验证并同步”保存。"
        }
        return true
    }
}

@Composable
internal fun CanvasSettingsPage(
    state: NoticesUiState,
    onConnect: (String, Boolean?) -> Unit,
    onOpenSubscriptions: () -> Unit,
    onSync: () -> Unit,
    onRemoveCredential: () -> Unit,
    onDismissMessage: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val editor = remember { TokenEditorState() }
    LaunchedEffect(state.syncing, state.needsLegacyChoice) {
        if (!state.syncing && !state.needsLegacyChoice) editor.token = ""
    }
    val requiresReauth = state.syncState?.requiresReauth == true
    val connectedLabel = when {
        !state.connected -> "未连接"
        requiresReauth -> "需要重新验证"
        else -> "已连接"
    }
    val dotColor = when {
        !state.connected || requiresReauth -> androidx.compose.ui.graphics.Color(0xFFD14343)
        else -> androidx.compose.ui.graphics.Color(0xFF22A06B)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (editor.awaitingClipboard) {
            editor.awaitingClipboard = false
            editor.acceptClipboard(readClipboardToken(context))
        }
    }
    SecondaryScreen("Canvas 访问令牌", onClose) {
        Row(
            Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(20.dp))
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).background(dotColor, CircleShape))
            Spacer(Modifier.size(8.dp))
            Text("Canvas", color = scheme.onSurface, style = fonts.body1, fontWeight = FontWeight.Medium)
            Spacer(Modifier.size(8.dp))
            Text(connectedLabel, color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
            Spacer(Modifier.weight(1f))
            if (state.connected) {
                HyperChip(
                    label = if (state.syncing) "同步中…" else "同步",
                    enabled = !state.syncing,
                    click = onSync,
                )
            }
        }
        HyperChip("重新检查课程与日历订阅", click = onOpenSubscriptions)
        if (state.syncState?.lastErrorCategory?.startsWith("FEEDS") == true) {
            Text("每 6 小时自动同步 · ${state.syncState.lastErrorMessage.orEmpty()}",
                color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
        }
        CanvasTokenCard(
            editor = editor,
            needsLegacyChoice = state.needsLegacyChoice,
            onDismissMessage = onDismissMessage,
            syncing = state.syncing,
            connected = state.connected,
            onConnect = onConnect,
            onRemoveCredential = onRemoveCredential,
        )
        if (!state.needsLegacyChoice) state.message?.let { message ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(message, Modifier.weight(1f), color = scheme.onSurface, style = fonts.footnote1)
                HyperChip("知道了", click = onDismissMessage)
            }
        }
        Column(
            Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(24.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("令牌有效期", color = scheme.onSurface, style = fonts.body1, fontWeight = FontWeight.Medium)
            Text(
                "在 Canvas 的个人设置中查看到期时间。同步会检查令牌是否有效，失效后请重新生成。",
                color = scheme.onSurfaceVariantSummary,
                style = fonts.footnote1,
            )
            state.syncState?.lastSuccessAtEpochMs?.let {
                Text("最近成功同步：${formatNoticeTime(it)}", color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
            }
            if (requiresReauth) {
                Text("令牌已失效，已同步的数据仍可查看。", color = scheme.onSurface, style = fonts.footnote1)
            }
        }
        Spacer(Modifier.size(24.dp))
    }
}

@Composable
private fun CanvasTokenCard(
    editor: TokenEditorState,
    needsLegacyChoice: Boolean,
    onDismissMessage: () -> Unit,
    syncing: Boolean,
    connected: Boolean,
    onConnect: (String, Boolean?) -> Unit,
    onRemoveCredential: () -> Unit,
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    var confirmRemove by remember { mutableStateOf(false) }
    var openFailed by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(24.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (needsLegacyChoice) {
            Text("旧版未记录账号身份。新令牌属于同一账号时，沿用已读和手动完成记录。切换账号会清除原账号的本地缓存。",
                color = scheme.onSurface, style = fonts.body2)
            HyperChip("同一账号，保留记录", action = ChipAction.Primary, enabled = !syncing) {
                onConnect(editor.token.trim(), true)
            }
            HyperChip("切换账号并清除旧缓存", action = ChipAction.Destructive, enabled = !syncing) {
                onConnect(editor.token.trim(), false)
            }
            HyperChip("取消", enabled = !syncing) {
                editor.token = ""
                onDismissMessage()
            }
            return@Column
        }
        TokenInputField(editor)
        Text(
            "在 Canvas 生成并复制令牌，返回后核对并验证。",
            color = scheme.onSurfaceVariantSummary,
            style = fonts.footnote1,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HyperChip("打开 Canvas", action = ChipAction.Primary) {
                editor.awaitingClipboard = true
                openFailed = false
                runCatching { uriHandler.openUri(CANVAS_TOKEN_SETTINGS_URL) }
                    .onFailure { editor.awaitingClipboard = false; openFailed = true }
            }
            HyperChip("读取剪贴板") {
                editor.clipboardMessage = null
                if (!editor.acceptClipboard(readClipboardToken(context))) {
                    editor.clipboardMessage = "剪贴板中没有识别到 Canvas 令牌。"
                }
            }
        }
        if (openFailed) {
            Text(
                "无法打开系统浏览器，请检查是否有可用的浏览器。",
                color = scheme.onSurfaceVariantSummary,
                style = fonts.footnote1,
            )
        }
        editor.clipboardMessage?.let {
            Text(it, color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
        }
        HyperChip(
            label = if (syncing) "正在验证并同步…" else "验证并同步",
            action = ChipAction.Primary,
            enabled = !syncing && editor.hasToken,
            click = {
                val submitted = editor.token.trim()
                if (submitted.isNotEmpty()) {
                    editor.clipboardMessage = null
                    onConnect(submitted, null)
                }
            },
        )
        if (connected) {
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
                        editor.token = ""
                        onRemoveCredential()
                    }
                }
            } else {
                HyperChip("移除访问令牌", action = ChipAction.Destructive, enabled = !syncing) {
                    confirmRemove = true
                }
            }
        }
    }
}

@Composable
private fun TokenInputField(editor: TokenEditorState) {
    BasicTextField(
        value = editor.token,
        onValueChange = { editor.token = it; editor.clipboardMessage = null },
        modifier = Modifier.fillMaxWidth()
            .background(scheme.surface, RoundedCornerShape(16.dp))
            .border(1.dp, scheme.onSurface.copy(alpha = .08f), RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 14.dp),
        textStyle = fonts.body1.copy(color = scheme.onSurface),
        cursorBrush = SolidColor(scheme.onSurface),
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        decorationBox = { inner ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (editor.token.isEmpty()) {
                    Text("粘贴访问令牌", color = scheme.onSurfaceVariantSummary, style = fonts.body1)
                }
                inner()
            }
        },
    )
}