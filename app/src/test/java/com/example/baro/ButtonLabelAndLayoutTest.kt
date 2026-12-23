package com.example.baro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ButtonLabelAndLayoutTest {
    @Test
    fun appButtonsAndSupportedActionButtonsSupportCustomLabel() {
        assertTrue(AppPrefs.supportsButtonLabel("com.kakao.talk"))
        listOf(
            "ACTION_FLASHLIGHT",
            "ACTION_SYSTEM_PANEL",
            "ACTION_WIFI",
            "ACTION_BLUETOOTH",
            "ACTION_GPS",
            "ACTION_RINGER",
            "ACTION_DATA",
            "ACTION_DARK_MODE",
            "ACTION_VOICE_TOGGLE",
        ).forEach { assertTrue(it, AppPrefs.supportsButtonLabel(it)) }
    }

    @Test
    fun voiceToggleTargetPrefersTestPackageInTestBuildAndReleasePackageOtherwise() {
        assertEquals(
            listOf("com.jdene.riderremote.test", "com.jdene.riderremote"),
            FloatingOverlayService.voiceToggleTargetPackages(isTestBuild = true),
        )
        assertEquals(
            listOf("com.jdene.riderremote", "com.jdene.riderremote.test"),
            FloatingOverlayService.voiceToggleTargetPackages(isTestBuild = false),
        )
        assertEquals("com.jdene.riderremote.ACTION_TOGGLE_VOICE", FloatingOverlayService.ACTION_TOGGLE_VOICE)
    }

    @Test
    fun counterStopwatchAndVolumeStayWithoutLabels() {
        listOf("ACTION_COUNTER", "ACTION_STOPWATCH", "ACTION_VOLUME").forEach {
            assertFalse(it, AppPrefs.supportsButtonLabel(it))
        }
        assertFalse(AppPrefs.supportsButtonLabel(null))
        assertFalse(AppPrefs.supportsButtonLabel(""))
    }

    @Test
    fun blankLabelsBecomeNull() {
        assertNull(AppPrefs.sanitizeButtonLabel(null))
        assertNull(AppPrefs.sanitizeButtonLabel(""))
        assertNull(AppPrefs.sanitizeButtonLabel("   "))
    }

    @Test
    fun labelIsTrimmedAndCappedAtMaxLength() {
        assertEquals("카톡", AppPrefs.sanitizeButtonLabel("  카톡 "))
        assertEquals(12, AppPrefs.MAX_BUTTON_LABEL_LENGTH)
        assertEquals("123456789012", AppPrefs.sanitizeButtonLabel("1234567890123456"))
        assertEquals("가나다라마바사아자차카타", AppPrefs.sanitizeButtonLabel("가나다라마바사아자차카타파하"))
    }

    @Test
    fun baseSpaceIsNineteenPercentWhenLabelIsSmall() {
        // buttonSize 120, 밀도 1배·글꼴 1배: 9sp = 9px → 라벨 높이가 19% 안에 들어온다.
        val metrics = FloatingLabelLayout.metrics(buttonSize = 120, desiredTextPx = 9f)
        assertEquals(9f, metrics.textPx, 0.001f)
        assertEquals((120 * 0.19f).toInt(), metrics.spacePx)
        assertTrue(metrics.spacePx in 21..24)
    }

    @Test
    fun spaceGrowsWithLargeFontSoLabelNeverOverlapsIcon() {
        // 같은 120px 버튼에서 글자가 커진 경우(9sp → 15px): 19%(22px)로는 부족하므로 라벨 높이를 따른다.
        val metrics = FloatingLabelLayout.metrics(buttonSize = 120, desiredTextPx = 15f)
        val labelHeight = kotlin.math.ceil(15f * FloatingLabelLayout.LINE_HEIGHT_FACTOR).toInt() +
            FloatingLabelLayout.padV(120) * 2
        val needed = labelHeight + FloatingLabelLayout.bottomMargin(120) +
            (120 * FloatingLabelLayout.GAP_RATIO).toInt().coerceAtLeast(1)
        assertEquals(needed, metrics.spacePx)
        assertTrue("19%보다 커야 한다", metrics.spacePx > (120 * FloatingLabelLayout.SPACE_RATIO).toInt())
        assertTrue("라벨 높이만큼 자리를 확보해야 겹치지 않는다", metrics.spacePx >= labelHeight + FloatingLabelLayout.bottomMargin(120))
        assertEquals("글자 크기는 줄이지 않는다", 15f, metrics.textPx, 0.001f)
    }

    @Test
    fun spaceIsCappedAndTextShrinksAtExtremeFontScale() {
        // 120px 버튼, 2배 글꼴·고밀도(9sp → 63px): 상한(40%)을 넘지 않게 글자 크기를 줄인다.
        val metrics = FloatingLabelLayout.metrics(buttonSize = 120, desiredTextPx = 63f)
        val maxSpace = (120 * FloatingLabelLayout.MAX_SPACE_RATIO).toInt()
        assertEquals(maxSpace, metrics.spacePx)
        assertTrue(metrics.textPx < 63f)
        assertTrue("글자 크기는 최소 1px 이상", metrics.textPx >= 1f)
    }

    @Test
    fun biggerButtonKeepsProportionalSpace() {
        val metrics = FloatingLabelLayout.metrics(buttonSize = 200, desiredTextPx = 14f)
        // 200px, 14px 글자: 라벨 높이 ≈ 17 + 패딩 4 + 여백 8 + 간격 3 = 32 < 19%(38)
        assertEquals((200 * 0.19f).toInt(), metrics.spacePx)
    }
}
