package com.toddvibeslop.tjinformationaggregation

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.*
import android.content.res.Configuration
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import com.toddvibeslop.tjinformationaggregation.notices.assignmentCompleted
import com.toddvibeslop.tjinformationaggregation.notices.data.*
import kotlinx.coroutines.*
import java.time.*
import java.time.format.DateTimeFormatter

open class AgendaWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { AgendaReceiver.refresh(context) } finally { pending.finish() }
        }
    }
}
class NextWidget : AgendaWidget()
class TodayWidget : AgendaWidget()
class OverviewWidget : AgendaWidget()

internal val widgetTypes = mapOf(NextWidget::class.java to R.layout.widget_next, TodayWidget::class.java to R.layout.widget_today,
        OverviewWidget::class.java to R.layout.widget_overview)

internal fun widgetIds(context: Context, manager: AppWidgetManager) = buildMap {
    widgetTypes.forEach { (type, layout) ->
        manager.getAppWidgetIds(ComponentName(context, type)).forEach { put(it, layout) }
    }
}

internal suspend fun renderWidgets(context: Context, widgets: Map<Int, Int>, items: List<AgendaItem>, now: Long, today: LocalDate,
                                   preview: ((Int, RemoteViews) -> Unit)? = null) {
    val manager = AppWidgetManager.getInstance(context)
    val app = context.packageName
    val next = items.firstOrNull { it.start > now }
    val daily = items.filter { it.date == today }
    val tasks = if (R.layout.widget_overview !in widgets.values) emptyList() else runCatching {
        CanvasCredentialStore(context).load()?.accountKey?.let { account ->
            NoticesDatabase.get(context).noticeDao().listAssignments(CANVAS_SOURCE_ID, account)
                .filter { !assignmentCompleted(it, now) && (it.dueAtEpochMs ?: Long.MAX_VALUE) > now }
                .sortedBy { it.dueAtEpochMs ?: Long.MAX_VALUE }
        }.orEmpty()
    }.getOrDefault(emptyList())
    val openTasks = PendingIntent.getActivity(context, 52,
        Intent(context, MainActivity::class.java).setAction("juji.tasks").putExtra("channel", "deadline")
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    for ((id, layout) in widgets) {
        val options = if (preview == null) manager.getAppWidgetOptions(id) else android.os.Bundle.EMPTY
        val landscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val height = if (preview != null) (if (layout == R.layout.widget_overview) 310 else 145) else options.getInt(if (landscape) AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 140)
        val overview = layout == R.layout.widget_overview
        val count = (((height - (if (overview) 38 else 30)) / (if (overview) 2 else 1) - 21) /
            (27 * context.resources.configuration.fontScale.coerceAtLeast(1f))).toInt().coerceIn(1, 9)
        val view = RemoteViews(app, layout)
        view.setOnClickPendingIntent(R.id.widget_root, scheduleIntent(context))
        view.removeAllViews(R.id.widget_classes)
        fun line(time: String, title: String, room: String, task: Boolean = false, urgent: Boolean = false) {
            val row = RemoteViews(app, R.layout.widget_line)
            row.setTextViewText(R.id.clock, time)
            row.setTextViewText(R.id.subject, title)
            row.setTextViewText(R.id.room, room)
            if (time.isEmpty()) row.setViewVisibility(R.id.clock, View.GONE)
            if (urgent) row.setTextColor(R.id.clock, 0xFFE05432.toInt())
            view.addView(if (task) R.id.widget_tasks else R.id.widget_classes, row)
        }
        val heading = if (layout == R.layout.widget_next) {
            val card = RemoteViews(app, R.layout.widget_feature)
            card.setTextViewText(R.id.subject, next?.entry?.title ?: "暂无课程")
            card.setTextViewText(R.id.room, next?.let { listOf(it.entry.time.take(5), it.entry.room).joinToString("  ") } ?: "打开日程")
            if (next != null && next.start-now < 86400000L) {
                card.setChronometerCountDown(R.id.remaining, true)
                card.setChronometer(R.id.remaining, SystemClock.elapsedRealtime() + next.start-System.currentTimeMillis(), "%s", true)
            } else card.setViewVisibility(R.id.remaining, View.GONE)
            view.addView(R.id.widget_classes, card)
            if (next == null || next.date == today) "下一节课" else "下一节 · ${next.date.monthValue}/${next.date.dayOfMonth}"
        } else {
            val visible = daily.filter { it.end > now }
            if (visible.isEmpty()) {
                line("", if (daily.isEmpty()) "今天没有课程" else "今日课程已结束", "")
                if (next != null && count >= 2) {
                    val day = if (next.date == today.plusDays(1)) "明天" else "${next.date.monthValue}/${next.date.dayOfMonth}"
                    line("$day ${next.entry.time.take(5)}", next.entry.title, next.entry.room)
                }
            }
            visible.take(count).forEach {
                line(if (it.start <= now) "进行中" else it.entry.time.take(5), it.entry.title, it.entry.room)
            }
            val countLabel = if (visible.isEmpty()) "" else "    还有 ${visible.size} 节"
            "今日课程  ·  ${today.monthValue} 月 ${today.dayOfMonth} 日$countLabel"
        }
        view.setTextViewText(R.id.widget_heading, heading)
        if (overview) {
            view.removeAllViews(R.id.widget_tasks)
            view.setTextViewText(R.id.widget_tasks_title, "待交作业  ·  ${tasks.size}")
            view.setOnClickPendingIntent(R.id.widget_tasks_title, openTasks)
            view.setOnClickPendingIntent(R.id.widget_tasks, openTasks)
            if (tasks.isEmpty()) line("", "暂无待交作业", "", task = true)
            tasks.take(count).forEach { task ->
                val due = task.dueAtEpochMs
                val date = due?.let { Instant.ofEpochMilli(it).atZone(campusZone) }
                val clock = if (task.submissionTypes == "date_only") "" else date?.format(DateTimeFormatter.ofPattern("HH:mm")).orEmpty()
                line(date?.format(DateTimeFormatter.ofPattern("M/d")) ?: "待定", task.title, clock,
                    task = true, urgent = due != null && due-now <= 86400000L)
            }
        }
        if (preview != null) preview(layout, view) else manager.updateAppWidget(id, view)
    }
}
