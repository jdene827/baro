package com.example.baro

import org.junit.Assert.assertEquals
import org.junit.Test

class QuickTouchCompanionTest {
    @Test
    fun quickTouchCandidatesPreferTheReleasePackageAndFallBackToTheSideBySideTestPackage() {
        assertEquals(
            listOf("com.jdene.riderremote", "com.jdene.riderremote.test"),
            quickTouchPackageCandidates(),
        )
    }

    @Test
    fun quickTouchStoreUrlsPointToTheQuickTouchPackage() {
        assertEquals("com.jdene.riderremote", QUICK_TOUCH_PACKAGE)
        assertEquals("market://details?id=com.jdene.riderremote", QUICK_TOUCH_MARKET_URL)
        assertEquals(
            "https://play.google.com/store/apps/details?id=com.jdene.riderremote",
            QUICK_TOUCH_PLAY_STORE_URL,
        )
    }
}
