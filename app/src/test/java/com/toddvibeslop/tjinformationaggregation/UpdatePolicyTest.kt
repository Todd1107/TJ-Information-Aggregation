package com.toddvibeslop.tjinformationaggregation

import org.junit.Assert.*
import org.junit.Test

class UpdatePolicyTest {
    private val hour = 3_600_000L

    @Test fun firstLaunchAndClockRollbackCanCheck() {
        assertTrue(updateDue(hour, 0, false))
        assertTrue(updateDue(hour, hour * 2, true))
    }

    @Test fun successesWaitADay() {
        assertFalse(updateDue(hour * 25 - 1, hour, false))
        assertTrue(updateDue(hour * 25, hour, false))
    }

    @Test fun failureWaitsAnHour() {
        assertFalse(updateDue(hour * 2 - 1, hour, true))
        assertTrue(updateDue(hour * 2, hour, true))
    }
}
