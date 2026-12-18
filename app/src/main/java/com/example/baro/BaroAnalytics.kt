package com.example.baro

import android.content.Context
import com.google.firebase.analytics.FirebaseAnalytics

object BaroAnalytics {

    private var firebaseAnalytics: FirebaseAnalytics? = null

    private fun getTracker(context: Context): FirebaseAnalytics? {
        if (firebaseAnalytics == null) {
            runCatching {
                firebaseAnalytics = FirebaseAnalytics.getInstance(context.applicationContext)
            }
        }
        return firebaseAnalytics
    }

    /**
     * Firebase Analytics에는 이벤트 이름만 전송한다(익명 기능 사용 횟수).
     * 카운터 값, 볼륨·투명도·아이콘 크기 같은 상세 수치, 버튼 인덱스, 그룹 ID, 실행 앱 패키지명 등
     * 개인정보처리방침상 "기기 안에만 저장"으로 안내한 값은 파라미터로 보내지 않는다.
     */
    private fun logEvent(context: Context, eventName: String) {
        runCatching {
            getTracker(context)?.logEvent(eventName, null)
        }
    }

    fun logAppLaunch(context: Context) {
        // 사용자가 지정한 앱의 패키지명은 전송하지 않는다(설치 앱 목록 노출 우려 방지).
        logEvent(context, "app_launch")
    }

    fun logFlashlightToggle(context: Context) {
        logEvent(context, "flashlight_toggle")
    }

    fun logCounterUse(context: Context) {
        logEvent(context, "counter_use")
    }

    fun logStopwatchUse(context: Context) {
        logEvent(context, "stopwatch_use")
    }

    fun logVolumeControlUse(context: Context) {
        logEvent(context, "volume_control_use")
    }

    fun logTransparencyChange(context: Context) {
        logEvent(context, "transparency_change")
    }

    fun logIconSizeChange(context: Context) {
        logEvent(context, "icon_size_change")
    }

    fun logPositionLockToggle(context: Context) {
        logEvent(context, "position_lock_toggle")
    }

    fun logGroupToggle(context: Context) {
        logEvent(context, "group_toggle")
    }

    fun logSubButtonsVisibilityToggle(context: Context) {
        logEvent(context, "sub_buttons_visibility_toggle")
    }

    fun logAlignIcons(context: Context) {
        logEvent(context, "align_icons")
    }

    fun logGroupChange(context: Context) {
        logEvent(context, "group_change")
    }
}
