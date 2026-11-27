package com.example.baro

import android.content.Context
import android.os.Bundle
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

    private fun logEvent(context: Context, eventName: String, params: Bundle? = null) {
        runCatching {
            getTracker(context)?.logEvent(eventName, params)
        }
    }

    fun logAppLaunch(context: Context, packageName: String) {
        val bundle = Bundle().apply {
            putString("target_package", packageName)
        }
        logEvent(context, "app_launch", bundle)
    }

    fun logFlashlightToggle(context: Context, isOn: Boolean) {
        val bundle = Bundle().apply {
            putString("state", if (isOn) "on" else "off")
        }
        logEvent(context, "flashlight_toggle", bundle)
    }

    fun logCounterUse(context: Context, actionType: String, currentValue: Int) {
        val bundle = Bundle().apply {
            putString("action_type", actionType)
            putInt("counter_value", currentValue)
        }
        logEvent(context, "counter_use", bundle)
    }

    fun logStopwatchUse(context: Context, actionType: String) {
        val bundle = Bundle().apply {
            putString("action_type", actionType)
        }
        logEvent(context, "stopwatch_use", bundle)
    }

    fun logVolumeControlUse(context: Context, volumePercent: Int) {
        val bundle = Bundle().apply {
            putInt("volume_percent", volumePercent)
        }
        logEvent(context, "volume_control_use", bundle)
    }

    fun logTransparencyChange(context: Context, alphaPercent: Int) {
        val bundle = Bundle().apply {
            putInt("alpha_percent", alphaPercent)
        }
        logEvent(context, "transparency_change", bundle)
    }

    fun logIconSizeChange(context: Context, sizePx: Int) {
        val bundle = Bundle().apply {
            putInt("size_px", sizePx)
        }
        logEvent(context, "icon_size_change", bundle)
    }

    fun logPositionLockToggle(context: Context, isLocked: Boolean) {
        val bundle = Bundle().apply {
            putString("state", if (isLocked) "locked" else "unlocked")
        }
        logEvent(context, "position_lock_toggle", bundle)
    }

    fun logGroupToggle(context: Context, isEnabled: Boolean) {
        val bundle = Bundle().apply {
            putString("state", if (isEnabled) "enabled" else "disabled")
        }
        logEvent(context, "group_toggle", bundle)
    }

    fun logSubButtonsVisibilityToggle(context: Context, isVisible: Boolean) {
        val bundle = Bundle().apply {
            putString("state", if (isVisible) "visible" else "hidden")
        }
        logEvent(context, "sub_buttons_visibility_toggle", bundle)
    }

    fun logAlignIcons(context: Context) {
        logEvent(context, "align_icons")
    }

    fun logGroupChange(context: Context, buttonIndex: Int, groupId: Int) {
        val bundle = Bundle().apply {
            putInt("button_index", buttonIndex)
            putInt("group_id", groupId)
        }
        logEvent(context, "group_change", bundle)
    }
}
