package com.example.baro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DailyActivationPolicyTest {

    private val base = 1_700_000_000_000L
    private val hour = 60L * 60L * 1000L
    private val minute = 60L * 1000L

    @Test
    fun notRecorded_isInactive() {
        assertFalse(DailyActivationPolicy.isActive(0L, base))
        assertEquals(0L, DailyActivationPolicy.remainingMillis(0L, base))
    }

    @Test
    fun justOpened_isActive() {
        assertTrue(DailyActivationPolicy.isActive(base, base))
        assertEquals(24 * hour, DailyActivationPolicy.remainingMillis(base, base))
    }

    @Test
    fun justBeforeExpiry_isActive() {
        val now = base + 23 * hour + 59 * minute
        assertTrue(DailyActivationPolicy.isActive(base, now))
        assertEquals(0, DailyActivationPolicy.remainingHours(base, now))
        assertEquals(1, DailyActivationPolicy.remainingMinutes(base, now))
    }

    @Test
    fun exactly24Hours_isInactive() {
        assertFalse(DailyActivationPolicy.isActive(base, base + 24 * hour))
        assertEquals(0L, DailyActivationPolicy.remainingMillis(base, base + 24 * hour))
    }

    @Test
    fun after25Hours_isInactive() {
        assertFalse(DailyActivationPolicy.isActive(base, base + 25 * hour))
    }

    @Test
    fun clockMovedBackward_isInactive() {
        assertFalse(DailyActivationPolicy.isActive(base, base - 1000L))
    }

    @Test
    fun remainingHoursAndMinutes_calculatedCorrectly() {
        val now = base + 3 * hour + 15 * minute
        assertEquals(20, DailyActivationPolicy.remainingHours(base, now))
        assertEquals(45, DailyActivationPolicy.remainingMinutes(base, now))
    }

    @Test
    fun manualDisabled_isInactiveEvenWhenRecentlyOpened() {
        assertFalse(DailyActivationPolicy.isActive(base, base, manualEnabled = false))
    }
}
