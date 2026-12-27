package com.toddvibeslop.tjinformationaggregation

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.Toast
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

@Composable
internal fun WidgetPage(plan: ScheduleDisplay, close: () -> Unit) {
    val context = LocalContext.current
    val manager = remember { AppWidgetManager.getInstance(context) }
    val cards by produceState<Map<Int, RemoteViews>>(emptyMap(), plan) {
        while (true) {
            value = withContext(Dispatchers.IO) {
                val result = mutableMapOf<Int, RemoteViews>()
                renderWidgets(context, widgetTypes.values.associateWith { it }, plan.timeline(),
                    System.currentTimeMillis(), LocalDate.now(campusZone)) { layout, views -> result[layout] = views }
                result
            }
            kotlinx.coroutines.delay(60000)
        }
    }
    SecondaryScreen("桌面小组件", close) {
        Text("可在桌面长按调整大小。若无法直接添加，请在桌面小组件列表中查找「聚·济」。",
            color = scheme.onSurfaceVariantSummary, style = fonts.body2)
        for ((provider, layout) in widgetTypes) {
            val small = layout == R.layout.widget_next
            val large = layout == R.layout.widget_overview
            val size = if (small) "2 × 2" else if (large) "4 × 4" else "4 × 2"
            val title = if (small) "下一节课" else if (large) "今日与作业" else "今日课程"
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("$title  ·  $size", Modifier.weight(1f), color = scheme.onSurface, style = fonts.body1)
                HyperChip("添加", action = ChipAction.Primary) {
                    val accepted = runCatching {
                        manager.isRequestPinAppWidgetSupported && manager.requestPinAppWidget(ComponentName(context, provider), null, null)
                    }.getOrDefault(false)
                    if (!accepted) Toast.makeText(context, "请从桌面小组件列表添加", Toast.LENGTH_LONG).show()
                }
            }
            cards[layout]?.let { views ->
                AndroidView(factory = { FrameLayout(it) }, modifier = Modifier.align(Alignment.CenterHorizontally)
                    .width(if (small) 154.dp else 340.dp).height(if (large) 310.dp else 145.dp),
                    update = { host ->
                        host.removeAllViews()
                        host.addView(views.apply(context, host))
                    })
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}
