package com.example.baro

/**
 * 1.2.25 (#28): 배터리를 아끼기 위해 24시간 동안 앱을 열지 않으면 기능이 자동 일시정지되며,
 * 사용자가 미사용 시 직접 끌 수 있는 수동 ON/OFF 토글을 지원하는 순수 정책.
 */
object DailyActivationPolicy {
    const val ACTIVATION_DURATION_MS: Long = 24L * 60L * 60L * 1000L

    fun isActive(lastOpenedAtMs: Long, nowMs: Long, manualEnabled: Boolean = true): Boolean {
        if (!manualEnabled) return false
        if (lastOpenedAtMs <= 0L) return false
        val elapsed = nowMs - lastOpenedAtMs
        return elapsed in 0L until ACTIVATION_DURATION_MS
    }

    fun remainingMillis(lastOpenedAtMs: Long, nowMs: Long, manualEnabled: Boolean = true): Long {
        if (!isActive(lastOpenedAtMs, nowMs, manualEnabled)) return 0L
        return (ACTIVATION_DURATION_MS - (nowMs - lastOpenedAtMs)).coerceAtLeast(0L)
    }

    fun remainingHours(lastOpenedAtMs: Long, nowMs: Long, manualEnabled: Boolean = true): Int {
        val rem = remainingMillis(lastOpenedAtMs, nowMs, manualEnabled)
        return (rem / (60L * 60L * 1000L)).toInt()
    }

    fun remainingMinutes(lastOpenedAtMs: Long, nowMs: Long, manualEnabled: Boolean = true): Int {
        val rem = remainingMillis(lastOpenedAtMs, nowMs, manualEnabled)
        return ((rem % (60L * 60L * 1000L)) / (60L * 1000L)).toInt()
    }
}
