package com.toddvibeslop.tjinformationaggregation

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.util.TypedValue
import android.widget.RemoteViews
import java.time.LocalDate

internal data class WidgetStyle(val theme: Int = 0, val opacity: Int = 0, val size: Int = 1) {
    val scale get() = listOf(.88f, 1f, 1.14f)[size]
    fun isDark(context: Context) = when (theme) {
        1 -> false
        2 -> true
        else -> context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    }
    fun save(context: Context, id: Int) {
        stylePrefs(context).edit().putInt("$id", theme * 100 + opacity * 10 + size).apply()
    }
}

internal fun stylePrefs(context: Context) = context.getSharedPreferences("widget_style", Context.MODE_PRIVATE)
internal fun widgetStyle(context: Context, id: Int): WidgetStyle {
    val key = stylePrefs(context).getInt("$id", 1)
    return WidgetStyle(key / 100, key / 10 % 10, key % 10)
}

internal class WidgetInk(context: Context, val style: WidgetStyle) {
    val dark = style.isDark(context)
    val title = if (dark) 0xFFF4F4F6.toInt() else 0xFF171719.toInt()
    val muted = if (dark) 0xFFC5C5CB.toInt() else 0xFF56565C.toInt()
    val blue = if (dark) 0xFF90B9FF.toInt() else 0xFF2463BB.toInt()
    fun text(view: RemoteViews, id: Int, color: Int, size: Int) {
        view.setTextColor(id, color)
        view.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, size * style.scale)
    }
    fun paint(view: RemoteViews) {
        view.setInt(R.id.widget_square, "setColorFilter", if (dark) 0xFF1D1D20.toInt() else -1)
        view.setInt(R.id.widget_square, "setImageAlpha", listOf(255, 217, 166, 102, 0)[style.opacity])
        text(view, R.id.widget_heading, title, 13)
        text(view, R.id.widget_date, blue, 12)
    }
}

internal fun ScheduleDisplay.widgetTimeline(): List<AgendaItem> {
    val exams = examsByWeek.values.flatten().map { exam ->
        val start = exam.startsAt()
        val end = exam.endsAt()
        val date = start.toLocalDate()
        val entry = ScheduleEntry(exam.id, "考试 · ${exam.courseName}", "", exam.location,
            date.dayOfWeek.value, 1, 1, setOf(week(date)), "${start.toLocalTime()} – ${end.toLocalTime()}", exam.courseCode)
        AgendaItem(entry, date, start.atZone(campusZone).toInstant().toEpochMilli(),
            end.atZone(campusZone).toInstant().toEpochMilli())
    }
    return (timeline() + exams).sortedBy { it.start }
}

// Render the seven columns in one bounded bitmap, independent of launcher cell density.
internal fun weekGrid(items: List<AgendaItem>, today: LocalDate, ink: WidgetInk, ratio: Float): Bitmap {
    val width = 720
    val height = (width * ratio).toInt().coerceIn(420, 840)
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    val begin = minOf(480, items.minOfOrNull { it.entry.startMinute } ?: 480) / 60
    val finish = maxOf(20, ((items.maxOfOrNull { it.entry.endMinute } ?: 1200) + 59) / 60)
    val hour = (height - 56f) / (finish - begin)
    val column = (width - 46f) / 7
    paint.textSize = 20f * ink.style.scale
    for (h in begin..finish step 2) {
        val y = 42 + (h - begin) * hour
        paint.color = ink.muted
        canvas.drawText(h.toString(), 18f, y + 6, paint)
        paint.alpha = 40
        canvas.drawLine(44f, y, width.toFloat(), y, paint)
    }
    for (day in 1..7) {
        val left = 46 + (day - 1) * column
        paint.color = if (day == today.dayOfWeek.value) ink.blue else ink.title
        paint.textSize = 23f * ink.style.scale
        canvas.drawText("周" + "一二三四五六日"[day-1], left + column / 2, 26f, paint)
        val entries = items.filter { it.date.dayOfWeek.value == day }.map { it.entry }
        for (block in minuteBlocks(entries)) {
            val e = block.entry
            val start = 42 + (e.startMinute/60f - begin) * hour
            val end = 42 + (e.endMinute/60f - begin) * hour
            val cellWidth = column / block.lanes
            val x = left + block.lane * cellWidth
            val (light, dark) = paletteFor(e.colorSeed)
            paint.color = (if (ink.dark) dark else light).toInt()
            canvas.drawRoundRect(x + 2, start + 1, x + cellWidth - 2, maxOf(start + 5, end - 1), 9f, 9f, paint)
            paint.color = (if (ink.dark) light else dark).toInt()
            paint.textSize = minOf(21f * ink.style.scale, (cellWidth - 8)/2)
            if (paint.textSize < 10 || end - start < paint.textSize) continue
            val text = e.title
            val count = paint.breakText(text, true, cellWidth - 7, null)
            val lines = if (end - start > 2 * paint.textSize + 8 && count < text.length) 2 else 1
            val y = (start + end)/2 - (paint.ascent() + paint.descent())/2
            canvas.drawText(text.take(count), x + cellWidth/2, y - (lines-1)*paint.textSize*.55f, paint)
            if (lines == 2) {
                val tail = text.drop(count)
                canvas.drawText(tail.take(paint.breakText(tail, true, cellWidth - 7, null)),
                    x + cellWidth/2, y + paint.textSize*.55f, paint)
            }
        }
    }
    return bitmap
}
