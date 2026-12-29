package com.toddvibeslop.tjinformationaggregation

import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Test

class DockTest {
    @Test fun repeatedTapsCarryOnlyForwardMotionAndNeverOvershoot() {
        val resting = dockEasing(300f, 0f, 300)
        val moving = dockEasing(300f, 2000f, 300)
        assertEquals(resting.transform(.1f), dockEasing(300f, -2000f, 300).transform(.1f), .001f)
        assertEquals(.02f, moving.transform(.01f), .004f)
        for (distance in listOf(-1f, 1f, 3000f)) {
            val easing = dockEasing(distance, 8000f * distance, 320)
            val positions = (0..100).map { easing.transform(it / 100f) }
            assertEquals(0f, positions.first(), 0f)
            assertEquals(1f, positions.last(), 0f)
            org.junit.Assert.assertTrue(positions.zipWithNext().all { it.first <= it.second })
        }
    }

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
