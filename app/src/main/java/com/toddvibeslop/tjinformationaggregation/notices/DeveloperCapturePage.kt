package com.toddvibeslop.tjinformationaggregation.notices

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.toddvibeslop.tjinformationaggregation.*
import com.toddvibeslop.tjinformationaggregation.school.web.ProtectSchoolWindow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.extra.SuperSwitch

@Composable
internal fun DeveloperCapturePage(close: () -> Unit) {
    ProtectSchoolWindow()
    val context = LocalContext.current
    val archive = remember { GroupCapture.get(context) }
    val state by archive.state.collectAsState()
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var permitted by remember { mutableStateOf(hasNotificationAccess(context)) }
    var source by remember { mutableStateOf(PushSource.QQ) }
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    fun runAction(block: suspend () -> Unit) {
        if (busy) return
        focus.clearFocus()
        confirm = ""
        message = ""
        busy = true
        scope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { message = "操作失败，请检查设备存储和权限后重试" }
            finally { busy = false }
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        permitted = hasNotificationAccess(context)
        if (state.enabled && permitted) refreshDeviceNotices(context)
    }
    LaunchedEffect(archive) {
        try { archive.load() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { message = "无法读取本机配置，请检查设备密钥" }
    }
    SecondaryScreen("开发者模式", close) {
        val hint = when {
            !state.loaded -> "正在读取本机配置"
            state.count >= CAPTURE_LIMIT -> "已达到 $CAPTURE_LIMIT 条上限，导出并清空后可继续"
            state.groups.isEmpty() -> "先添加需要记录的群，再开启收集"
            !permitted -> "需要系统通知访问权限"
            !state.enabled -> "已关闭，保留本机记录"
            !connected -> "已开启，等待系统连接"
            else -> "监听已连接 · 仅记录下方 ${state.groups.size} 个群"
        }
        SettingsSection("本机收集") {
            SuperSwitch(state.enabled, { enabled ->
                when {
                    !enabled -> runAction { archive.enable(false) }
                    !permitted -> context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    else -> runAction {
                        archive.enable(true)
                        refreshDeviceNotices(context)
                    }
                }
            }, "收集指定群的原始通知", summary = hint,
                enabled = !busy && (state.enabled || state.loaded && state.groups.isNotEmpty() && state.count < CAPTURE_LIMIT))
            if (!permitted) ActionCard("系统通知访问", "授权后请手动打开收集开关") {
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
        }
        Text("只记录开启后收到的通知快照，包括群名、昵称、时间和可见原文，可能含重复消息。加密保存在本机，不上传，不参与待办识别。常规监听独立运行。",
            Modifier.padding(horizontal = 16.dp), style = fonts.footnote1, color = scheme.onSurfaceVariantSummary)

        SettingsSection("指定群 · ${state.groups.size}") {
            for (group in state.groups) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(group.name, style = fonts.body1, color = scheme.onSurface)
                        Text(group.source.label, style = fonts.footnote1, color = scheme.onSurfaceVariantSummary)
                    }
                    if (!state.enabled) HyperChip("移除", action = ChipAction.Destructive, enabled = !busy) {
                        runAction { archive.configure(state.groups - group) }
                    }
                }
            }
            if (state.enabled) Text("请先停止收集再修改群列表", Modifier.padding(16.dp),
                style = fonts.body2, color = scheme.onSurfaceVariantSummary)
            else {
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (platform in listOf(PushSource.QQ, PushSource.WeChat)) {
                        HyperChip(platform.label, Modifier.weight(1f),
                            if (platform == source) ChipAction.Primary else ChipAction.Neutral, enabled = !busy) {
                            source = platform
                            confirm = ""
                        }
                    }
                }
                BasicTextField(name, { name = it }, Modifier.fillMaxWidth().padding(16.dp),
                    enabled = !busy, singleLine = true, textStyle = fonts.body1.copy(color = scheme.onSurface),
                    cursorBrush = SolidColor(scheme.primary), decorationBox = { field ->
                        Box {
                            if (name.isEmpty()) Text("输入完整群名，保留原有空格", color = scheme.onSurfaceVariantSummary)
                            field()
                        }
                    })
                val duplicate = state.groups.any { it.source == source && it.name == name }
                HyperChip(if (duplicate) "该群已添加" else "添加指定群",
                    Modifier.fillMaxWidth().padding(16.dp), enabled = state.loaded && !busy && !duplicate &&
                        name.isNotBlank() && name.length <= 256) {
                    val group = CaptureGroup(source, name)
                    runAction {
                        archive.configure(state.groups + group)
                        name = ""
                    }
                }
            }
        }
        Text("应用和群名须完全相同，区分大小写及空格。按会话标题匹配，普通通知使用通知标题。同名会话无法区分。隐藏的正文或已清除的历史无法补回。",
            Modifier.padding(horizontal = 16.dp), style = fonts.footnote1, color = scheme.onSurfaceVariantSummary)
        SettingsSection("原始记录 · ${state.count} 条") {
            Text("仅导出到本机 Download/JuJi。JSON 文件为明文，可能含个人信息，请妥善保管。清空只删除应用内记录，不删除已导出的文件。",
                Modifier.padding(16.dp), style = fonts.body2, color = scheme.onSurfaceVariantSummary)
            if (state.failed) Text("部分记录写入失败，请检查存储空间", Modifier.padding(16.dp), color = scheme.onSurface)
            if (message.isNotEmpty()) Text(message, Modifier.padding(16.dp), color = scheme.primary, style = fonts.body2)
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HyperChip("导出 JSON", Modifier.weight(1f), ChipAction.Primary,
                    enabled = !busy && state.count > 0) { confirm = "export" }
                HyperChip("清空记录", Modifier.weight(1f), ChipAction.Destructive,
                    enabled = !busy && !state.enabled && state.count > 0) { confirm = "clear" }
            }
            if (confirm == "export") GlassPrompt("导出明文？", "原始消息将以明文保存在本机 Download/JuJi 文件夹。",
                "导出", { confirm = "" }, enabled = !busy) {
                runAction { message = "已导出至 Download/JuJi/" + archive.export().name }
            }
            if (confirm == "clear") GlassPrompt("清空记录？", "将删除应用内的采集记录，已导出的文件不受影响。",
                "清空", { confirm = "" }, destructive = true, enabled = !busy && !state.enabled) {
                runAction { archive.clear(); message = "本机记录已清空" }
            }
        }
    }
}
