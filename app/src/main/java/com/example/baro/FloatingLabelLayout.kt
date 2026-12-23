package com.example.baro

import kotlin.math.ceil

/**
 * 플로팅 앱 아이콘 아래 라벨의 세로 배치 계산(순수 함수 — 단위 테스트 대상).
 *
 * - 기본 자리: buttonSize의 19%(기존 30%에서 축소). 실제 라벨 높이가 이보다 작으면 이 값을 쓴다.
 * - 최소 안전값: 실제 라벨 높이(글자 px × 1.15 + 위아래 패딩) + 아래 여백 + 간격.
 *   화면 밀도·시스템 글꼴 배율이 커서 라벨이 19%보다 커지면 아이콘과 겹치지 않게 이 값으로 늘린다.
 * - 상한: 최대 buttonSize의 40%. 글꼴 배율이 아주 커도 라벨이 버튼을 다 잡아먹지 않도록,
 *   상한을 넘으면 상한 안에 들어오게 라벨 글자 크기(px)를 줄인다.
 */
internal object FloatingLabelLayout {
    const val SPACE_RATIO = 0.19f
    const val MAX_SPACE_RATIO = 0.40f
    const val LINE_HEIGHT_FACTOR = 1.15f
    const val BOTTOM_RATIO = 0.04f
    const val PAD_V_RATIO = 0.01f
    const val GAP_RATIO = 0.015f

    data class Metrics(val textPx: Float, val spacePx: Int)

    /**
     * @param buttonSize 플로팅 버튼 한 변(px, 100~200)
     * @param desiredTextPx (buttonSize × 0.075)sp(7~14sp)를 기기 밀도·글꼴 배율로 px 환산한 값
     */
    fun metrics(buttonSize: Int, desiredTextPx: Float): Metrics {
        val padV = padV(buttonSize)
        val bottom = bottomMargin(buttonSize)
        val gap = (buttonSize * GAP_RATIO).toInt().coerceAtLeast(1)
        val baseSpace = (buttonSize * SPACE_RATIO).toInt()
        val maxSpace = (buttonSize * MAX_SPACE_RATIO).toInt()

        val maxTextPx = ((maxSpace - bottom - gap - padV * 2) / LINE_HEIGHT_FACTOR).coerceAtLeast(1f)
        val textPx = desiredTextPx.coerceAtMost(maxTextPx)
        val labelHeight = ceil(textPx * LINE_HEIGHT_FACTOR).toInt() + padV * 2
        val neededSpace = labelHeight + bottom + gap
        val space = neededSpace.coerceAtLeast(baseSpace).coerceAtMost(maxSpace)
        return Metrics(textPx = textPx, spacePx = space)
    }

    /** 라벨 아래 여백(px). */
    fun bottomMargin(buttonSize: Int): Int =
        (buttonSize * BOTTOM_RATIO).toInt().coerceAtLeast(2)

    /** 라벨 위아래 안쪽 여백(px). */
    fun padV(buttonSize: Int): Int =
        (buttonSize * PAD_V_RATIO).toInt().coerceAtLeast(1)
}
