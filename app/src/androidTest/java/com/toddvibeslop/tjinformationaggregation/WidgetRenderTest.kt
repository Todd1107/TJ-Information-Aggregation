package com.toddvibeslop.tjinformationaggregation

import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import com.toddvibeslop.tjinformationaggregation.notices.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class WidgetRenderTest {
    @Test fun allWidgetsInflateInBothThemes() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val day = LocalDate.of(2026, 9, 14)
        val plan = calendarScheduleDisplay(day).adjusted(listOf(
            personal(day).copy(title = "练习", startTime = "10:00", endTime = "11:00"),
            personal(day).copy(title = "讨论", startTime = "10:10", endTime = "11:00")
        ))
        val inbox = Inbox(listOf(TaskRow(Todo(title = "复习", kind = HOMEWORK))))
        val now = day.atTime(9, 0).atZone(campusZone).toInstant().toEpochMilli()
        for (theme in 1..2) {
            val rendered = mutableSetOf<Int>()
            renderWidgets(context, widgetTypes.values.associateWith { it }, plan.widgetTimeline(), now,
                day, inbox, WidgetStyle(theme, 2, theme)) { layout, views ->
                instrumentation.runOnMainSync {
                    val card = views.apply(context, FrameLayout(context))
                    assertEquals(166, card.findViewById<ImageView>(R.id.widget_square).imageAlpha)
                    assertTrue(card.findViewById<TextView>(R.id.widget_heading).text.isNotBlank())
                    if (layout == R.layout.widget_week) {
                        assertTrue(card.findViewById<ImageView>(R.id.week_grid).contentDescription.contains("讨论"))
                    }
                    if (layout == R.layout.widget_tasks) assertEquals("复习", card.findViewById<TextView>(R.id.subject).text)
                }
                rendered += layout
            }
            assertEquals(5, rendered.size)
        }
    }
}
