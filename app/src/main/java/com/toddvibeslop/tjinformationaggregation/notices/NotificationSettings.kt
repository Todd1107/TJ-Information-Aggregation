package com.toddvibeslop.tjinformationaggregation.notices

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.toddvibeslop.tjinformationaggregation.*
import com.toddvibeslop.tjinformationaggregation.notices.data.*
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.extra.SuperSwitch

@Composable
internal fun NotificationSettings(
    state: NoticesUiState, device: List<NoticeEntity>, onClose: () -> Unit, onCanvas: () -> Unit,
) {
    val context = LocalContext.current
    val actions = LocalNoticeActions.current
    val prefs = remember { Reminders.settings(context) }
    val scope = rememberCoroutineScope()
    var allowed by remember { mutableStateOf(Reminders.allowed(context)) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        allowed = granted
        AgendaReceiver.enqueue(context)
        scope.launch { Reminders.refresh(context, suppressPast = granted) }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val granted = Reminders.allowed(context)
        if (allowed != granted) scope.launch { Reminders.refresh(context, suppressPast = granted) }
        allowed = granted
    }
    var switches by remember { mutableStateOf(pushSettings(context).all) }
    DisposableEffect(context) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { prefs, _ -> switches = prefs.all }
        pushSettings(context).registerOnSharedPreferenceChangeListener(listener)
        onDispose { pushSettings(context).unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val lessons = remember { coursePrefs(context) }
    var courseOn by remember { mutableStateOf(lessons.getBoolean("enabled", false)) }
    var minutes by remember { mutableIntStateOf(lessons.getInt("lead", 15)) }
    val alarm = remember { context.getSystemService(android.app.AlarmManager::class.java) }
    var precise by remember { mutableStateOf(alarm.precise()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        precise = alarm.precise()
        AgendaReceiver.enqueue(context)
    }
    var developer by remember { mutableStateOf(false) }
    SecondaryScreen("通知管理", onClose) {
        var access by remember { mutableStateOf(hasNotificationAccess(context)) }
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { access = hasNotificationAccess(context) }
        SettingsSection("同步健康检查") {
            ActionCard("Canvas", canvasHealth(state), "设置", onClick = onCanvas)
            val one = actions.oneStatus
            val last = if (one.last > 0) "上次更新 " + formatNoticeTime(one.last) else "暂无成功记录"
            val status = when {
                one.needsUser -> one.status
                one.refresh -> "正在刷新"
                one.status.isNotBlank() -> one.status.replace("，点此重试", "")
                !onePrefs(context).contains("account") -> "尚未连接"
                one.last == 0L -> "尚未验证登录"
                else -> "上次校验已登录 · 进入应用时更新"
            }
            ActionCard("教务公告", "$status\n$last", "打开") { actions.onSchool(null) }
            for (source in PushSource.entries) {
                val received = device.firstOrNull { it.courseId == source.packageName }?.postedAtEpochMs
                val health = pushStatus(source, switches[source.packageName] == true, access)
                val recent = received?.let { "最近收到 " + formatNoticeTime(it) } ?: "暂无推送记录"
                ActionCard(source.label, "$health\n$recent", "打开") { openCourseApp(context, source.packageName) }
            }
        }
        RecognitionSettings()
        RuleSettings()
        SettingsSection("活动提醒") {
            SuperSwitch(courseOn, { active ->
                courseOn = active
                lessons.edit().putBoolean("enabled", active).apply()
                if (active && !allowed && Build.VERSION.SDK_INT >= 33) request.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                AgendaReceiver.enqueue(context)
            }, "会议与讲座提醒", summary = "仅提醒有开始时间的会议和讲座")
            if (courseOn) {
                ActionCard("提前提醒", "开始前 $minutes 分钟") {
                    val input = android.widget.EditText(context).apply {
                        inputType = android.text.InputType.TYPE_CLASS_NUMBER
                        setText(minutes.toString())
                        selectAll()
                    }
                    android.app.AlertDialog.Builder(context).setTitle("提前分钟数（1–120）").setView(input)
                        .setPositiveButton("确定") { _, _ ->
                            val n = input.text.toString().toIntOrNull()
                            if (n != null && n in 1..120) {
                                minutes = n
                                lessons.edit().putInt("lead", n).apply()
                                AgendaReceiver.enqueue(context)
                            } else android.widget.Toast.makeText(context, "请输入 1 至 120", android.widget.Toast.LENGTH_SHORT).show()
                        }.setNegativeButton("取消", null).show()
                }
                if (!precise && Build.VERSION.SDK_INT >= 31) ActionCard("准时提醒", "未授权精确闹钟，系统可能延迟送达", "授权") {
                    runCatching { context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        android.net.Uri.parse("package:${context.packageName}"))) }
                }
            }
        }
        ListenerSettings()
        SettingsSection("开发者") {
            val archive = remember { GroupCapture.get(context) }
            val capture by archive.state.collectAsState()
            ActionCard("开发者模式", if (capture.enabled || archive.startedAt > 0)
                "正在本机收集指定群的原始通知" else "指定群原始通知与本地导出") { developer = true }
        }
        SettingsSection("提醒") {
            var enabled by remember { mutableStateOf(prefs.getBoolean("enabled", false)) }
            SuperSwitch(enabled, { active ->
                enabled = active
                prefs.edit().putBoolean("enabled", active).apply()
                if (active && !allowed && Build.VERSION.SDK_INT >= 33) request.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                scope.launch { Reminders.refresh(context, suppressPast = active) }
            }, "通知提醒", summary = "仅提醒 Canvas、1 系统公告和作业截止。仅有日期的作业在截止日 9 点提醒")
            ActionCard("系统通知权限", if (allowed) "已授权" else "未授权") {
                context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
            }
            if (enabled) {
                val options = listOf("quiet" to "夜间免打扰 · 23:00 至 08:00", ONE_SOURCE_ID to "教务新公告",
                    CANVAS_SOURCE_ID to "Canvas 新公告", "lead24" to "作业提前 24 小时", "lead2" to "作业提前 2 小时",
                    "lead1" to "作业提前 1 小时")
                for ((key, label) in options) {
                    var checked by remember(key) { mutableStateOf(prefs.getBoolean(key, key != "lead1")) }
                    SuperSwitch(checked, {
                        checked = it
                        prefs.edit().putBoolean(key, it).apply()
                        scope.launch { Reminders.refresh(context, suppressPast = key.startsWith("lead")) }
                    }, label)
                }
            }
        }
    }
    SecondaryPage(developer) {
        DeveloperCapturePage { developer = false }
    }
}
