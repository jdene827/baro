package com.example.baro

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper

object FlashlightHelper {
    @Volatile
    var isTorchOn = false
        private set

    private var registeredManager: CameraManager? = null
    private var torchCallback: CameraManager.TorchCallback? = null
    private var torchCameraId: String? = null

    /**
     * 후레시 상태를 시스템과 동기화한다. 다른 곳(빠른 설정 등)에서 후레시를 켜고 꺼도
     * isTorchOn 이 실제 상태를 따라가도록 TorchCallback 을 등록한다.
     */
    fun registerStateCallback(context: Context) {
        if (torchCallback != null) return
        val cameraManager = context.applicationContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return
        val callback = object : CameraManager.TorchCallback() {
            override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                if (torchCameraId == null) torchCameraId = cameraId
                if (cameraId == torchCameraId) isTorchOn = enabled
            }

            override fun onTorchModeUnavailable(cameraId: String) {
                if (cameraId == torchCameraId) isTorchOn = false
            }
        }
        try {
            cameraManager.registerTorchCallback(callback, Handler(Looper.getMainLooper()))
            registeredManager = cameraManager
            torchCallback = callback
        } catch (_: Exception) {
        }
    }

    fun unregisterStateCallback() {
        val callback = torchCallback ?: return
        try {
            registeredManager?.unregisterTorchCallback(callback)
        } catch (_: Exception) {
        }
        torchCallback = null
        registeredManager = null
    }

    private fun findTorchCameraId(cameraManager: CameraManager): String? {
        val ids = runCatching { cameraManager.cameraIdList.toList() }.getOrDefault(emptyList())
        val withFlash = ids.firstOrNull { id ->
            runCatching {
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }.getOrDefault(false)
        }
        return withFlash ?: ids.firstOrNull()
    }

    /**
     * setTorchMode 가 성공한 뒤에만 isTorchOn 을 바꾼다.
     * 실패하면 실제 상태(이전 값)를 유지하고 그 값을 돌려준다.
     */
    fun toggle(context: Context): Boolean {
        val cameraManager = context.applicationContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return isTorchOn
        val cameraId = findTorchCameraId(cameraManager) ?: return isTorchOn
        val targetState = !isTorchOn
        return try {
            cameraManager.setTorchMode(cameraId, targetState)
            torchCameraId = cameraId
            isTorchOn = targetState
            targetState
        } catch (e: Exception) {
            e.printStackTrace()
            isTorchOn
        }
    }
}
