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
    val cards by produceState<Map<Int, RemoteViews>>(emptyMap(), plan, inbox) {
        while (true) {
            value = withContext(Dispatchers.IO) {
                val result = mutableMapOf<Int, RemoteViews>()
                renderWidgets(context, widgetTypes.values.associateWith { it }, plan.timeline(),
                    System.currentTimeMillis(), LocalDate.now(campusZone), inbox) { layout, views -> result[layout] = views }
                result
            }
            kotlinx.coroutines.delay(60000)
        }
    }
    SecondaryScreen("桌面小组件", close) {
        Text("添加后可在桌面长按调整大小。点课程打开日程，点作业查看待交任务。",
            color = scheme.onSurfaceVariantSummary, style = fonts.body2)
        for ((provider, layout) in widgetTypes) {
            val small = layout == R.layout.widget_next
            val large = layout == R.layout.widget_overview
            val size = if (small) "2 × 2" else if (large) "4 × 4" else "4 × 2"
            val title = if (small) "下一节课" else if (large) "今日与作业" else "今日课程"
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
            cards[layout]?.let { views ->
                AndroidView(factory = { FrameLayout(it) }, modifier = Modifier.align(Alignment.CenterHorizontally)
                    .width(if (small) 154.dp else 340.dp).height(if (small) 154.dp else if (large) 310.dp else 145.dp),
                    update = { host ->
                        host.removeAllViews()
                        host.addView(views.apply(context, host))
                    })
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}
