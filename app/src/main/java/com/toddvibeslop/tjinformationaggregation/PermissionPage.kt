package com.toddvibeslop.tjinformationaggregation

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.toddvibeslop.tjinformationaggregation.notices.Reminders
import com.toddvibeslop.tjinformationaggregation.notices.hasNotificationAccess
import top.yukonga.miuix.kmp.basic.Text

internal val xiaomiDevice get() = listOf(Build.MANUFACTURER, Build.BRAND).any {
    it.lowercase() in setOf("xiaomi", "redmi", "poco")
}

internal fun needsFirstGuide(seen: Boolean, installed: Long, updated: Long) = !seen && installed == updated

private fun guidePrefs(context: Context) = context.getSharedPreferences("permission_guide", Context.MODE_PRIVATE)

@Suppress("DEPRECATION")
internal fun showPermissionGuide(context: Context): Boolean {
    val prefs = guidePrefs(context)
    if (prefs.contains("seen")) return false
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    val first = needsFirstGuide(prefs.getBoolean("seen", false), info.firstInstallTime, info.lastUpdateTime)
    if (!first) prefs.edit().putBoolean("seen", true).apply()
    return first
}

private fun specialScreens(context: Context, access: Access): List<Intent> {
    val app = Uri.fromParts("package", context.packageName, null)
    val screen = when (access) {
        Access.Shortcut -> Intent("miui.intent.action.APP_PERM_EDITOR").setPackage("com.miui.securitycenter")
            .putExtra("extra_pkgname", context.packageName)
        Access.Send -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        Access.AutoStart -> Intent("miui.intent.action.OP_AUTO_START").setPackage("com.miui.securitycenter")
        Access.Listen -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        Access.Alarm -> if (android.os.Build.VERSION.SDK_INT >= 31) Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, app)
            else return emptyList()
        Access.Update -> Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, app)
    }
    return listOf(screen, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app))
}

private fun openSettings(context: Context, access: Access, launch: (Intent) -> Unit): Boolean {
    for (intent in specialScreens(context, access)) {
        if (runCatching { launch(intent) }.isSuccess) return true
    }
    Toast.makeText(context, "请在系统设置中打开「聚·济」的应用信息", Toast.LENGTH_LONG).show()
    return false
}

internal fun openShortcutSettings(context: Context) {
    openSettings(context, Access.Shortcut) { context.startActivity(it) }
}

internal fun openAutoStart(context: Context) {
    openSettings(context, Access.AutoStart) { context.startActivity(it) }
}

private enum class Access(val label: String, val hint: String) {
    Send("发送通知", "显示公告、作业截止和会议讲座提醒"),
    Shortcut("桌面快捷方式", "在「其他权限」中允许添加桌面小组件"),
    Listen("通知访问", "按需读取学习通、知到、微信和 QQ 推送，默认关闭"),
    AutoStart("自启动", "若通知访问已授权但监听未连接，请允许聚·济自启动"),
    Alarm("闹钟和提醒", "让会议和讲座提醒准时送达"),
    Update("安装应用", "从应用内安装已核验签名的聚·济更新"),
}

private fun accessState(context: Context) = buildMap<Access, Boolean?> {
    put(Access.Send, Reminders.allowed(context))
    // Xiaomi exposes a settings page, but no public API for this separate launcher permission.
    if (xiaomiDevice) put(Access.Shortcut, null)
    put(Access.Listen, hasNotificationAccess(context))
    if (xiaomiDevice) put(Access.AutoStart, null)
    if (Build.VERSION.SDK_INT >= 31) put(Access.Alarm, context.getSystemService(AlarmManager::class.java).precise())
    put(Access.Update, context.packageManager.canRequestPackageInstalls())
}

@Composable
internal fun PermissionPage(first: Boolean, close: () -> Unit) {
    val context = LocalContext.current
    var grants by remember { mutableStateOf(accessState(context)) }
    var visited by rememberSaveable { mutableStateOf(intArrayOf()) }
    var asked by rememberSaveable { mutableStateOf(false) }
    var queue by rememberSaveable { mutableStateOf(intArrayOf()) }
    var advancing by rememberSaveable { mutableStateOf(false) }
    fun refresh() {
        grants = accessState(context)
        AgendaReceiver.enqueue(context)
    }
    val screen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        refresh()
        advancing = queue.isNotEmpty()
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        refresh()
        advancing = queue.isNotEmpty()
    }
    fun ask(access: Access) {
        if (access == Access.Send && Build.VERSION.SDK_INT >= 33 && !asked && grants[access] == false) {
            asked = true
            request.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else if (!openSettings(context, access) { screen.launch(it) }) {
            queue = intArrayOf()
        } else if (grants[access] == null && access.ordinal !in visited) {
            visited += access.ordinal
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { grants = accessState(context) }
    LaunchedEffect(Unit) {
        if (first && !guidePrefs(context).getBoolean("seen", false)) {
            guidePrefs(context).edit().putBoolean("seen", true).apply()
            if (Build.VERSION.SDK_INT >= 33 && !asked && !Reminders.allowed(context)) ask(Access.Send)
        }
    }
    LaunchedEffect(advancing, queue) {
        if (!advancing) return@LaunchedEffect
        advancing = false
        val next = queue.firstOrNull { grants[Access.entries[it]] != true }
        queue = if (next == null) intArrayOf() else queue.dropWhile { it != next }.drop(1).toIntArray()
        if (next != null) ask(Access.entries[next])
    }
    val missing = grants.filter { (access, granted) ->
        granted != true && !(access == Access.Send && asked) && access.ordinal !in visited
    }.keys
    SecondaryScreen(if (first) "欢迎使用聚·济" else "权限管理", close) {
        if (first) Text("权限可稍后设置。提醒和监听需在「通知管理」中开启。",
            color = scheme.onSurfaceVariantSummary, style = fonts.body2)
        SettingsSection("功能权限") {
            grants.forEach { (access, granted) ->
                val action = when (granted) { true -> "已允许"; false -> "去授权"; null -> "去查看" }
                ActionCard(access.label, access.hint, action) { ask(access) }
            }
        }
        if (missing.isNotEmpty()) {
            HyperChip("依次申请剩余权限", Modifier.fillMaxWidth(), ChipAction.Primary) {
                queue = missing.map { it.ordinal }.toIntArray()
                advancing = true
            }
        }
        if (first) HyperChip("进入聚·济", Modifier.fillMaxWidth(),
            if (missing.isEmpty()) ChipAction.Primary else ChipAction.Neutral, click = close)
    }
}
