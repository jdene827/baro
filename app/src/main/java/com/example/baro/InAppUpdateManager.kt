package com.example.baro

import android.app.Activity
import android.content.Context
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.UpdateAvailability

object InAppUpdateManager {

    private const val COOLDOWN_MILLIS = 24L * 60 * 60 * 1000 // 24 hours between flexible update prompts

    fun checkForFlexibleUpdate(
        activity: Activity,
        onUpdateAvailable: (AppUpdateInfo, AppUpdateManager) -> Unit
    ) {
        runCatching {
            val now = System.currentTimeMillis()
            val lastPrompt = AppPrefs.getLastUpdatePromptTime(activity)
            if (now - lastPrompt < COOLDOWN_MILLIS) {
                // Cooldown active, quiet skip
                return
            }

            val appUpdateManager = AppUpdateManagerFactory.create(activity)
            val appUpdateInfoTask = appUpdateManager.appUpdateInfo

            appUpdateInfoTask.addOnSuccessListener { appUpdateInfo ->
                runCatching {
                    if (appUpdateInfo.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE &&
                        appUpdateInfo.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE)
                    ) {
                        onUpdateAvailable(appUpdateInfo, appUpdateManager)
                    }
                }
            }.addOnFailureListener {
                // Quiet failure - do not show intrusive error popups or interrupt user
            }
        }
    }

    fun startFlexibleUpdate(
        activity: Activity,
        appUpdateInfo: AppUpdateInfo,
        appUpdateManager: AppUpdateManager,
        requestCode: Int = 1001
    ) {
        runCatching {
            AppPrefs.setLastUpdatePromptTime(activity, System.currentTimeMillis())
            appUpdateManager.startUpdateFlowForResult(
                appUpdateInfo,
                activity,
                AppUpdateOptions.defaultOptions(AppUpdateType.FLEXIBLE),
                requestCode
            )
        }
    }

    fun recordPromptDismissed(context: Context) {
        AppPrefs.setLastUpdatePromptTime(context, System.currentTimeMillis())
    }
}
