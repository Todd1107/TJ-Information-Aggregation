package com.toddvibeslop.tjinformationaggregation

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.*
import android.content.res.Configuration
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import com.toddvibeslop.tjinformationaggregation.notices.*
import com.toddvibeslop.tjinformationaggregation.notices.data.*
import kotlinx.coroutines.*
import java.time.*
import java.time.format.DateTimeFormatter

open class AgendaWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == AppWidgetManager.ACTION_APPWIDGET_DELETED) {
            val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
            stylePrefs(context).edit().remove("$id").apply()
        }
        if (intent.action == PINNED) confirmedPin = intent.getStringExtra("token")
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { AgendaReceiver.refresh(context) } finally { pending.finish() }
        }
    }
}
class NextWidget : AgendaWidget()
class TodayWidget : AgendaWidget()
class OverviewWidget : AgendaWidget()
class TasksWidget : AgendaWidget()
class WeekWidget : AgendaWidget()

internal val widgetTypes = mapOf(NextWidget::class.java to R.layout.widget_next, TodayWidget::class.java to R.layout.widget_today,
        TasksWidget::class.java to R.layout.widget_tasks, WeekWidget::class.java to R.layout.widget_week,
        OverviewWidget::class.java to R.layout.widget_overview)

internal fun widgetIds(context: Context, manager: AppWidgetManager) = buildMap {
    widgetTypes.forEach { (type, layout) ->
        manager.getAppWidgetIds(ComponentName(context, type)).forEach { put(it, layout) }
    }
}

internal fun widgetSlots(heightDp: Int, overview: Boolean, fontScale: Float): Int {
    val scale = fontScale.coerceAtLeast(1f)
    val area = (heightDp - if (overview) 32 else 20) / (if (overview) 2 else 1)
    return ((area - 22 * scale) / (12 + 33 * scale)).toInt().coerceIn(1, 9)
}

internal fun widgetCourses(items: List<AgendaItem>, today: LocalDate, now: Long): List<AgendaItem> {
    val first = items.firstOrNull { it.date >= today && it.end > now } ?: return emptyList()
    return items.filter { it.date == first.date && it.end > now }
}

private fun LocalDate.widgetDate() = "$monthValue/$dayOfMonth  周${"一二三四五六日"[dayOfWeek.value - 1]}"

internal fun widgetAccent(seed: String, dark: Boolean): Int {
    // Match the schedule hues, with a stronger tint for the four-dp stripe.
    val color = when (paletteFor(seed).first) {
        0xFFCCDEFFL -> 0xFF4786FA
        0xFFFFD7C0L -> 0xFFFF853E
        0xFFBAEDDFL -> 0xFF14B69A
        0xFFDECEFFL -> 0xFF9665ED
        0xFFE0EEAEL -> 0xFF81BA37
        0xFFFFCCDDL -> 0xFFEE6094
        0xFFFFE49CL -> 0xFFF6AB24
        0xFFFECACAL -> 0xFFFA6157
        else -> 0xFF24AFDA
    }
    if (!dark) return color.toInt()
    return (0xFF404040 + ((color and 0x00FCFCFC) shr 2) * 3).toInt()
}

internal suspend fun renderWidgets(context: Context, widgets: Map<Int, Int>, items: List<AgendaItem>, now: Long, today: LocalDate,
                                   board: Inbox? = null, styleOverride: WidgetStyle? = null, preview: ((Int, RemoteViews) -> Unit)? = null) {
    val manager = AppWidgetManager.getInstance(context)
    val app = context.packageName
    val next = items.firstOrNull { it.start > now }
    val daily = widgetCourses(items, today, now)
    val active = if (widgets.values.none { it == R.layout.widget_overview || it == R.layout.widget_tasks }) emptyList()
        else (board ?: readInbox(context)).tasks.filter { !it.task.inHistory(now) && it.task.review.isBlank() }
    val unread = if (R.layout.widget_overview in widgets.values) onePrefs(context).getString("account", null)?.let {
        NoticesDatabase.get(context).noticeDao().listNotices(ONE_SOURCE_ID, it).count { n -> !n.isRead }
    } else null
    val openNews = PendingIntent.getActivity(context, 53,
        Intent(context, MainActivity::class.java).setAction("juji.bulletins")
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    val openTasks = PendingIntent.getActivity(context, 52,
        Intent(context, MainActivity::class.java).setAction("juji.tasks").putExtra("channel", "deadline")
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    for ((id, layout) in widgets) {
        val options = if (preview == null) manager.getAppWidgetOptions(id) else android.os.Bundle.EMPTY
        val landscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val height = if (preview != null) when (layout) {
            R.layout.widget_overview, R.layout.widget_week -> 310
            R.layout.widget_next -> 154
            else -> 145
        } else options.getInt(if (landscape) AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 140)
        val width = if (preview != null) (if (layout == R.layout.widget_next) 154 else 340) else options.getInt(
            if (landscape) AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, height)
        val overview = layout == R.layout.widget_overview
        val todo = layout == R.layout.widget_tasks
        val ink = WidgetInk(context, styleOverride ?: if (preview == null) widgetStyle(context, id) else WidgetStyle())
        val dark = ink.dark
        val scale = context.resources.configuration.fontScale * ink.style.scale
        val count = widgetSlots(if (overview) height - 26 else height, overview, scale)
        val view = RemoteViews(app, layout)
        ink.paint(view)
        view.setOnClickPendingIntent(R.id.widget_root, if (todo) openTasks else scheduleIntent(context))
        if (layout != R.layout.widget_week) view.removeAllViews(R.id.widget_classes)
        fun line(time: String, end: String, title: String, detail: String, accent: Int, task: Boolean = false) {
            val row = RemoteViews(app, R.layout.widget_line)
            ink.text(row, R.id.clock, ink.title, 12)
            ink.text(row, R.id.end_clock, ink.muted, 11)
            ink.text(row, R.id.subject, ink.title, 14)
            ink.text(row, R.id.room, ink.muted, 11)
            row.setInt(R.id.widget_rail, "setColorFilter", accent)
            row.setInt(R.id.widget_tint, "setColorFilter", accent)
            row.setTextViewText(R.id.clock, time)
            row.setTextViewText(R.id.end_clock, end)
            row.setTextViewText(R.id.subject, title)
            row.setTextViewText(R.id.room, detail)
            if (time.isEmpty()) row.setViewVisibility(R.id.widget_clock, View.GONE)
            if (end.isEmpty()) row.setViewVisibility(R.id.end_clock, View.GONE)
            if (detail.isEmpty()) row.setViewVisibility(R.id.room, View.GONE)
            view.addView(if (task) R.id.widget_tasks else R.id.widget_classes, row)
        }
        val blue = ink.blue
        if (layout == R.layout.widget_week) {
            val monday = today.with(DayOfWeek.MONDAY)
            val week = items.filter { it.date >= monday && it.date < monday.plusDays(7) }
            val sunday = monday.plusDays(6)
            view.setTextViewText(R.id.widget_heading, "本周 · ${week.size} 项")
            view.setTextViewText(R.id.widget_date, "${monday.monthValue}/${monday.dayOfMonth} – ${sunday.monthValue}/${sunday.dayOfMonth}")
            val ratio = (height - 42f) / (width - 24).coerceAtLeast(1)
            view.setImageViewBitmap(R.id.week_grid, weekGrid(week, today, ink, ratio))
            view.setContentDescription(R.id.week_grid, week.joinToString("，") { it.date.widgetDate() + it.entry.title + it.entry.time })
        } else if (layout == R.layout.widget_next) {
            val card = RemoteViews(app, R.layout.widget_feature)
            ink.text(card, R.id.subject, ink.title, 17)
            ink.text(card, R.id.room, ink.muted, 12)
            ink.text(card, R.id.clock, ink.muted, 12)
            ink.text(card, R.id.remaining, ink.blue, 14)
            val entry = next?.entry
            val compact = minOf(height, width) < 122 * scale
            view.setTextViewText(R.id.widget_heading, "下一项")
            view.setTextViewText(R.id.widget_date, (next?.date ?: today).widgetDate())
            card.setInt(R.id.widget_rail, "setColorFilter", entry?.let { widgetAccent(it.colorSeed, dark) } ?: blue)
            card.setTextViewText(R.id.subject, entry?.title ?: "暂无安排")
            card.setTextViewText(R.id.room, entry?.room ?: "打开日程")
            if (entry?.room?.isBlank() == true) card.setViewVisibility(R.id.room, View.GONE)
            card.setTextViewText(R.id.clock, entry?.time.orEmpty())
            if (entry == null) card.setViewVisibility(R.id.clock, View.GONE)
            if (!compact && next != null && next.start - now < 86400000L) {
                card.setViewVisibility(R.id.remaining, View.VISIBLE)
                card.setChronometerCountDown(R.id.remaining, true)
                card.setChronometer(R.id.remaining, SystemClock.elapsedRealtime() + next.start - System.currentTimeMillis(), "%s", true)
            } else card.setViewVisibility(R.id.remaining, View.GONE)
            view.addView(R.id.widget_classes, card)
        } else if (!todo) {
            val day = daily.firstOrNull()?.date ?: today
            val prefix = when (day) {
                today -> "今日"
                today.plusDays(1) -> "明日"
                else -> "下次"
            }
            val heading = "安排"
            val total = if (daily.size > count) "  ·  共 ${daily.size} 项" else ""
            view.setTextViewText(R.id.widget_heading, prefix + heading + total)
            view.setTextViewText(R.id.widget_date, day.widgetDate())
            if (daily.isEmpty()) line("", "", "暂无安排", "", blue)
            daily.take(count).forEach { item ->
                val entry = item.entry
                val detail = if (item.start <= now) listOf("进行中", entry.room).filter { it.isNotBlank() }.joinToString(" · ")
                    else entry.room
                line(entry.time.substringBefore(" – "), entry.time.substringAfter(" – "), entry.title, detail,
                    widgetAccent(entry.colorSeed, dark))
            }
        }
        if (overview || todo) {
            val tasks = if (todo) active else active.filter { it.task.kind == HOMEWORK }
            if (overview) {
                view.removeAllViews(R.id.widget_tasks)
                ink.text(view, R.id.widget_tasks_title, ink.title, 13)
                view.setTextViewText(R.id.widget_tasks_title, "待交作业  ·  ${tasks.size}")
                view.setOnClickPendingIntent(R.id.widget_tasks_title, openTasks)
                view.setOnClickPendingIntent(R.id.widget_tasks, openTasks)
                ink.text(view, R.id.widget_bulletins, ink.blue, 12)
                view.setTextViewText(R.id.widget_bulletins, "教务公告  ·  " + (unread?.let { "$it 条未读" } ?: "未连接"))
                view.setOnClickPendingIntent(R.id.widget_bulletins, openNews)
            } else {
                view.setTextViewText(R.id.widget_heading, "近期待办  ·  ${tasks.size}")
                view.setTextViewText(R.id.widget_date, today.widgetDate())
            }
            if (tasks.isEmpty()) line("", "", if (todo) "暂无待办" else "暂无待交作业", "", blue, task = overview)
            tasks.take(count).forEach { task ->
                val due = task.task.epoch
                val date = due?.let { Instant.ofEpochMilli(it).atZone(campusZone) }
                val precise = task.task.time != null
                val clock = if (precise) date?.format(DateTimeFormatter.ofPattern("HH:mm")).orEmpty() else ""
                val urgent = !task.task.event && precise && due != null && due - now <= 86400000L
                val accent = if (urgent) 0xFFF26852.toInt() else widgetAccent(task.task.id, dark)
                val detail = if (task.task.event) listOf(task.task.kind, task.task.place).filter { it.isNotBlank() }.joinToString(" · ")
                    else (if (urgent) "即将截止 · " else "") + task.course.ifBlank { task.sources }
                line(date?.format(DateTimeFormatter.ofPattern("M/d")) ?: "待定", clock,
                    task.task.title, detail, accent, task = overview)
            }
        }
        if (preview != null) preview(layout, view) else manager.updateAppWidget(id, view)
    }
}
