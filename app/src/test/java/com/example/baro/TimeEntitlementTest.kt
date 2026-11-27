package com.example.baro

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeEntitlementTest {
    private val expiresAt = 1_800_000_000_000L

    @Test
    fun missingExpirationIsLocked() {
        assertFalse(AppPrefs.isTimeEntitlementActive(0L, expiresAt))
    }

    @Test
    fun expirationAtCurrentTimeIsLocked() {
        assertFalse(AppPrefs.isTimeEntitlementActive(expiresAt, expiresAt))
    }

    @Test
    fun pastExpirationIsLocked() {
        assertFalse(AppPrefs.isTimeEntitlementActive(expiresAt - 1L, expiresAt))
    }

    @Test
    fun entitlementIsActiveImmediatelyBeforeExpiration() {
        assertTrue(AppPrefs.isTimeEntitlementActive(expiresAt, expiresAt - 1L))
    }

    @Test
    fun entitlementIsLockedImmediatelyAfterExpiration() {
        assertFalse(AppPrefs.isTimeEntitlementActive(expiresAt, expiresAt + 1L))
    }
}
