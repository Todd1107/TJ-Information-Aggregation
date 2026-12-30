package com.toddvibeslop.tjinformationaggregation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.toddvibeslop.tjinformationaggregation.school.web.SchoolLoginStore
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text

@Composable
internal fun SchoolLoginSettings(onLogin: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { SchoolLoginStore(context) }
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(store.exists()) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    SettingsSection("统一身份认证") {
        ActionCard("自动登录", when {
            !saved || !store.exists() -> "仅在本机加密保存账号和密码"
            store.paused() -> store.pauseMessage()
            else -> "已开启 · 优先使用学校网页会话"
        }, action = if (saved && store.exists()) "管理" else "设置") {
            failed = false
            editing = true
        }
    }
    var deleting by remember { mutableStateOf(false) }
    if (deleting) GlassPrompt("删除自动登录信息？", "移除本机保存的统一认证账号和密码。", "删除",
        { deleting = false }, destructive = true, enabled = !busy) {
        deleting = false
        busy = true
        scope.launch {
            failed = runCatching { store.clear() }.isFailure
            busy = false
            if (!failed) saved = false
            editing = failed
        }
    }
    if (!editing) return
    Dialog(
        onDismissRequest = { if (!busy) editing = false },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
    ) {
        var account by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        Column(Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(24.dp))
            .verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("自动登录", style = fonts.body1, color = scheme.onSurface)
            Text("会话失效时，在同济统一认证页自动填写并登录一次。验证码仍需手动完成。密码仅加密保存在这台手机上。",
                style = fonts.footnote1, color = scheme.onSurfaceVariantSummary)
            for (isPassword in listOf(false, true)) {
                Text(if (isPassword) "密码" else "统一认证账号", style = fonts.footnote1, color = scheme.onSurfaceVariantSummary)
                BasicTextField(if (isPassword) password else account, {
                    if (isPassword) password = it else account = it
                }, Modifier.fillMaxWidth().background(scheme.background, RoundedCornerShape(14.dp)).padding(14.dp),
                    textStyle = fonts.body2.copy(color = scheme.onSurface), cursorBrush = SolidColor(scheme.primary),
                    singleLine = true, enabled = !busy,
                    keyboardOptions = KeyboardOptions(keyboardType = if (isPassword) KeyboardType.Password else KeyboardType.Ascii),
                    visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None)
            }
            if (failed) Text("操作失败，请重试", color = scheme.onSurface)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HyperChip("取消", enabled = !busy) { editing = false }
                HyperChip("保存并登录", action = ChipAction.Primary,
                    enabled = !busy && account.isNotBlank() && password.isNotEmpty()) {
                    busy = true
                    scope.launch {
                        failed = runCatching { store.save(account, password) }.isFailure
                        busy = false
                        if (!failed) {
                            password = ""
                            saved = true
                            editing = false
                            onLogin()
                        }
                    }
                }
            }
            if (saved && store.exists()) HyperChip("删除已保存的账号和密码", action = ChipAction.Destructive, enabled = !busy) {
                // Dispose the secure input window before displaying the non-sensitive confirmation.
                editing = false
                deleting = true
            }
        }
    }
}
