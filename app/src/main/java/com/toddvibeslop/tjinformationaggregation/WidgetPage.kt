package com.toddvibeslop.tjinformationaggregation

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.content.ComponentName
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import java.util.UUID
import top.yukonga.miuix.kmp.extra.WindowDropdown
import top.yukonga.miuix.kmp.extra.SuperArrow
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import java.time.LocalDate

internal const val PINNED = "com.toddvibeslop.tjinformationaggregation.WIDGET_PINNED"
internal var confirmedPin by mutableStateOf<String?>(null)
internal enum class PinResult { Waiting, Added, Help }

internal fun pinResult(confirmed: Boolean, previous: IntArray, current: IntArray, expired: Boolean) = when {
    confirmed || current.any { it !in previous } -> PinResult.Added
    expired -> PinResult.Help
    else -> PinResult.Waiting
}

@Composable
internal fun WidgetPage(plan: ScheduleDisplay, close: () -> Unit) {
    val context = LocalContext.current
    val manager = remember { AppWidgetManager.getInstance(context) }
    var target by rememberSaveable { mutableIntStateOf(0) }
    var token by rememberSaveable { mutableStateOf("") }
    var before by rememberSaveable { mutableStateOf(intArrayOf()) }
    var result by rememberSaveable { mutableStateOf(PinResult.Help) }
    var resumed by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumed++ }
    LaunchedEffect(token, confirmedPin, resumed) {
        if (token.isEmpty() || result == PinResult.Added) return@LaunchedEffect
        val type = widgetTypes.entries.firstOrNull { it.value == target }?.key ?: return@LaunchedEffect
        fun check(expired: Boolean) {
            val ids = runCatching { manager.getAppWidgetIds(ComponentName(context, type)) }.getOrDefault(intArrayOf())
            result = pinResult(confirmedPin == token, before, ids, expired)
        }
        check(result == PinResult.Help)
        if (result == PinResult.Waiting) {
            delay(1800)
            check(true)
        }
    }
    val inbox = com.toddvibeslop.tjinformationaggregation.notices.LocalTasks.current.inbox
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    val installed = remember(resumed, result) { widgetIds(context, manager) }
    val cards by produceState<Map<Int, RemoteViews>>(emptyMap(), plan, inbox, resumed) {
        while (true) {
            value = withContext(Dispatchers.IO) {
                val result = mutableMapOf<Int, RemoteViews>()
                renderWidgets(context, widgetTypes.values.associateWith { it }, plan.widgetTimeline(),
                    System.currentTimeMillis(), LocalDate.now(campusZone), inbox) { layout, views -> result[layout] = views }
                result
            }
            kotlinx.coroutines.delay(60000)
        }
    }
    SecondaryScreen("桌面小组件", close) {
        if (installed.isNotEmpty()) SettingsSection("桌面上的小组件") {
            installed.forEach { (id, layout) ->
                val same = installed.filterValues { it == layout }.keys.sorted()
                val suffix = if (same.size > 1) " · ${same.indexOf(id) + 1}" else ""
                SuperArrow(widgetName(layout) + suffix, summary = "外观与字号", onClick = { editing = id })
            }
        }
        for ((provider, layout) in widgetTypes) {
            val small = layout == R.layout.widget_next
            val large = layout == R.layout.widget_overview || layout == R.layout.widget_week
            val size = if (small) "2 × 2" else if (large) "4 × 4" else "4 × 2"
            val title = widgetName(layout)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("$title  ·  $size", Modifier.weight(1f), color = scheme.onSurface, style = fonts.body1)
                val waiting = target == layout && result == PinResult.Waiting
                HyperChip(if (waiting) "请求中" else "添加", action = ChipAction.Primary, enabled = !waiting) {
                    val component = ComponentName(context, provider)
                    target = layout
                    token = UUID.randomUUID().toString()
                    before = intArrayOf()
                    val accepted = runCatching {
                        if (!manager.isRequestPinAppWidgetSupported) return@runCatching false
                        before = manager.getAppWidgetIds(component)
                        val callback = PendingIntent.getBroadcast(context, layout,
                            Intent(context, provider).setAction(PINNED).putExtra("token", token),
                            PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT)
                        val extras = Bundle().apply {
                            cards[layout]?.let { putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW, it) }
                        }
                        manager.requestPinAppWidget(component, extras, callback)
                    }.getOrDefault(false)
                    if (!accepted) token = ""
                    result = if (accepted) PinResult.Waiting else PinResult.Help
                }
            }
            AnimatedVisibility(target == layout) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val hint = when (result) {
                        PinResult.Waiting -> "已请求添加，请在桌面弹窗中确认"
                        PinResult.Added -> "「$title」已添加到桌面"
                        PinResult.Help -> buildString {
                            append(if (token.isEmpty()) "桌面未接受添加请求。" else "未收到桌面确认。")
                            if (xiaomiDevice) append("若没有弹窗，请在「其他权限」中允许「桌面快捷方式」，返回后再点添加。")
                            append("也可长按桌面空白处，在小组件列表找到「聚·济」。")
                        }
                    }
                    Text(hint, color = if (result == PinResult.Added) scheme.primary else scheme.onSurfaceVariantSummary,
                        style = fonts.body2)
                    if (xiaomiDevice && result == PinResult.Help) {
                        HyperChip("打开权限设置") { openShortcutSettings(context) }
                    }
                }
            }
            cards[layout]?.let { views -> WidgetPreview(layout, views) }
            Spacer(Modifier.height(4.dp))
        }
    }
    SecondaryDestination(editing, "组件外观") { id ->
        val layout = installed[id] ?: return@SecondaryDestination
        val initial = remember(id) { widgetStyle(context, id) }
        var theme by rememberSaveable(id) { mutableIntStateOf(initial.theme) }
        var opacity by rememberSaveable(id) { mutableIntStateOf(initial.opacity) }
        var size by rememberSaveable(id) { mutableIntStateOf(initial.size) }
        val style = WidgetStyle(theme, opacity, size)
        val preview by produceState<RemoteViews?>(null, style, plan, inbox) {
            value = withContext(Dispatchers.IO) {
                var card: RemoteViews? = null
                renderWidgets(context, mapOf(id to layout), plan.widgetTimeline(), System.currentTimeMillis(),
                    LocalDate.now(campusZone), inbox, style) { _, views -> card = views }
                card
            }
        }
        SecondaryScreen(widgetName(layout), { editing = null }, 16.dp) {
            preview?.let { views -> WidgetPreview(layout, views) }
            SettingsSection("外观") {
                WindowDropdown(listOf("跟随系统", "浅色", "深色"), theme, "配色") { theme = it }
                WindowDropdown(listOf("不透明", "15%", "35%", "60%", "全透明"), opacity, "背景透明度") { opacity = it }
                WindowDropdown(listOf("小", "标准", "大"), size, "字号") { size = it }
            }
            HyperChip("保存", Modifier.fillMaxWidth(), ChipAction.Primary) {
                style.save(context, id)
                AgendaReceiver.enqueue(context)
                editing = null
            }
        }
    }
}

private fun widgetName(layout: Int) = when (layout) {
    R.layout.widget_next -> "下一项安排"
    R.layout.widget_today -> "今日安排"
    R.layout.widget_week -> "一周日程"
    R.layout.widget_tasks -> "近期待办"
    else -> "综合信息"
}

@Composable
private fun ColumnScope.WidgetPreview(layout: Int, views: RemoteViews) {
    val context = LocalContext.current
    val small = layout == R.layout.widget_next
    val large = layout == R.layout.widget_overview || layout == R.layout.widget_week
    AndroidView(factory = { FrameLayout(it) }, modifier = Modifier.align(Alignment.CenterHorizontally)
        .width(if (small) 154.dp else 340.dp).height(if (small) 154.dp else if (large) 310.dp else 145.dp),
        update = { host ->
            host.removeAllViews()
            host.addView(views.apply(context, host))
        })
}
