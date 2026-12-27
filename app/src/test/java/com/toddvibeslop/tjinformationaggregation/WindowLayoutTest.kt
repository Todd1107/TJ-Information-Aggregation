package com.toddvibeslop.tjinformationaggregation

import org.junit.Assert.assertEquals
import org.junit.Test

class WindowLayoutTest {
    @Test fun tabletUsesAvailableSpaceIncludingSplitWindows() {
        assertEquals(WindowLayout.Expanded, WindowLayout.from(1164f, 777f))
        assertEquals(WindowLayout.Medium, WindowLayout.from(777f, 1164f))
        assertEquals(WindowLayout.Compact, WindowLayout.from(580f, 777f))
        assertEquals(WindowLayout.Compact, WindowLayout.from(1024f, 420f))
        assertEquals(WindowLayout.Compact, WindowLayout.from(390f, 850f))
    }

    @Test fun separateIntervalsRetainFullColumnWidth() {
        fun entry(first: Int, last: Int) = ScheduleEntry("$first", "", "", "", 1, first, last, emptySet(), "", "")
        val blocks = dayBlocks(listOf(entry(1, 2), entry(4, 6), entry(5, 7), entry(9, 10)))
        assertEquals(listOf(1, 2, 2, 1), blocks.map { it.lanes })
    }

    @Test fun sourceStripStopsAtToolbarAndReturnsWithTitle() {
        assertEquals(68, pinnedSourceOffset(68, 0))
        assertEquals(30, pinnedSourceOffset(68, 38))
        assertEquals(0, pinnedSourceOffset(68, 68))
        assertEquals(0, pinnedSourceOffset(68, 3000))
        assertEquals(0, pinnedSourceOffset(0, 3000))
        assertEquals(68, pinnedSourceOffset(68, -6))
    }
}
