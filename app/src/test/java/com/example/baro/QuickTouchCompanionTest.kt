package com.example.baro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
    @Suppress("UNCHECKED_CAST")
    fun englishCompanionCardNamesTheAppRemoteKeyAndVoiceTouchNotQuickTouch() {
        val en = Strings::class.java.getDeclaredField("en").apply { isAccessible = true }
            .get(Strings) as Map<String, String>
        val title = en.getValue("companion_quick_touch_title")
        val open = en.getValue("companion_quick_touch_open")

        assertTrue(title.contains("RemoteKey & VoiceTouch"))
        assertTrue(open.contains("RemoteKey & VoiceTouch"))
        assertFalse(title.contains("QuickTouch"))
        assertFalse(open.contains("QuickTouch"))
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
