package com.toddvibeslop.tjinformationaggregation

import android.app.*
import android.content.*
import android.net.Uri
import android.provider.Settings
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import com.toddvibeslop.tjinformationaggregation.notices.*
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.extra.SuperSwitch
import top.yukonga.miuix.kmp.extra.WindowDropdown
import java.io.File

@Composable
internal fun DataPage(owner: String, dots: Boolean, toggle: (Boolean) -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    var exporting by remember { mutableStateOf(false) }
    var uri by remember { mutableStateOf<Uri?>(null) }
    var preview by remember { mutableStateOf<Backup?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) uri = it.data?.data?.takeIf { u -> u.scheme == "content" }
    }
    fun pick(save: Boolean) {
        if (busy) return
        preview = null
        status = ""
        exporting = save
        runCatching {
            picker.launch(Intent(if (save) Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = if (save) "application/octet-stream" else "*/*"
                putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                if (save) putExtra(Intent.EXTRA_TITLE, "JuJi-${java.time.LocalDate.now()}.juji")
            })
        }.onFailure { status = "无法打开文件选择器" }
    }
    uri?.let { file ->
        Dialog({ if (!busy) uri = null }, properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn)) {
            var password by remember { mutableStateOf("") }
            var confirm by remember { mutableStateOf("") }
            Column(Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(26.dp))
                .verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (exporting) "设置备份密码" else "输入备份密码", color = scheme.onSurface, style = fonts.title3)
                if (exporting) Text("至少 8 位，忘记密码无法恢复", color = scheme.onSurfaceVariantSummary)
                repeat(if (exporting) 2 else 1) { index ->
                    if (index > 0) Text("确认密码", color = scheme.onSurfaceVariantSummary)
                    BasicTextField(if (index == 0) password else confirm, {
                        if (index == 0) password = it.take(128) else confirm = it.take(128)
                    }, Modifier.fillMaxWidth().background(scheme.background, RoundedCornerShape(14.dp)).padding(14.dp),
                        textStyle = fonts.body2.copy(color = scheme.onSurface), cursorBrush = SolidColor(scheme.primary),
                        singleLine = true, enabled = !busy, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        visualTransformation = PasswordVisualTransformation())
                }
                if (status.isNotBlank()) Text(status, color = scheme.onSurface)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    HyperChip("取消", Modifier.weight(1f), enabled = !busy) { uri = null; status = "" }
                    HyperChip(if (busy) "处理中" else if (exporting) "导出" else "预览", Modifier.weight(1f),
                        ChipAction.Primary, enabled = !busy && password.length >= 8 && (!exporting || password == confirm)) {
                        val key = password.toCharArray()
                        busy = true
                        scope.launch {
                            try {
                                preview = withContext(Dispatchers.IO) {
                                    val resolver = app.contentResolver
                                    if (exporting) {
                                        val data = app.snapshot(owner).also { it.validate() }
                                        val payload = BackupCipher.seal(Json.encodeToString(data).toByteArray(), key)
                                        requireNotNull(resolver.openOutputStream(file, "wt")).use { it.write(payload) }
                                        null
                                    } else {
                                        val payload = requireNotNull(resolver.openInputStream(file)).use { input ->
                                            val out = java.io.ByteArrayOutputStream()
                                            val bytes = ByteArray(8192)
                                            while (true) {
                                                val size = input.read(bytes)
                                                if (size < 0) break
                                                require(out.size() + size <= BackupCipher.MAX)
                                                out.write(bytes, 0, size)
                                            }
                                            out.toByteArray()
                                        }
                                        Json.decodeFromString<Backup>(BackupCipher.open(payload, key).decodeToString()).also { it.validate() }
                                    }
                                }
                                status = if (exporting) "已导出加密备份" else ""
                                uri = null
                            } catch (e: CancellationException) { throw e }
                            catch (_: Exception) { status = if (exporting) "导出失败，请检查存储空间" else "密码错误或备份文件无效" }
                            finally { key.fill(' '); busy = false }
                        }
                    }
                }
            }
        }
    }

    SecondaryScreen("数据与提醒", { if (!busy) close() }, 16.dp) {
        SettingsSection("本地备份") {
            ActionCard("导出备份", "不含登录信息、通知正文和采集记录") { pick(true) }
            ActionCard("从文件恢复", "先预览，再选择恢复方式") { pick(false) }
        }
        if (status.isNotBlank()) Text(status, color = scheme.onSurface)
        preview?.let { data ->
            var mode by remember(data) { mutableIntStateOf(0) }
            var confirm by remember(data, mode) { mutableStateOf(false) }
            SettingsSection("备份预览") {
                Text("${data.terms.size} 个学期 · ${data.terms.sumOf { it.classes?.courses?.size ?: 0 }} 门课程 · " +
                    "${data.terms.sumOf { it.exams?.exams?.size ?: 0 }} 场考试\n" +
                    "${data.terms.sumOf { it.changes.size }} 项安排 · ${data.terms.sumOf { it.edits.size }} 条待办记录 · ${data.rules.size} 条规则",
                    Modifier.padding(16.dp), color = scheme.onSurface)
                WindowDropdown(listOf("合并，已有记录优先", "覆盖备份所含学期与设置"), mode, "恢复方式") { mode = it }
            }
            fun restore() {
                val replace = mode == 1
                busy = true
                scope.launch {
                    try {
                        withContext(NonCancellable + Dispatchers.IO) { app.restore(owner, data, replace) }
                        context.startActivity(Intent(context, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                    } catch (_: Exception) { status = "恢复失败，请检查学期设置和存储空间" }
                    finally { busy = false }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HyperChip("取消", Modifier.weight(1f), enabled = !busy) { preview = null }
                HyperChip(if (busy) "恢复中" else "恢复", Modifier.weight(1f),
                    if (mode == 1) ChipAction.Destructive else ChipAction.Primary, enabled = !busy) {
                    if (mode == 1) confirm = true else restore()
                }
            }
            if (confirm) GlassPrompt("覆盖本机数据？", "备份所含学期与设置将替换本机对应记录。",
                "确认覆盖", { confirm = false }, destructive = true, enabled = !busy) {
                confirm = false
                restore()
            }
        }
        SettingsSection("日程") { SuperSwitch(dots, toggle, "标记作业截止日") }
        ReminderStatus()
        CacheActions()
    }
}

@Composable
private fun ReminderStatus() {
    val context = LocalContext.current
    val alarm = context.getSystemService(AlarmManager::class.java)
    val manager = context.getSystemService(NotificationManager::class.java)
    var revision by remember { mutableIntStateOf(0) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        revision++
        onPauseOrDispose {}
    }
    key(revision) {
        SettingsSection("提醒状态") {
            ActionCard("系统通知", if (Reminders.allowed(context)) "已允许" else "未授权") {
                context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
            }
            val prefs = Reminders.settings(context)
            val events = coursePrefs(context)
            for ((channel, title, settings) in listOf(Triple("deadline", "作业截止", prefs), Triple("lessons", "会议与讲座", events))) {
                val next = settings.getLong("next", Long.MAX_VALUE)
                val info = when {
                    !settings.getBoolean("enabled", false) -> "未开启"
                    !Reminders.allowed(context) -> "缺少通知权限"
                    manager.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE -> "通知渠道已关闭"
                    next == Long.MAX_VALUE || next <= System.currentTimeMillis() -> "暂无安排"
                    else -> "下次提醒 " + formatNoticeTime(next)
                }
                Text("$title  ·  $info", Modifier.padding(horizontal = 16.dp, vertical = 10.dp), color = scheme.onSurface)
            }
            if (!alarm.precise()) Text("系统可能延后活动提醒", Modifier.padding(16.dp), color = scheme.onSurfaceVariantSummary)
        }
    }
}

@Composable
private fun CacheActions() {
    val app = LocalContext.current.applicationContext
    var revision by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val groups by produceState<Map<String, Pair<List<File>, Long>>>(emptyMap(), revision) {
        value = withContext(Dispatchers.IO) {
            mapOf("更新安装包" to File(app.cacheDir, "updates").listFiles().orEmpty().filter { it.extension == "apk" },
                "校历临时文件" to app.cacheDir.listFiles().orEmpty().filter { it.name.startsWith("calendar") && it.extension == "pdf" },
                "开发者采集记录" to File(app.noBackupFilesDir, "group_capture").listFiles().orEmpty().filter { it.name.endsWith(".record") })
                .mapValues { (_, files) -> files to files.sumOf { it.length() } }
        }
    }
    SettingsSection("存储空间") {
        groups.forEach { (label, info) ->
            val (files, size) = info
            ActionCard(label, Formatter.formatFileSize(app, size),
                if (size == 0L) "无缓存" else "清除", navigate = false) {
                if (size > 0) confirm = label
            }
            if (confirm == label) GlassPrompt("清除$label？", "清除后将无法恢复。", "清除",
                { confirm = null }, destructive = true) {
                confirm = null
                scope.launch {
                    withContext(Dispatchers.IO) {
                        if (label == "开发者采集记录") GroupCapture.get(app).clear()
                        else files.filter { it.isFile }.forEach { it.delete() }
                    }
                    revision++
                }
            }
        }
    }
}
