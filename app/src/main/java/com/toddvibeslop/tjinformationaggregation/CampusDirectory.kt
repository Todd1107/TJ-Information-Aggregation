package com.toddvibeslop.tjinformationaggregation

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.core.graphics.drawable.toBitmap
import top.yukonga.miuix.kmp.basic.Icon
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.toddvibeslop.tjinformationaggregation.notices.PushSource
import com.toddvibeslop.tjinformationaggregation.notices.hasNotificationAccess
import com.toddvibeslop.tjinformationaggregation.notices.pushSettings
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.extra.SuperSwitch

internal data class CampusLink(
    val title: String, val detail: String, val url: String,
    val artwork: Int? = null, val symbol: ImageVector? = null,
    val external: Boolean = false,
)

internal val directory = listOf(
    "教务与课程" to listOf(
        CampusLink("教学一体化系统", "个人课表、考试和成绩", "https://1.tongji.edu.cn/", symbol = Icons.Outlined.CalendarMonth),
        CampusLink("Canvas", "课程公告与作业", "https://canvas.tongji.edu.cn/", R.drawable.campus_canvas),
        CampusLink("本科生院", "教学通知与办事指南", "https://bksy.tongji.edu.cn/", symbol = Icons.Outlined.School),
    ),
    "校园服务" to listOf(
        CampusLink("一网通办", "校内事务与申请", "https://all.tongji.edu.cn/", symbol = Icons.Outlined.Assignment),
        CampusLink("同济邮箱", "学校邮件", "https://mail.tongji.edu.cn/", R.drawable.campus_mail),
        CampusLink("同济大学图书馆", "馆藏与数字资源", "https://www.lib.tongji.edu.cn/", symbol = Icons.Outlined.LocalLibrary),
        CampusLink("正版软件平台", "校内软件授权", "https://software.tongji.edu.cn/", symbol = Icons.Outlined.DesktopWindows),
    ),
    "校园社区" to listOf(
        CampusLink("YourTJ", "学生社区与课程评价", "https://yourtj.de/",
            R.drawable.campus_yourtj, external = true),
        CampusLink("济你太美", "同济学生维护的网址导航", "https://www.tongji.icu/",
            R.drawable.campus_icu, external = true),
    ),
    "学校信息" to listOf(
        CampusLink("同济大学团委", "活动日历与学生组织", "https://youth.tongji.edu.cn/",
            symbol = Icons.Outlined.Groups),
        CampusLink("同济大学", "学校新闻与公告", "https://www.tongji.edu.cn/", R.drawable.campus_logo),
        CampusLink("信息化办公室", "校园网络与信息服务", "https://nic.tongji.edu.cn/", symbol = Icons.Outlined.Wifi),
    ),
)

@Composable
internal fun CampusDirectory(compact: Boolean, onOpen: (CampusLink) -> Unit, action: ScheduleMenuAction?,
                             onClose: () -> Unit, onMore: (androidx.compose.ui.geometry.Rect) -> Unit) {
    val context = LocalContext.current
    var unavailable by remember { mutableStateOf<String?>(null) }
    val favorites = remember { CampusFavorites(context) }
    fun open(link: CampusLink) {
        unavailable = null
        if (link.external) {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link.url))) }
                .onFailure { unavailable = "无法打开网站，请检查浏览器" }
        } else onOpen(link)
    }
    ScrollableScreen("其他", compact, bottom = 112.dp, onMore = onMore) {
        FavoriteEntries(favorites, ::open)
        val columns = when (windowLayout) {
            WindowLayout.Expanded -> 3
            WindowLayout.Medium -> 2
            WindowLayout.Compact -> 1
        }
        val groups = directory.map { (category, links) ->
            val group: @Composable () -> Unit = {
                SettingsSection(category) {
                    links.forEach { link ->
                        ActionCard(link.title, link.detail, thumbnail = { CampusThumbnail(link) },
                            onLongClick = { favorites.toggle(link) }) { open(link) }
                    }
                }
            }
            group
        }
        val apps: @Composable () -> Unit = {
            SettingsSection("课程平台") {
                PushSource.entries.filterNot { it.chat }.forEach { source ->
                    ActionCard(source.label, "打开课程应用", thumbnail = { AppThumbnail(source) }) {
                        unavailable = if (openCourseApp(context, source.packageName)) null else "请先安装对应的课程应用"
                    }
                }
            }
        }
        if (columns == 1) {
            groups.forEach { it() }
            apps()
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                val lanes = if (columns == 3) listOf(listOf(0, 4), listOf(1), listOf(3, 2))
                    else listOf(listOf(0, 3), listOf(1, 2, 4))
                val sections = groups + apps
                lanes.forEach { lane ->
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        lane.forEach { sections[it]() }
                    }
                }
            }
        }
        unavailable?.let { Text(it, color = scheme.onSurfaceVariantSummary) }
    }
    androidx.compose.animation.AnimatedVisibility(action != null,
        enter = androidx.compose.animation.slideInHorizontally(Motion.settle()) { it / 2 } + androidx.compose.animation.fadeIn(Motion.settle()),
        exit = androidx.compose.animation.slideOutHorizontally(Motion.release()) { it / 2 } + androidx.compose.animation.fadeOut(Motion.release())) {
        val option = remember { requireNotNull(action) }
        ManageFavorites(favorites, option, onClose)
    }
}

@Composable
internal fun CampusThumbnail(link: CampusLink) {
    val shape = RoundedCornerShape(12.dp)
    val tint = if (androidx.compose.foundation.isSystemInDarkTheme()) Color(0xFF92BCFF) else Color(0xFF2261B9)
    Box(Modifier.size(42.dp).clip(shape)
        .background(if (link.artwork != null) Color.White else tint.copy(alpha = .10f)),
        contentAlignment = Alignment.Center) {
        if (link.artwork != null) {
            Image(painterResource(link.artwork), null, Modifier.size(32.dp))
        } else {
            Icon(link.symbol ?: Icons.Outlined.Language, null, Modifier.size(23.dp), tint = tint)
        }
    }
}

@Composable
private fun AppThumbnail(source: PushSource) {
    val context = LocalContext.current
    val image = remember(context, source) {
        runCatching {
            context.packageManager.getApplicationIcon(source.packageName).toBitmap(128, 128).asImageBitmap()
        }.getOrNull()
    }
    if (image != null) {
        Image(image, null, Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)))
    } else {
        Icon(Icons.Outlined.School, null, Modifier.size(42.dp).padding(8.dp), tint = scheme.onSurfaceVariantSummary)
    }
}

internal fun openCourseApp(context: Context, packageName: String): Boolean {
    val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
    return runCatching { context.startActivity(intent) }.isSuccess
}

@Composable
internal fun ProfilePage(compact: Boolean, onWidgets: () -> Unit, onPermissions: () -> Unit, onUpdate: () -> Unit, onOpenSchool: () -> Unit, onManage: () -> Unit, inline: Boolean) {
    ScrollableScreen("我的", compact, bottom = 112.dp) {
        val school: @Composable () -> Unit = {
            SettingsSection("学校") {
                ActionCard("学校信息管理", "教务登录、课表、考试与 Canvas", onClick = onOpenSchool)
            }
        }
        val notices: @Composable () -> Unit = {
            SettingsSection("通知") {
                ActionCard("通知管理", "同步状态、监听与提醒", onClick = onManage)
            }
            SettingsSection("应用") {
                ActionCard("桌面小组件", "预览并添加课程和作业卡片", onClick = onWidgets)
                ActionCard("权限管理", "桌面小组件、提醒、通知访问与应用更新", onClick = onPermissions)
                ActionCard("检查更新", "聚·济 · " + installedVersion(androidx.compose.ui.platform.LocalContext.current), onClick = onUpdate)
            }
        }
        if (windowLayout.tablet && !inline) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) { school() }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) { notices() }
            }
        } else {
            school()
            notices()
        }
    }
}

@Composable
internal fun ListenerSettings() {
    val context = LocalContext.current
    val prefs = remember(context) { pushSettings(context) }
    var permitted by remember { mutableStateOf(hasNotificationAccess(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { permitted = hasNotificationAccess(context) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsSection("通知监听") {
            for (source in PushSource.entries) {
                var enabled by remember(source) { mutableStateOf(prefs.getBoolean(source.packageName, false)) }
                SuperSwitch(enabled, { selected ->
                    enabled = selected
                    prefs.edit().putBoolean(source.packageName, selected).apply()
                    if (selected && permitted) com.toddvibeslop.tjinformationaggregation.notices.refreshDeviceNotices(context, source)
                    if (selected && !permitted) context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }, source.label, summary = if (enabled && !permitted) "等待系统授权" else if (enabled && com.toddvibeslop.tjinformationaggregation.notices.connected) "监听已连接" else if (enabled) "等待系统连接" else if (source.chat) "本机筛选学习消息，需开启消息详情" else "收集手机收到的课程通知")
            }
            ActionCard("系统通知访问", if (permitted) "已授权" else "未授权") {
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
        }
        Text("常规监听仅保存筛选后的微信和 QQ 学习消息，无法读取聊天记录或隐藏的正文。关闭后保留已有记录。开发者模式下的指定群收集由独立开关控制。",
            Modifier.padding(horizontal = 16.dp), style = fonts.footnote1, color = scheme.onSurfaceVariantSummary)
    }
}