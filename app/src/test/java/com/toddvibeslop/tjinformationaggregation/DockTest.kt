package com.toddvibeslop.tjinformationaggregation

import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Test

class DockTest {
    @Test fun mapsCentersToPages() {
        listOf(.125f, .375f, .625f, .875f).forEachIndexed { i, fraction ->
            assertEquals(i.toFloat(), dockPosition(fraction), .001f)
        }
    }

    @Test fun followsFingerAndClampsPastEdges() {
        assertEquals(0f, dockPosition(-.1f), .001f)
        assertEquals(1.5f, dockPosition(.5f), .001f)
        assertEquals(3f, dockPosition(1.1f), .001f)
        assertEquals(1, dockPosition(.499f).roundToInt())
        assertEquals(2, dockPosition(.501f).roundToInt())
    }
}
