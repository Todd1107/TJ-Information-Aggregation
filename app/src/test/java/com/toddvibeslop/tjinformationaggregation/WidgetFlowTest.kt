package com.toddvibeslop.tjinformationaggregation

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class WidgetFlowTest {
    private val today = LocalDate.of(2026, 12, 27)
    private fun item(day: Int, start: Long, end: Long): AgendaItem {
        val date = today.plusDays(day.toLong())
        val entry = ScheduleEntry("id", "课程", "", "", date.dayOfWeek.value, 1, 2, setOf(1), "08:00 – 09:35", "0")
        return AgendaItem(entry, date, start, end)
    }

    @Test fun oldInstanceIsNotConfirmation() {
        val ids = intArrayOf(9)
        assertEquals(PinResult.Waiting, pinResult(false, ids, ids, false))
        assertEquals(PinResult.Help, pinResult(false, ids, ids, true))
    }

    @Test fun callbackOrNewIdCanConfirmEvenAfterReturningFromLauncher() {
        assertEquals(PinResult.Added, pinResult(true, intArrayOf(), intArrayOf(), false))
        assertEquals(PinResult.Added, pinResult(false, intArrayOf(9), intArrayOf(10), true))
    }

    @Test fun permissionGuideOnlyForFirstInstall() {
        assertTrue(needsFirstGuide(false, 55, 55))
        assertFalse(needsFirstGuide(true, 55, 55))
        assertFalse(needsFirstGuide(false, 55, 77))
    }

    @Test fun widgetsShowOngoingAndFutureOnly() {
        val items = listOf(item(0,1,2), item(0,2,4), item(0,5,8), item(1,10,15))
        assertEquals(items.subList(1,3), widgetCourses(items, today, 2))
        assertTrue(widgetCourses(items, today, 15).isEmpty())
    }

    @Test fun emptyDayOnlyShowsNextAvailableDay() {
        val items = listOf(item(0,1,2), item(2,5,6), item(2,7,8), item(3,9,10))
        assertEquals(items.subList(1,3), widgetCourses(items, today, 3))
    }

    @Test fun sizeAndFontScaleBoundVisibleRows() {
        assertEquals(2, widgetSlots(145, false, 1f))
        assertEquals(2, widgetSlots(310, true, 1f))
        assertEquals(1, widgetSlots(100, false, 1.6f))
        assertTrue(widgetSlots(320, false, 1f) > widgetSlots(320, false, 1.4f))
    }

    @Test fun courseAccentsFollowTheSchedulePalette() {
        assertEquals(widgetAccent("0", false), widgetAccent("Math", false))
        assertNotEquals(widgetAccent("0", false), widgetAccent("0", true))
        assertEquals(9, (0..8).map { widgetAccent(it.toString(), false) }.distinct().size)
    }
}
