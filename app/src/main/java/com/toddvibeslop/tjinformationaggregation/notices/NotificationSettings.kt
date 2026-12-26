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
        scope.launch { Reminders.refresh(context, suppressPast = granted) }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val granted = Reminders.allowed(context)
        if (allowed != granted) scope.launch { Reminders.refresh(context, suppressPast = granted) }
        allowed = granted
    }
    SecondaryScreen("通知管理", onClose) {
        SettingsSection("同步状态") {
            val sync = state.syncState
            val last = sync?.lastSuccessAtEpochMs?.let { "上次更新 " + formatNoticeTime(it) } ?: "尚未同步"
            ActionCard("Canvas", listOfNotNull(last, sync?.lastErrorMessage).joinToString("\n"), "设置", onClick = onCanvas)
            val one = actions.oneStatus
            ActionCard("教务公告", one.status.ifEmpty {
                if (one.last > 0) "打开应用时更新 · " + formatNoticeTime(one.last) else "尚未连接"
            }, "打开") { actions.onSchool(null) }
            for (source in PushSource.entries) {
                val received = device.firstOrNull { it.courseId == source.packageName }?.postedAtEpochMs
                val description = received?.let { "最近收到 " + formatNoticeTime(it) } ?: "暂无消息"
                ActionCard(source.label, description, "打开") { openCourseApp(context, source.packageName) }
            }
        }
        ListenerSettings()
        SettingsSection("提醒") {
            var enabled by remember { mutableStateOf(prefs.getBoolean("enabled", false)) }
            SuperSwitch(enabled, { active ->
                enabled = active
                prefs.edit().putBoolean("enabled", active).apply()
                if (active && !allowed && Build.VERSION.SDK_INT >= 33) request.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                scope.launch { Reminders.refresh(context, suppressPast = active) }
            }, "通知提醒", summary = "仅提醒新公告和即将截止的作业")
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
}