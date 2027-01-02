package com.example.baro

import android.app.BroadcastOptions
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Typeface
import android.bluetooth.BluetoothAdapter
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.SystemClock
import android.location.LocationManager
import android.net.NetworkCapabilities
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.net.ConnectivityManager
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.net.wifi.WifiManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.toColorInt
import androidx.core.view.isVisible
import androidx.core.net.toUri
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import androidx.core.widget.TextViewCompat
import kotlin.math.abs
import kotlin.math.roundToLong

// --- C안: Deep Navy x Violet Gradient x Mint Accent (플로팅 오버레이용) ---
private val C_BG = 0xFF0B1026.toInt()
private val C_SURFACE = 0xFF141B38.toInt()
private val C_SURFACE_ELEVATED = 0xFF1B2447.toInt()
private val C_BORDER = 0xFF2A3563.toInt()
private val C_VIOLET = 0xFF6D5CFF.toInt()
private val C_VIOLET_DEEP = 0xFF4C3FD9.toInt()
private val C_MINT = 0xFF3AEEB0.toInt()
private val C_TEXT = 0xFFF2F4FF.toInt()
private val C_TEXT_MUTED = 0xFF9BA4C7.toInt()
private val C_TEXT_DIM = 0xFF5E6A92.toInt()

class FloatingOverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private val floatingViews = mutableListOf<View>()
    private var mainButtonView: View? = null
    private var popupMenuView: View? = null
    private var guideOverlayView: AlignmentGuideView? = null
    private var isPopupMenuShowing = false
    private val lastCounterTapTimeMap = mutableMapOf<Int, Long>()

    private val popupDismissHandler = Handler(Looper.getMainLooper())
    private val popupDismissRunnable = Runnable { dismissPopupMenu() }

    private data class StopwatchState(
        var accumulatedMs: Long = 0L,
        var startedAtRealtimeMs: Long = 0L,
        var isRunning: Boolean = false,
    ) {
        fun elapsedMs(nowRealtimeMs: Long): Long {
            val runningPart = if (isRunning) (nowRealtimeMs - startedAtRealtimeMs).coerceAtLeast(0L) else 0L
            return accumulatedMs + runningPart
        }
    }

    // 스탑워치 상태는 버튼 뷰가 아니라 서비스가 슬롯(index)별로 보관한다.
    // recreateFloatingButtons()로 뷰를 다시 만들어도 경과 시간이 이어지게 하기 위해서다.
    private val stopwatchHandler = Handler(Looper.getMainLooper())
    private val stopwatchStates = mutableMapOf<Int, StopwatchState>()
    private val stopwatchTickers = mutableMapOf<Int, Runnable>()
    private val stopwatchTextViews = mutableMapOf<Int, TextView>()

    private fun formatStopwatch(elapsedMs: Long): String {
        val totalSeconds = elapsedMs.coerceAtLeast(0L) / 1000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return String.format(java.util.Locale.getDefault(), "%02d:%02d", minutes, seconds)
    }

    private fun cancelStopwatchTicker(index: Int) {
        stopwatchTickers.remove(index)?.let { stopwatchHandler.removeCallbacks(it) }
    }

    private fun cancelAllStopwatchTickers() {
        stopwatchHandler.removeCallbacksAndMessages(null)
        stopwatchTickers.clear()
    }

    private fun scheduleStopwatchTicker(index: Int) {
        cancelStopwatchTicker(index)
        val state = stopwatchStates[index] ?: return
        if (!state.isRunning) return
        if (stopwatchTextViews[index] == null) return
        val ticker = object : Runnable {
            override fun run() {
                val current = stopwatchStates[index]
                if (current == null || !current.isRunning) {
                    stopwatchTickers.remove(index)
                    return
                }
                val elapsed = current.elapsedMs(SystemClock.elapsedRealtime())
                stopwatchTextViews[index]?.text = formatStopwatch(elapsed)
                // 다음 초 경계에 맞춰 갱신한다(초기화 오차 누적 방지).
                val delayMs = (1000L - (elapsed % 1000L)).coerceIn(50L, 1000L)
                stopwatchHandler.postDelayed(this, delayMs)
            }
        }
        stopwatchTickers[index] = ticker
        stopwatchHandler.post(ticker)
    }

    class AlignmentGuideView(context: Context) : View(context) {
        private val paint = Paint().apply {
            color = C_MINT
            strokeWidth = 3f
            style = Paint.Style.STROKE
            pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f)
            isAntiAlias = true
        }

        private var xGuides = listOf<Float>()
        private var yGuides = listOf<Float>()

        fun setGuides(xList: List<Float>, yList: List<Float>) {
            xGuides = xList
            yGuides = yList
            visibility = if (xList.isNotEmpty() || yList.isNotEmpty()) VISIBLE else GONE
            invalidate()
        }

        fun clearGuides() {
            xGuides = emptyList()
            yGuides = emptyList()
            visibility = GONE
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            for (gx in xGuides) {
                canvas.drawLine(gx, 0f, gx, height.toFloat(), paint)
            }
            for (gy in yGuides) {
                canvas.drawLine(0f, gy, width.toFloat(), gy, paint)
            }
        }
    }

    companion object {
        @Suppress("StaticFieldLeak")
        @Volatile
        private var instance: FloatingOverlayService? = null

        fun isRunning(): Boolean = instance != null

        const val ACTION_UPDATE_SIZE = "com.example.baro.ACTION_UPDATE_SIZE"
        const val ACTION_UPDATE_BUTTONS = "com.example.baro.ACTION_UPDATE_BUTTONS"
        const val ACTION_UPDATE_SETTINGS = "com.example.baro.ACTION_UPDATE_SETTINGS"

        /** 리모콘 스위치 앱의 보이스 터치 마스터 스위치 토글 브로드캐스트(리모콘 스위치 `VoiceToggleReceiver`가 수신). */
        const val ACTION_TOGGLE_VOICE = "com.jdene.riderremote.ACTION_TOGGLE_VOICE"
        const val VOICE_TOGGLE_PACKAGE = "com.jdene.riderremote"
        const val VOICE_TOGGLE_TEST_PACKAGE = "com.jdene.riderremote.test"

        /**
         * 보이스 터치 토글 브로드캐스트를 보낼 대상 패키지 우선순위.
         *  - 테스트 빌드(`BuildConfig.DEBUG` / `app.baro.test`): 나란히 설치한 테스트용 리모콘 스위치(`.test`) 우선
         *  - 일반 릴리즈 빌드: 정식 리모콘 스위치(`com.jdene.riderremote`) 우선
         * 앞의 패키지가 없으면 뒤의 패키지로 보내고, 둘 다 없으면 설치 안내 토스트를 띄운다.
         */
        fun voiceToggleTargetPackages(isTestBuild: Boolean): List<String> =
            if (isTestBuild) {
                listOf(VOICE_TOGGLE_TEST_PACKAGE, VOICE_TOGGLE_PACKAGE)
            } else {
                listOf(VOICE_TOGGLE_PACKAGE, VOICE_TOGGLE_TEST_PACKAGE)
            }

        private const val TAG_FLOATING_LABEL = "floating_label"
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        startForegroundService()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        FlashlightHelper.registerStateCallback(this)
        initGuideOverlay()
        createFloatingButtons()
    }

    private fun initGuideOverlay() {
        if (guideOverlayView == null) {
            val view = AlignmentGuideView(this)
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                else
                    @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = 0
                y = 0
            }
            guideOverlayView = view
            try {
                windowManager.addView(view, params)
            } catch (_: Exception) {}
        }
    }

    private fun removeGuideOverlay() {
        guideOverlayView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {}
        }
        guideOverlayView = null
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_UPDATE_SIZE -> updateAllButtonSizes()
            ACTION_UPDATE_BUTTONS -> recreateFloatingButtons()
            ACTION_UPDATE_SETTINGS -> refreshSettingsInPlace()
        }
        return START_STICKY
    }

    private fun removeAllButtons() {
        dismissPopupMenu()
        dismissSystemPanelPopup()
        guideOverlayView?.clearGuides()
        // 뷰가 사라지기 전에 기존 스탑워치 타이머 콜백을 확실히 정리한다.
        // 스탑워치 상태(경과 시간)는 남겨 두어 버튼 재생성 시 그대로 이어진다.
        cancelAllStopwatchTickers()
        stopwatchTextViews.clear()
        mainButtonView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {}
        }
        mainButtonView = null

        for (view in floatingViews) {
            try {
                windowManager.removeView(view)
            } catch (_: Exception) {}
        }
        floatingViews.clear()
    }

    private fun recreateFloatingButtons() {
        removeAllButtons()
        createFloatingButtons()
    }

    /**
     * 버튼을 다시 만들지 않고 설정 변경(투명도·그룹 색·표시 여부)만 바로 반영한다.
     * 돌아가는 스탑워치·카운터 상태를 유지하기 위해 recreate 대신 사용한다.
     */
    private fun refreshSettingsInPlace() {
        for (view in floatingViews) {
            val container = view as? FrameLayout ?: continue
            val index = container.tag as? Int ?: continue
            val strokeColor = getBorderColorForGroup(AppPrefs.getButtonGroup(this, index))
            (container.background as? GradientDrawable)?.setStroke(4, strokeColor)
        }
        applySubButtonsVisibility()
        applyTransparency()
    }

    private fun getOverlayTextSize(buttonSize: Int, pkg: String?): Float = when (pkg) {
        "ACTION_STOPWATCH" -> (buttonSize * 0.09f).coerceIn(7f, 18f)
        "ACTION_COUNTER" -> (buttonSize * 0.12f).coerceIn(6f, 20f)
        "ACTION_VOLUME" -> (buttonSize * 0.11f).coerceIn(6f, 20f)
        else -> (buttonSize * 0.22f).coerceIn(10f, 32f)
    }

    /** 플로팅 앱 아이콘 아래에 붙는 라벨(앱 이름/직접 지정)의 글자 크기(sp). */
    private fun getFloatingLabelTextSize(buttonSize: Int): Float =
        (buttonSize * 0.075f).coerceIn(7f, 14f)

    /**
     * 현재 버튼 크기에서 라벨의 실제 글자 크기(px)와 아이콘 아래 자리(px)를 계산한다.
     * 기기 밀도·글꼴 배율을 반영해 라벨이 아이콘과 겹치지 않는 최소 자리를 잡는다(FloatingLabelLayout 참고).
     */
    private fun getFloatingLabelMetrics(buttonSize: Int): FloatingLabelLayout.Metrics {
        val desiredTextPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            getFloatingLabelTextSize(buttonSize),
            resources.displayMetrics,
        )
        return FloatingLabelLayout.metrics(buttonSize, desiredTextPx)
    }

    /** 기능(ACTION_*) 버튼 라벨이 비어 있을 때 보여 줄 짧은 기본 이름의 문자열 키. */
    private fun actionDefaultLabelKey(pkg: String): String? = when (pkg) {
        "ACTION_FLASHLIGHT" -> "floating_label_flashlight"
        "ACTION_SYSTEM_PANEL" -> "floating_label_system_panel"
        "ACTION_WIFI" -> "floating_label_wifi"
        "ACTION_BLUETOOTH" -> "floating_label_bluetooth"
        "ACTION_DATA" -> "floating_label_data"
        "ACTION_GPS" -> "floating_label_gps"
        "ACTION_RINGER" -> "floating_label_ringer"
        "ACTION_DARK_MODE" -> "floating_label_dark_mode"
        "ACTION_VOICE_TOGGLE" -> "floating_label_voice_toggle"
        else -> null
    }

    private fun actionDefaultLabel(pkg: String, lang: String): String? =
        actionDefaultLabelKey(pkg)?.let { Strings.get(this, it, lang) }

    /**
     * 플로팅 버튼 라벨 우선순위:
     *  1) 사용자가 직접 지정한 라벨
     *  2) 기능(ACTION_*) 버튼이면 기능 기본 이름(지원 대상만)
     *  3) 앱 버튼이면 앱 이름(applicationLabel)
     *  4) 없으면 null → 라벨 숨김(기존 상태 유지)
     */
    private fun resolveFloatingLabel(index: Int, pkg: String?): String? {
        if (pkg.isNullOrEmpty()) return null
        if (pkg.startsWith("ACTION_") && !AppPrefs.supportsButtonLabel(pkg)) return null
        val custom = AppPrefs.getButtonLabel(this, index)?.trim()
        if (!custom.isNullOrEmpty()) return custom
        if (pkg.startsWith("ACTION_")) {
            return actionDefaultLabel(pkg, AppPrefs.getLanguage(this))
        }
        return runCatching {
            val appInfo = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(appInfo).toString().trim()
        }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    private fun actionLabel(pkg: String, lang: String): String = when (pkg) {
        "ACTION_FLASHLIGHT" -> Strings.get(this, "flashlight", lang)
        "ACTION_COUNTER" -> Strings.get(this, "counter", lang)
        "ACTION_STOPWATCH" -> Strings.get(this, "stopwatch", lang)
        "ACTION_VOLUME" -> Strings.get(this, "volume_control", lang)
        "ACTION_WIFI" -> Strings.get(this, "wifi_toggle", lang)
        "ACTION_BLUETOOTH" -> Strings.get(this, "bluetooth_toggle", lang)
        "ACTION_DATA" -> Strings.get(this, "data_toggle", lang)
        "ACTION_GPS" -> Strings.get(this, "gps_toggle", lang)
        "ACTION_RINGER" -> Strings.get(this, "ringer_toggle", lang)
        "ACTION_DARK_MODE" -> Strings.get(this, "dark_mode_toggle", lang)
        "ACTION_SYSTEM_PANEL" -> Strings.get(this, "system_panel", lang)
        "ACTION_VOICE_TOGGLE" -> Strings.get(this, "voice_toggle", lang)
        else -> pkg
    }

    private fun getScreenSize(): Pair<Int, Int> {
        val displayMetrics = resources.displayMetrics
        return Pair(displayMetrics.widthPixels, displayMetrics.heightPixels)
    }

    private fun getBorderColorForGroup(groupId: Int): Int {
        return when (groupId) {
            1 -> "#EF4444".toColorInt()
            2 -> "#FFD700".toColorInt()
            3 -> "#3B82F6".toColorInt()
            else -> "#EF4444".toColorInt()
        }
    }

    private fun updateAlignmentGuides(currentView: View, params: WindowManager.LayoutParams, buttonSize: Int) {
        val allViews = mutableListOf<View>()
        mainButtonView?.let { if (it != currentView) allViews.add(it) }
        for (v in floatingViews) {
            if (v != currentView && v.isVisible) allViews.add(v)
        }

        if (allViews.isEmpty()) {
            guideOverlayView?.clearGuides()
            return
        }

        val snapThreshold = 12f
        val myCenterX = params.x + buttonSize / 2f
        val myCenterY = params.y + buttonSize / 2f
        val myLeft = params.x.toFloat()
        val myRight = params.x.toFloat() + buttonSize
        val myTop = params.y.toFloat()
        val myBottom = params.y.toFloat() + buttonSize

        val xGuides = mutableListOf<Float>()
        val yGuides = mutableListOf<Float>()

        for (other in allViews) {
            val op = other.layoutParams as? WindowManager.LayoutParams ?: continue
            val oCenterX = op.x + buttonSize / 2f
            val oCenterY = op.y + buttonSize / 2f
            val oLeft = op.x.toFloat()
            val oRight = op.x.toFloat() + buttonSize
            val oTop = op.y.toFloat()
            val oBottom = op.y.toFloat() + buttonSize

            if (abs(myCenterX - oCenterX) <= snapThreshold) {
                params.x = (oCenterX - buttonSize / 2f).toInt()
                xGuides.add(oCenterX)
            } else if (abs(myLeft - oLeft) <= snapThreshold) {
                params.x = oLeft.toInt()
                xGuides.add(oLeft)
            } else if (abs(myRight - oRight) <= snapThreshold) {
                params.x = (oRight - buttonSize).toInt()
                xGuides.add(oRight)
            }

            if (abs(myCenterY - oCenterY) <= snapThreshold) {
                params.y = (oCenterY - buttonSize / 2f).toInt()
                yGuides.add(oCenterY)
            } else if (abs(myTop - oTop) <= snapThreshold) {
                params.y = oTop.toInt()
                yGuides.add(oTop)
            } else if (abs(myBottom - oBottom) <= snapThreshold) {
                params.y = (oBottom - buttonSize).toInt()
                yGuides.add(oBottom)
            }
        }

        guideOverlayView?.setGuides(xGuides.distinct(), yGuides.distinct())
    }

    private fun ensureNoOverlap(params: WindowManager.LayoutParams, forcedButtonSize: Int? = null, currentView: View) {
        val buttonSize = forcedButtonSize ?: AppPrefs.getSize(this)
        val (screenWidth, screenHeight) = getScreenSize()
        val maxX = (screenWidth - buttonSize).coerceAtLeast(0)
        val maxY = (screenHeight - buttonSize - 200).coerceAtLeast(0)

        params.x = params.x.coerceIn(0, maxX)
        params.y = params.y.coerceIn(0, maxY)

        val allViews = mutableListOf<View>()
        mainButtonView?.let { if (it != currentView) allViews.add(it) }
        for (v in floatingViews) {
            if (v != currentView) allViews.add(v)
        }

        var adjusted = true
        var loopCount = 0
        while (adjusted && loopCount < 20) {
            adjusted = false
            loopCount++

            val myLeft = params.x
            val myRight = params.x + buttonSize
            val myTop = params.y
            val myBottom = params.y + buttonSize

            for (other in allViews) {
                val oParams = other.layoutParams as? WindowManager.LayoutParams ?: continue
                val oLeft = oParams.x
                val oRight = oParams.x + buttonSize
                val oTop = oParams.y
                val oBottom = oParams.y + buttonSize

                if (myLeft < oRight && myRight > oLeft && myTop < oBottom && myBottom > oTop) {
                    adjusted = true
                    val pushRight = oRight - myLeft
                    val pushLeft = myRight - oLeft
                    val pushBottom = oBottom - myTop
                    val pushTop = myBottom - oTop

                    val minPush = minOf(pushRight, pushLeft, pushBottom, pushTop)
                    when (minPush) {
                        pushRight -> params.x = oRight
                        pushLeft -> params.x = oLeft - buttonSize
                        pushBottom -> params.y = oBottom
                        pushTop -> params.y = oTop - buttonSize
                    }
                    params.x = params.x.coerceIn(0, maxX)
                    params.y = params.y.coerceIn(0, maxY)
                }
            }
        }
    }

    private fun resolveDropOverlapWithoutScattering(draggedViews: List<View>, forcedButtonSize: Int? = null) {
        val buttonSize = forcedButtonSize ?: AppPrefs.getSize(this)
        val (screenWidth, screenHeight) = getScreenSize()
        val maxX = (screenWidth - buttonSize).coerceAtLeast(0)
        val maxY = (screenHeight - buttonSize - 200).coerceAtLeast(0)

        val allContainers = mutableListOf<View>()
        mainButtonView?.let { allContainers.add(it) }
        allContainers.addAll(floatingViews)

        val stationaryViews = allContainers.filter { it !in draggedViews }

        val stationaryRects = stationaryViews.mapNotNull { v ->
            val p = v.layoutParams as? WindowManager.LayoutParams ?: return@mapNotNull null
            Rect(p.x, p.y, p.x + buttonSize, p.y + buttonSize)
        }

        fun isOverlappingStationary(testRect: Rect): Boolean {
            return stationaryRects.any { Rect.intersects(it, testRect) }
        }

        if (draggedViews.size == 1) {
            val v = draggedViews[0]
            val p = v.layoutParams as? WindowManager.LayoutParams ?: return
            val curX = p.x.coerceIn(0, maxX)
            val curY = p.y.coerceIn(0, maxY)

            var myRect = Rect(curX, curY, curX + buttonSize, curY + buttonSize)

            var loop = 0
            while (isOverlappingStationary(myRect) && loop < 15) {
                loop++
                val overlappingObstacles = stationaryRects.filter { Rect.intersects(it, myRect) }
                if (overlappingObstacles.isEmpty()) break

                var minShiftDist = Int.MAX_VALUE
                var bestX = myRect.left
                var bestY = myRect.top

                for (obs in overlappingObstacles) {
                    val candidates = listOf(
                        Pair(obs.right, myRect.top),
                        Pair(obs.left - buttonSize, myRect.top),
                        Pair(myRect.left, obs.bottom),
                        Pair(myRect.left, obs.top - buttonSize),
                    )

                    for ((tx, ty) in candidates) {
                        val cx = tx.coerceIn(0, maxX)
                        val cy = ty.coerceIn(0, maxY)
                        val testR = Rect(cx, cy, cx + buttonSize, cy + buttonSize)
                        if (!isOverlappingStationary(testR)) {
                            val distSq = (cx - curX) * (cx - curX) + (cy - curY) * (cy - curY)
                            if (distSq < minShiftDist) {
                                minShiftDist = distSq
                                bestX = cx
                                bestY = cy
                            }
                        }
                    }
                }

                if (minShiftDist < Int.MAX_VALUE) {
                    myRect = Rect(bestX, bestY, bestX + buttonSize, bestY + buttonSize)
                } else {
                    val fallbackX = (myRect.left + buttonSize).coerceIn(0, maxX)
                    myRect = Rect(fallbackX, myRect.top, fallbackX + buttonSize, myRect.top + buttonSize)
                }
            }

            p.x = myRect.left
            p.y = myRect.top
            try {
                windowManager.updateViewLayout(v, p)
            } catch (_: Exception) {}
        } else if (draggedViews.isNotEmpty()) {
            fun groupOverlaps(sx: Int, sy: Int): Boolean {
                return draggedViews.any { gv ->
                    val gp = gv.layoutParams as? WindowManager.LayoutParams ?: return@any false
                    val testR = Rect(
                        gp.x + sx,
                        gp.y + sy,
                        gp.x + sx + buttonSize,
                        gp.y + sy + buttonSize,
                    )
                    isOverlappingStationary(testR)
                }
            }

            var groupLoop = 0
            while (groupOverlaps(0, 0) && groupLoop < 15) {
                groupLoop++
                var minShiftDist = Int.MAX_VALUE
                var bestShiftX = 0
                var bestShiftY = 0

                for (gv in draggedViews) {
                    val gp = gv.layoutParams as? WindowManager.LayoutParams ?: continue
                    val myR = Rect(gp.x, gp.y, gp.x + buttonSize, gp.y + buttonSize)
                    val obsList = stationaryRects.filter { Rect.intersects(it, myR) }

                    for (obs in obsList) {
                        val candidateShifts = listOf(
                            Pair(obs.right - gp.x, 0),
                            Pair(obs.left - buttonSize - gp.x, 0),
                            Pair(0, obs.bottom - gp.y),
                            Pair(0, obs.top - buttonSize - gp.y),
                        )

                        for ((sx, sy) in candidateShifts) {
                            if (!groupOverlaps(sx, sy)) {
                                val d2 = sx * sx + sy * sy
                                if (d2 < minShiftDist) {
                                    minShiftDist = d2
                                    bestShiftX = sx
                                    bestShiftY = sy
                                }
                            }
                        }
                    }
                }

                if (minShiftDist < Int.MAX_VALUE) {
                    for (gv in draggedViews) {
                        val gp = gv.layoutParams as? WindowManager.LayoutParams ?: continue
                        gp.x = (gp.x + bestShiftX).coerceIn(0, maxX)
                        gp.y = (gp.y + bestShiftY).coerceIn(0, maxY)
                        try {
                            windowManager.updateViewLayout(gv, gp)
                        } catch (_: Exception) {}
                    }
                } else {
                    break
                }
            }
        }

        mainButtonView?.let {
            val p = it.layoutParams as? WindowManager.LayoutParams
            if (p != null) AppPrefs.setMainButtonPosition(this, p.x, p.y)
        }
        for (v in floatingViews) {
            val idx = v.tag as? Int ?: continue
            val p = v.layoutParams as? WindowManager.LayoutParams ?: continue
            AppPrefs.setPosition(this, idx, p.x, p.y)
        }
    }

    private fun resolveGroupOverlap(groupViews: List<View>, forcedButtonSize: Int? = null) {
        resolveDropOverlapWithoutScattering(draggedViews = groupViews, forcedButtonSize = forcedButtonSize)
    }

    private fun resolveAllOverlaps(priorityViews: List<View> = emptyList(), forcedButtonSize: Int? = null) {
        resolveDropOverlapWithoutScattering(draggedViews = priorityViews, forcedButtonSize = forcedButtonSize)
    }

    private fun alignAllIcons() {
        val buttonSize = AppPrefs.getSize(this)
        val (screenWidth, screenHeight) = getScreenSize()
        val maxX = (screenWidth - buttonSize).coerceAtLeast(0)
        val maxY = (screenHeight - buttonSize - 200).coerceAtLeast(0)

        val allContainers = mutableListOf<View>()
        mainButtonView?.let { allContainers.add(it) }
        for (v in floatingViews) {
            if (v.isVisible) {
                allContainers.add(v)
            }
        }

        if (allContainers.isEmpty()) return

        val isGroupingActive = AppPrefs.isGroupingEnabled(this)
        val sortedContainers = if (isGroupingActive) {
            allContainers.sortedBy { v ->
                val tag = v.tag
                if (tag == "MAIN_BUTTON") 1
                else {
                    val idx = tag as? Int ?: 0
                    AppPrefs.getButtonGroup(this, idx)
                }
            }
        } else {
            allContainers
        }

        val mainParams = mainButtonView?.layoutParams as? WindowManager.LayoutParams
        var startX = mainParams?.x ?: 40
        var startY = mainParams?.y ?: 100

        startX = startX.coerceIn(0, maxX)
        startY = startY.coerceIn(0, maxY)

        var currentY = startY
        for (container in sortedContainers) {
            val params = container.layoutParams as? WindowManager.LayoutParams ?: continue
            params.x = startX
            params.y = currentY.coerceIn(0, maxY)
            try {
                windowManager.updateViewLayout(container, params)
            } catch (_: Exception) {}
            currentY += buttonSize
        }

        resolveAllOverlaps(forcedButtonSize = buttonSize)
        val alignLang = AppPrefs.getLanguage(this)
        val alignMsg = if (isGroupingActive) Strings.get(this, "group_sorted_toast", alignLang) else Strings.get(this, "align_toast", alignLang)
        showToast(alignMsg)
    }

    private fun createMainFloatingButton(buttonSize: Int) {
        val (savedX, savedY) = AppPrefs.getMainButtonPosition(this, 40, 100)
        // C안 메인 플로팅 버튼: 바이올렛 그라데이션(#6D5CFF -> #4C3FD9) 둥근 사각 + 민트(#3AEEB0) 테두리
        val backgroundDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            gradientType = GradientDrawable.LINEAR_GRADIENT
            orientation = GradientDrawable.Orientation.TL_BR
            colors = intArrayOf(C_VIOLET, C_VIOLET_DEEP)
            cornerRadius = (buttonSize * 0.20f).coerceAtLeast(18f)
            setStroke(4, C_MINT)
        }

        val container = FrameLayout(this).apply {
            layoutParams = WindowManager.LayoutParams(
                buttonSize,
                buttonSize,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                else
                    @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = savedX
                y = savedY
            }
            background = backgroundDrawable
            clipToOutline = true
            setPadding(0, 0, 0, 0)
            tag = "MAIN_BUTTON"
            contentDescription = Strings.get(this@FloatingOverlayService, "app_menu_title", AppPrefs.getLanguage(this@FloatingOverlayService))
        }

        ensureNoOverlap(container.layoutParams as WindowManager.LayoutParams, buttonSize, container)

        val imageView = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ).apply {
                val imageMargin = (buttonSize * 0.08f).toInt()
                setMargins(imageMargin, imageMargin, imageMargin, imageMargin)
            }
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setImageResource(R.drawable.ic_launcher_foreground)
        }
        container.addView(imageView)

        var isDragging = false
        var startX = 0f
        var startY = 0f
        var initialX = 0
        var initialY = 0
        val initialPositions = mutableMapOf<View, Pair<Int, Int>>()

        @Suppress("ClickableViewAccessibility")
        container.setOnTouchListener { v, event ->
            val params = v.layoutParams as WindowManager.LayoutParams
            val currentButtonSize = AppPrefs.getSize(this)
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    startY = event.rawY
                    initialX = params.x
                    initialY = params.y
                    isDragging = false

                    val isGroupingActive = AppPrefs.isGroupingEnabled(this)
                    initialPositions.clear()
                    if (isGroupingActive) {
                        mainButtonView?.let {
                            val mp = it.layoutParams as WindowManager.LayoutParams
                            initialPositions[it] = Pair(mp.x, mp.y)
                        }
                        for (view in floatingViews) {
                            val idx = view.tag as? Int ?: continue
                            if (AppPrefs.getButtonGroup(this, idx) == 1) {
                                val p = view.layoutParams as WindowManager.LayoutParams
                                initialPositions[view] = Pair(p.x, p.y)
                            }
                        }
                    }
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - startX
                    val dy = event.rawY - startY
                    if (!isDragging && (abs(dx) > 10 || abs(dy) > 10)) {
                        isDragging = true
                    }
                    if (isDragging) {
                        if (!AppPrefs.isPositionLocked(this)) {
                            dismissPopupMenu()
                            val isGroupingActive = AppPrefs.isGroupingEnabled(this)
                            if (isGroupingActive && initialPositions.isNotEmpty()) {
                                val (minX, maxXCoord) = Pair(
                                    initialPositions.values.minOf { (x, _) -> x },
                                    initialPositions.values.maxOf { (x, _) -> x },
                                )
                                val (minY, maxYCoord) = Pair(
                                    initialPositions.values.minOf { (_, y) -> y },
                                    initialPositions.values.maxOf { (_, y) -> y },
                                )

                                val (screenWidth, screenHeight) = getScreenSize()
                                val screenMaxX = (screenWidth - currentButtonSize).coerceAtLeast(0)
                                val screenMaxY = (screenHeight - currentButtonSize - 200).coerceAtLeast(0)

                                var dxInt = dx.toInt()
                                var dyInt = dy.toInt()

                                if (minX + dxInt < 0) dxInt = -minX
                                if (maxXCoord + dxInt > screenMaxX) dxInt = screenMaxX - maxXCoord
                                if (minY + dyInt < 0) dyInt = -minY
                                if (maxYCoord + dyInt > screenMaxY) dyInt = screenMaxY - maxYCoord

                                for ((view, initPos) in initialPositions) {
                                    val p = view.layoutParams as WindowManager.LayoutParams
                                    p.x = initPos.first + dxInt
                                    p.y = initPos.second + dyInt
                                    windowManager.updateViewLayout(view, p)
                                }
                                updateAlignmentGuides(v, params, currentButtonSize)
                            } else {
                                val (screenWidth, screenHeight) = getScreenSize()
                                val maxX = (screenWidth - currentButtonSize).coerceAtLeast(0)
                                val maxY = (screenHeight - currentButtonSize - 200).coerceAtLeast(0)
                                params.x = (initialX + dx.toInt()).coerceIn(0, maxX)
                                params.y = (initialY + dy.toInt()).coerceIn(0, maxY)
                                updateAlignmentGuides(v, params, currentButtonSize)
                                windowManager.updateViewLayout(v, params)
                            }
                        }
                        true
                    } else {
                        false
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    guideOverlayView?.clearGuides()
                    if (isDragging) {
                        isDragging = false
                        if (!AppPrefs.isPositionLocked(this)) {
                            val groupViews = mutableListOf<View>()
                            mainButtonView?.let { groupViews.add(it) }
                            for (view in floatingViews) {
                                val idx = view.tag as? Int ?: continue
                                if (AppPrefs.getButtonGroup(this, idx) == 1) {
                                    groupViews.add(view)
                                }
                            }
                            resolveGroupOverlap(groupViews, currentButtonSize)
                        }
                        true
                    } else {
                        if (!AppPrefs.isDailyActivationActive(this)) {
                            val lang = AppPrefs.getLanguage(this)
                            showToast(Strings.get(this, "daily_activation_required_toast", lang))
                            runCatching {
                                val openIntent = Intent(this, MainActivity::class.java).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                }
                                startActivity(openIntent)
                            }
                            return@setOnTouchListener true
                        }
                        togglePopupMenu(currentButtonSize)
                        v.performClick()
                        false
                    }
                }
                else -> false
            }
        }

        mainButtonView = container
        windowManager.addView(container, container.layoutParams)
    }

    private fun togglePopupMenu(buttonSize: Int) {
        if (isPopupMenuShowing && popupMenuView != null) {
            dismissPopupMenu()
        } else {
            dismissSystemPanelPopup()
            showPopupMenu(buttonSize)
        }
    }

    private fun dismissPopupMenu() {
        popupDismissHandler.removeCallbacks(popupDismissRunnable)
        if (popupMenuView != null && isPopupMenuShowing) {
            try {
                windowManager.removeView(popupMenuView)
            } catch (_: Exception) {}
            popupMenuView = null
            isPopupMenuShowing = false
        }
    }

    private var systemPanelMenuView: View? = null
    private var lastNonZeroVolume = -1
    private val systemPanelDismissHandler = Handler(Looper.getMainLooper())
    private val systemPanelDismissRunnable = Runnable { dismissSystemPanelPopup() }
    private var isSystemPanelShowingFlag = false

    private var currentToast: Toast? = null

    private fun showToast(message: CharSequence) {
        currentToast?.cancel()
        val toast = Toast.makeText(this, message, Toast.LENGTH_SHORT).apply { show() }
        currentToast = toast
    }

    /** 이 빌드에서 보이스 터치 토글을 보낼 리모콘 스위치 패키지(설치된 것 중 우선순위가 가장 높은 것). */
    private fun resolveVoiceToggleTargetPackage(): String? {
        val isTestBuild = BuildConfig.DEBUG || BuildConfig.APPLICATION_ID == "app.baro.test"
        return voiceToggleTargetPackages(isTestBuild).firstOrNull { pkg ->
            runCatching { packageManager.getPackageInfo(pkg, 0) }.isSuccess
        }
    }

    /**
     * `ACTION_VOICE_TOGGLE` 버튼 탭: 리모콘 스위치 앱에 보이스 터치 마스터 스위치 토글을
     * 명시적 브로드캐스트(`Intent(ACTION_TOGGLE_VOICE).setPackage(대상 패키지)`)로 요청한다.
     * Android 14+ 에서는 `BroadcastOptions.setShareIdentityEnabled(true)`를 붙여 보내 리모콘 스위치가
     * `getSentFromPackage()`로 `바로`를 신뢰된 발신자로 확인할 수 있게 한다(API 33 이하는 기존 호출 유지).
     * 리모콘 스위치 앱이 설치돼 있지 않으면 안내 토스트만 띄운다.
     */
    private fun handleVoiceToggleTap() {
        val lang = AppPrefs.getLanguage(this)
        val target = resolveVoiceToggleTargetPackage()
        if (target == null) {
            showToast(Strings.get(this, "voice_toggle_not_installed_toast", lang))
            return
        }
        val intent = Intent(ACTION_TOGGLE_VOICE).apply { setPackage(target) }
        val sent = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                // Android 14+: 발신자 신원을 공유해야 수신 앱(리모콘 스위치)이 발신자를 신뢰된 호출자로 확인할 수 있다.
                val options = BroadcastOptions.makeBasic()
                    .setShareIdentityEnabled(true)
                    .toBundle()
                sendBroadcast(intent, null, options)
            } else {
                // Android 13 이하: 발신자 신원 공유 옵션 오버로드가 없어 기존 호출을 유지한다.
                sendBroadcast(intent)
            }
        }.isSuccess
        showToast(
            Strings.get(
                this,
                if (sent) "voice_toggle_requested_toast" else "voice_toggle_not_installed_toast",
                lang,
            )
        )
    }

    private fun resetSystemPanelDismissTimer() {
        systemPanelDismissHandler.removeCallbacks(systemPanelDismissRunnable)
        systemPanelDismissHandler.postDelayed(systemPanelDismissRunnable, 5000)
    }

    private fun getPanelItemOrder(): List<String> {
        // 사용자가 편집해 저장한 목록을 그대로 존중한다(체크 해제한 항목 포함).
        // 아직 저장한 적이 없거나 저장값이 손상돼 비어 있을 때만 기본 목록을 쓴다.
        return AppPrefs.getEffectivePanelItemOrder(this)
    }

    private fun savePanelItemOrder(order: List<String>) {
        AppPrefs.savePanelItemOrder(this, order)
    }

    private fun wifiStateOn(): Boolean? = runCatching {
        val cm = getSystemService(CONNECTIVITY_SERVICE) as? ConnectivityManager
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            true
        } else {
            val wm = applicationContext.getSystemService(WIFI_SERVICE) as? WifiManager
            @Suppress("DEPRECATION")
            wm?.isWifiEnabled
        }
    }.getOrNull()

    private fun hasBluetoothConnectPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED

    @Suppress("DEPRECATION")
    private fun bluetoothToggleLegacy(adapter: BluetoothAdapter): Boolean = try {
        if (adapter.isEnabled) adapter.disable() else adapter.enable()
    } catch (_: SecurityException) {
        false
    }

    private fun bluetoothStateOn(): Boolean? = runCatching {
        if (!hasBluetoothConnectPermission()) return@runCatching null
        @Suppress("DEPRECATION")
        BluetoothAdapter.getDefaultAdapter()?.isEnabled
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun mobileDataStateOn(): Boolean? = runCatching {
        val cm = getSystemService(CONNECTIVITY_SERVICE) as? ConnectivityManager
        cm?.allNetworks?.any { n ->
            val caps = cm.getNetworkCapabilities(n)
            caps != null &&
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
    }.getOrNull()

    private fun locationStateOn(): Boolean? = runCatching {
        val lm = getSystemService(LOCATION_SERVICE) as? LocationManager
        when {
            lm == null -> null
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> lm.isLocationEnabled
            else -> {
                @Suppress("DEPRECATION")
                ((@Suppress("DEPRECATION") lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) ||
                    (@Suppress("DEPRECATION") lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)))
            }
        }
    }.getOrNull()

    private fun ringerStateOn(): Boolean? = runCatching {
        (getSystemService(AUDIO_SERVICE) as? AudioManager)?.let {
            it.ringerMode != AudioManager.RINGER_MODE_NORMAL
        }
    }.getOrNull()

    private fun darkStateOn(): Boolean? = runCatching {
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    }.getOrNull()

    private fun showSystemPanelPopup(anchorView: View) {
        dismissSystemPanelPopup()

        val lang = AppPrefs.getLanguage(this)
        val density = resources.displayMetrics.density
        val popupWidth = (320 * density).toInt()

        val rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            minimumWidth = popupWidth
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 24 * density
                setStroke(2, C_BORDER)
                setColor(0xF70B1026.toInt())
            }
            setPadding(20, 16, 20, 16)
            @Suppress("ClickableViewAccessibility")
            setOnTouchListener { _, _ ->
                resetSystemPanelDismissTimer()
                false
            }
        }

        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        val titleText = TextView(this).apply {
            text = Strings.get(this@FloatingOverlayService, "system_panel", lang)
            setTextColor(C_TEXT)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val editButton = TextView(this).apply {
            text = Strings.get(this@FloatingOverlayService, "panel_edit", lang)
            setTextColor(C_TEXT)
            textSize = 11f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 10 * density
                setStroke(2, C_BORDER)
                setColor(C_SURFACE_ELEVATED)
            }
            setPadding((8 * density).toInt(), (4 * density).toInt(), (8 * density).toInt(), (4 * density).toInt())
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            setOnClickListener {
                dismissSystemPanelPopup()
                mainButtonView?.let { showPanelEditDialog(it) }
            }
        }
        titleRow.addView(titleText)
        titleRow.addView(editButton)
        rootLayout.addView(titleRow)

        val itemsList = mutableListOf<Pair<String, SystemItem>>()
        for (id in getPanelItemOrder()) {
            when (id) {
                "wifi" -> itemsList.add(
                    id to SystemItem(
                        iconRes = R.drawable.ic_qs_wifi,
                        offIconRes = R.drawable.ic_qs_wifi_off,
                        label = Strings.get(this@FloatingOverlayService, "tile_wifi", lang),
                        onColor = 0xFF2563EB.toInt(),
                        isOn = { wifiStateOn() },
                        onTap = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                runCatching {
                                    val intent = Intent(Settings.Panel.ACTION_WIFI).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                                    startActivity(intent)
                                }.onFailure {
                                    val intent = Intent(Settings.ACTION_WIFI_SETTINGS).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                                    startActivity(intent)
                                }
                            } else {
                                @Suppress("DEPRECATION")
                                val wifiManager = applicationContext.getSystemService(WIFI_SERVICE) as? WifiManager
                                if (wifiManager != null) {
                                    @Suppress("DEPRECATION")
                                    wifiManager.isWifiEnabled = !wifiManager.isWifiEnabled
                                }
                                showToast(Strings.get(this@FloatingOverlayService, "wifi_toggled_toast", lang))
                            }
                            dismissSystemPanelPopup()
                        },
                        onLongPress = {
                            val intent = Intent(Settings.ACTION_WIFI_SETTINGS).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                            startActivity(intent)
                            dismissSystemPanelPopup()
                        },
                    ),
                )
                "bluetooth" -> itemsList.add(
                    id to SystemItem(
                        iconRes = R.drawable.ic_qs_bluetooth,
                        offIconRes = R.drawable.ic_qs_bluetooth_off,
                        label = Strings.get(this@FloatingOverlayService, "tile_bluetooth", lang),
                        onColor = 0xFF0EA5E9.toInt(),
                        isOn = { bluetoothStateOn() },
                        onTap = {
                            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                                val ba = runCatching {
                                    @Suppress("DEPRECATION")
                                    BluetoothAdapter.getDefaultAdapter()
                                }.getOrNull()
                                val btGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                                    checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) ==
                                        android.content.pm.PackageManager.PERMISSION_GRANTED
                                val toggled = (ba != null && btGranted) && runCatching {
                                    bluetoothToggleLegacy(ba)
                                }.getOrDefault(false)
                                if (toggled) {
                                    showToast(Strings.get(this@FloatingOverlayService, "bluetooth_toggled_toast", lang))
                                } else {
                                    val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                                    startActivity(intent)
                                }
                            } else {
                                val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                                startActivity(intent)
                            }
                            dismissSystemPanelPopup()
                        },
                        onLongPress = {
                            val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                            startActivity(intent)
                            dismissSystemPanelPopup()
                        },
                    ),
                )
                "data" -> itemsList.add(
                    id to SystemItem(
                        iconRes = R.drawable.ic_qs_data,
                        offIconRes = R.drawable.ic_qs_data_off,
                        label = Strings.get(this@FloatingOverlayService, "tile_data", lang),
                        onColor = 0xFF16A34A.toInt(),
                        isOn = { mobileDataStateOn() },
                        onTap = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                runCatching {
                                    val intent = Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                                    startActivity(intent)
                                }.onFailure {
                                    val intent = Intent(Settings.ACTION_WIRELESS_SETTINGS).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                                    startActivity(intent)
                                }
                            } else {
                                val intent = Intent(Settings.ACTION_WIRELESS_SETTINGS).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                                startActivity(intent)
                            }
                            dismissSystemPanelPopup()
                        },
                        onLongPress = {
                            val intent = Intent(Settings.ACTION_WIRELESS_SETTINGS).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                            startActivity(intent)
                            dismissSystemPanelPopup()
                        },
                    ),
                )
                "gps" -> itemsList.add(
                    id to SystemItem(
                        iconRes = R.drawable.ic_qs_location,
                        offIconRes = R.drawable.ic_qs_location_off,
                        label = Strings.get(this@FloatingOverlayService, "tile_gps", lang),
                        onColor = 0xFFE11D48.toInt(),
                        isOn = { locationStateOn() },
                        onTap = {
                            val intent = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                            startActivity(intent)
                            dismissSystemPanelPopup()
                        },
                        onLongPress = {
                            val intent = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                            startActivity(intent)
                            dismissSystemPanelPopup()
                        },
                    ),
                )
                "ringer" -> itemsList.add(
                    id to SystemItem(
                        iconRes = R.drawable.ic_qs_ringer,
                        label = Strings.get(this@FloatingOverlayService, "tile_ringer", lang),
                        onColor = 0xFFF59E0B.toInt(),
                        isOn = { ringerStateOn() },
                        onTap = {
                            val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
                            val mannersOn = audioManager.ringerMode != AudioManager.RINGER_MODE_NORMAL
                            @Suppress("DEPRECATION")
                            audioManager.ringerMode = if (mannersOn) AudioManager.RINGER_MODE_NORMAL else AudioManager.RINGER_MODE_VIBRATE
                            showToast(
                                Strings.get(
                                    this@FloatingOverlayService,
                                    if (mannersOn) "manners_off_toast" else "manners_on_toast",
                                    lang,
                                ),
                            )
                        },
                        onLongPress = {
                            val intent = Intent(Settings.ACTION_SOUND_SETTINGS).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                            startActivity(intent)
                            dismissSystemPanelPopup()
                        },
                    ),
                )
                "dark" -> itemsList.add(
                    id to SystemItem(
                        iconRes = R.drawable.ic_qs_dark,
                        label = Strings.get(this@FloatingOverlayService, "tile_dark", lang),
                        onColor = 0xFF7C3AED.toInt(),
                        isOn = { darkStateOn() },
                        onTap = {
                            val intent = Intent(Settings.ACTION_DISPLAY_SETTINGS).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                            startActivity(intent)
                            dismissSystemPanelPopup()
                        },
                        onLongPress = {
                            val intent = Intent(Settings.ACTION_DISPLAY_SETTINGS).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                            startActivity(intent)
                            dismissSystemPanelPopup()
                        },
                    ),
                )
            }
        }

        val spacing = (8 * density).toInt()
        val tileWidth = (popupWidth - 56 - spacing * 4) / 3
        val tileHeight = (43 * density).toInt()
        val tileUpdates = mutableListOf<() -> Unit>()
        val tileViews = mutableMapOf<String, View>()

        for ((id, item) in itemsList) {
            val (iconRes, offIconRes, label, onColor, isOn, onTap, onLongPress) = item
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
            }

            val iconView = ImageView(this).apply {
                setImageResource(iconRes)
                val s = (15 * density).toInt()
                layoutParams = LinearLayout.LayoutParams(s, s)
            }
            tile.addView(iconView)

            val labelView = TextView(this).apply {
                text = label
                textSize = 10f
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(0, (5 * density).toInt(), 0, 0)
            }
            tile.addView(labelView)

            val update = {
                val state = runCatching { isOn() }.getOrNull()
                val onOrUnknown = state != false
                if (offIconRes != 0 && !onOrUnknown) {
                    iconView.setImageResource(offIconRes)
                } else {
                    iconView.setImageResource(iconRes)
                }
                // C안: ON 타일은 민트(#3AEEB0) + 딥 네이비 아이콘/글자, OFF 타일은 #1B2447 + 보조 텍스트
                tile.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 14 * density
                    if (state == true) {
                        setColor(C_MINT)
                    } else {
                        setColor(C_SURFACE_ELEVATED)
                        setStroke((1 * density).toInt().coerceAtLeast(1), C_BORDER)
                    }
                }
                iconView.setColorFilter(
                    when (state) {
                        true -> C_BG
                        null -> C_TEXT
                        else -> C_TEXT_MUTED
                    },
                )
                labelView.setTextColor(if (state == true) C_BG else C_TEXT_MUTED)
            }
            tileUpdates.add(update)
            update()

            tile.setOnClickListener {
                resetSystemPanelDismissTimer()
                onTap()
                tileUpdates.forEach { it() }
            }
            tile.setOnLongClickListener {
                resetSystemPanelDismissTimer()
                onLongPress()
                true
            }

            tileViews[id] = tile
        }

        val audioManagerForPanel = getSystemService(AUDIO_SERVICE) as AudioManager

        fun makeSliderRow(
            labelText: String,
            maxVal: Int,
            initVal: Int,
            accent: Int,
            enabled: Boolean,
            onUserChange: (Int) -> Unit,
            onClickDisabled: (() -> Unit)?,
            onLabelClick: (() -> Unit)? = null,
            labelActive: (() -> Boolean)? = null,
            labelActiveColor: Int = accent,
            pillIdleText: String = labelText,
        ): View {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    topMargin = 28
                }
            }
            val valueText = TextView(this).apply {
                @Suppress("SetTextI18n")
                text = "${(initVal * 100) / maxVal.coerceAtLeast(1)}%"
                setTextColor(C_TEXT)
                textSize = 10.5f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 10f
                    setStroke((1 * density).toInt().coerceAtLeast(1), C_BORDER)
                    setColor(C_SURFACE_ELEVATED)
                }
                setPadding(4, 2, 4, 2)
                layoutParams = LinearLayout.LayoutParams(
                    (44 * density).toInt(),
                    (28 * density).toInt(),
                ).apply {
                    leftMargin = 12
                }
            }
            val labelPill = TextView(this).apply {
                text = labelText
                setTextColor(C_TEXT)
                textSize = 11f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                height = (36 * density).toInt()
                width = (78 * density).toInt()
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(4, 2, 4, 2)
                layoutParams = LinearLayout.LayoutParams(
                    (78 * density).toInt(),
                    (36 * density).toInt(),
                ).apply {
                    rightMargin = 12
                }
            }
            fun refreshPill() {
                val active = labelActive?.invoke() ?: false
                labelPill.text = if (active) labelText else pillIdleText
                labelPill.setTextColor(if (active && labelActiveColor == C_MINT) C_BG else C_TEXT)
                labelPill.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 10f
                    if (active) {
                        setStroke(2, labelActiveColor)
                        setColor(labelActiveColor)
                    } else {
                        setStroke((1 * density).toInt().coerceAtLeast(1), C_BORDER)
                        setColor(C_SURFACE_ELEVATED)
                    }
                }
            }
            refreshPill()
            val seek = SeekBar(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                max = maxVal
                progress = initVal
                isEnabled = enabled
                alpha = if (enabled) 1.0f else 0.4f
                progressTintList = ColorStateList.valueOf(accent)
                progressBackgroundTintList = ColorStateList.valueOf(C_SURFACE_ELEVATED)
                thumbTintList = ColorStateList.valueOf(C_MINT)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, value: Int, fromUser: Boolean) {
                        if (fromUser) {
                            resetSystemPanelDismissTimer()
                            onUserChange(value)
                            @Suppress("SetTextI18n")
                            valueText.text = "${(value * 100) / maxVal.coerceAtLeast(1)}%"
                            refreshPill()
                        }
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) {
                        resetSystemPanelDismissTimer()
                    }
                    override fun onStopTrackingTouch(sb: SeekBar?) {
                        resetSystemPanelDismissTimer()
                    }
                })
            }
            if (onLabelClick != null) {
                labelPill.setOnClickListener {
                    resetSystemPanelDismissTimer()
                    onLabelClick()
                }
            }
            row.addView(labelPill)
            row.addView(seek)
            row.addView(valueText)
            if (onClickDisabled != null) {
                row.setOnClickListener { resetSystemPanelDismissTimer(); onClickDisabled() }
            }
            return row
        }

        var currentGrid: GridLayout? = null
        fun addTileToCurrentGrid(id: String) {
            val tile = tileViews[id] ?: return
            val grid = currentGrid ?: GridLayout(this).apply { columnCount = 3 }.also {
                currentGrid = it
                rootLayout.addView(it)
            }
            (tile.parent as? ViewGroup)?.removeView(tile)
            grid.addView(
                tile,
                GridLayout.LayoutParams().apply {
                    width = tileWidth
                    height = tileHeight
                    setMargins(spacing / 2, spacing / 2, spacing / 2, spacing / 2)
                },
            )
        }

        for (id in getPanelItemOrder()) {
            if (id == "volume") {
                currentGrid = null
                rootLayout.addView(
                    makeSliderRow(
                        labelText = Strings.get(this@FloatingOverlayService, "pill_muted", lang),
                        pillIdleText = Strings.get(this@FloatingOverlayService, "pill_volume", lang),
                        maxVal = audioManagerForPanel.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1),
                        initVal = audioManagerForPanel.getStreamVolume(AudioManager.STREAM_MUSIC),
                        accent = C_VIOLET,
                        enabled = true,
                        onUserChange = { value ->
                            if (value > 0) lastNonZeroVolume = value
                            runCatching {
                                audioManagerForPanel.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0)
                            }
                        },
                        onClickDisabled = null,
                        labelActive = {
                            audioManagerForPanel.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
                        },
                        labelActiveColor = 0xFFFF453A.toInt(),
                        onLabelClick = {
                            val cur = audioManagerForPanel.getStreamVolume(AudioManager.STREAM_MUSIC)
                            if (cur > 0) {
                                lastNonZeroVolume = cur
                                runCatching {
                                    audioManagerForPanel.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
                                }
                                showToast(Strings.get(this@FloatingOverlayService, "muted_toast", lang))
                            } else {
                                val restore = if (lastNonZeroVolume > 0) lastNonZeroVolume else (audioManagerForPanel.getStreamMaxVolume(AudioManager.STREAM_MUSIC) / 2).coerceAtLeast(1)
                                runCatching {
                                    audioManagerForPanel.setStreamVolume(AudioManager.STREAM_MUSIC, restore, 0)
                                }
                                showToast(Strings.get(this@FloatingOverlayService, "unmuted_toast", lang))
                            }
                            dismissSystemPanelPopup()
                            showSystemPanelPopup(anchorView)
                        },
                    ),
                )
            } else if (id == "brightness") {
                currentGrid = null
                val canWriteSettings = Settings.System.canWrite(this)
                val brightnessInit = runCatching {
                    Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
                }.getOrDefault(128)
                rootLayout.addView(
                    makeSliderRow(
                        labelText = Strings.get(this@FloatingOverlayService, "pill_auto_brightness", lang),
                        pillIdleText = Strings.get(this@FloatingOverlayService, "pill_brightness", lang),
                        maxVal = 255,
                        initVal = brightnessInit,
                        accent = C_VIOLET,
                        labelActiveColor = C_MINT,
                        enabled = canWriteSettings,
                        onUserChange = { value ->
                            runCatching {
                                Settings.System.putInt(
                                    contentResolver,
                                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
                                )
                                Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, value)
                            }
                        },
                        onClickDisabled = if (canWriteSettings) null else {
                            {
                                val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, "package:$packageName".toUri()).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                runCatching { startActivity(intent) }.onFailure {
                                    startActivity(
                                        Intent(Settings.ACTION_DISPLAY_SETTINGS).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        },
                                    )
                                }
                                dismissSystemPanelPopup()
                            }
                        },
                        labelActive = {
                            runCatching {
                                Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
                            }.getOrDefault(false)
                        },
                        onLabelClick = {
                            val autoOn = runCatching {
                                Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
                            }.getOrDefault(false)
                            runCatching {
                                Settings.System.putInt(
                                    contentResolver,
                                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                                    if (autoOn) Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                                    else Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC,
                                )
                                showToast(Strings.get(this@FloatingOverlayService, if (autoOn) "manual_brightness_toast" else "auto_brightness_toast", lang))
                            }.onFailure {
                                showToast(Strings.get(this@FloatingOverlayService, "write_settings_permission_toast", lang))
                            }
                            dismissSystemPanelPopup()
                            showSystemPanelPopup(anchorView)
                        },
                    ),
                )
            } else {
                addTileToCurrentGrid(id)
            }
        }

        val hintText = TextView(this).apply {
            text = Strings.get(this@FloatingOverlayService, "system_panel_hint", lang)
            setTextColor(C_TEXT_MUTED)
            textSize = 9f
            gravity = Gravity.CENTER
            setPadding(0, (8 * density).toInt(), 0, 0)
        }
        rootLayout.addView(hintText)

        rootLayout.measure(
            View.MeasureSpec.makeMeasureSpec(popupWidth, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        val popupHeight = rootLayout.measuredHeight.coerceAtLeast((60 * density).toInt())

        val anchorParams = anchorView.layoutParams as WindowManager.LayoutParams
        val (screenWidth, screenHeight) = getScreenSize()

        val clampedX = anchorParams.x.coerceIn(10, (screenWidth - popupWidth - 10).coerceAtLeast(10))
        val clampedY = if (anchorParams.y + AppPrefs.getSize(this) + 12 + popupHeight > screenHeight) {
            (anchorParams.y - popupHeight - 12).coerceAtLeast(10)
        } else {
            anchorParams.y + AppPrefs.getSize(this) + 12
        }

        val fullScreenContainer = FrameLayout(this).apply {
            layoutParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                else
                    @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = 0
                y = 0
            }
            @Suppress("ClickableViewAccessibility")
            setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_DOWN) {
                    val location = intArrayOf(0, 0)
                    rootLayout.getLocationOnScreen(location)
                    val rx = event.rawX
                    val ry = event.rawY
                    val left = location[0].toFloat()
                    val top = location[1].toFloat()
                    val right = left + popupWidth
                    val bottom = top + popupHeight

                    if (rx !in left..right || ry !in top..bottom) {
                        dismissSystemPanelPopup()
                        true
                    } else {
                        resetSystemPanelDismissTimer()
                        false
                    }
                } else {
                    false
                }
            }

            val containerParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                leftMargin = clampedX
                topMargin = clampedY
            }
            addView(rootLayout, containerParams)
        }

        systemPanelMenuView = fullScreenContainer
        isSystemPanelShowingFlag = true
        try {
            windowManager.addView(fullScreenContainer, fullScreenContainer.layoutParams)
            resetSystemPanelDismissTimer()
        } catch (_: Throwable) {
            systemPanelMenuView = null
            isSystemPanelShowingFlag = false
        }
    }

    private fun showPanelEditDialog(anchorView: View) {
        val lang = AppPrefs.getLanguage(this)
        val allItems = listOf(
            "wifi" to Strings.get(this, "tile_wifi", lang),
            "bluetooth" to Strings.get(this, "tile_bluetooth", lang),
            "data" to Strings.get(this, "tile_data", lang),
            "gps" to Strings.get(this, "tile_gps", lang),
            "ringer" to Strings.get(this, "tile_ringer", lang),
            "dark" to Strings.get(this, "tile_dark", lang),
            "volume" to Strings.get(this, "slider_volume_btn", lang),
            "brightness" to Strings.get(this, "slider_brightness_btn", lang),
        )
        val current = getPanelItemOrder()
        val indices = allItems.mapIndexed { i, (id, _) -> id to i }.toMap()
        val orderedSet = indices.keys
        val checked = allItems.map { (id, _) -> id in current }.toMutableList()

        // C안 딥 네이비 다이얼로그 테마(#141B38 카드 · 민트 체크/버튼)를 입힌다.
        val dialog = android.app.AlertDialog.Builder(android.view.ContextThemeWrapper(this, R.style.Theme_Baro_Dialog))
            .setTitle(Strings.get(this, "panel_edit_title", lang))
            .setMultiChoiceItems(
                allItems.map { (_, label) -> label }.toTypedArray(),
                checked.toBooleanArray(),
            ) { dialog, which, isChecked ->
                if (!isChecked && checked.count { it } <= 1) {
                    // 최소 1개 항목 유지: 마지막 항목 해제는 되돌리고 안내 토스트를 보여 준다.
                    checked[which] = true
                    (dialog as? android.app.AlertDialog)?.listView?.setItemChecked(which, true)
                    showToast(Strings.get(this, "panel_edit_min_one", lang))
                } else {
                    checked[which] = isChecked
                }
            }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                // 체크된 항목만 유지한다(기존 코드는 체크 해제한 항목도 kept에 남겨 저장이 반영되지 않았다).
                val kept = getPanelItemOrder().filter { it in orderedSet && checked[indices[it]!!] }
                val order = kept + allItems.map { (id, _) -> id }.filter { it !in kept && checked[indices[it]!!] }
                if (order.isEmpty()) {
                    showToast(Strings.get(this, "panel_edit_min_one", lang))
                } else {
                    savePanelItemOrder(order)
                }
                showSystemPanelPopup(anchorView)
            }
            .setNeutralButton(Strings.get(this, "panel_edit_reset", lang)) { _, _ ->
                savePanelItemOrder(AppPrefs.DEFAULT_PANEL_ITEMS)
                showSystemPanelPopup(anchorView)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.window?.setType(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
        )
        dialog.show()
    }

    private fun dismissSystemPanelPopup() {
        systemPanelDismissHandler.removeCallbacks(systemPanelDismissRunnable)
        if (systemPanelMenuView != null) {
            try {
                windowManager.removeView(systemPanelMenuView)
            } catch (_: Exception) {}
            systemPanelMenuView = null
            isSystemPanelShowingFlag = false
        }
    }

    private var lastNonTransparentAlpha = 0.5f

    private fun showPopupMenu(buttonSize: Int) {
        val lang = AppPrefs.getLanguage(this)
        val density = resources.displayMetrics.density
        val mainParams = mainButtonView?.layoutParams as? WindowManager.LayoutParams ?: return
        val (screenWidth, screenHeight) = getScreenSize()
        val popupWidth = minOf(
            (340 * density).toInt(),
            (screenWidth - (24 * density).toInt()).coerceAtLeast((280 * density).toInt()),
        )

        popupDismissHandler.removeCallbacks(popupDismissRunnable)
        popupDismissHandler.postDelayed(popupDismissRunnable, 5000)

        val rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            minimumWidth = popupWidth
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 24 * density
                setStroke(2, C_BORDER)
                setColor(0xF70B1026.toInt())
            }
            setPadding(20, 16, 20, 16)
            @Suppress("ClickableViewAccessibility")
            setOnTouchListener { _, _ ->
                popupDismissHandler.removeCallbacks(popupDismissRunnable)
                popupDismissHandler.postDelayed(popupDismissRunnable, 5000)
                false
            }
        }

        val titleText = TextView(this).apply {
            text = Strings.get(this@FloatingOverlayService, "app_menu_title", lang)
            setTextColor(C_TEXT)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        rootLayout.addView(titleText)

        val tileItems = listOf(
            SystemItem(
                iconRes = R.drawable.ic_menu_eye,
                label = Strings.get(this, "sub_short", lang),
                onColor = "#0A84FF".toColorInt(),
                isOn = { AppPrefs.isSubButtonsVisible(this) },
                onTap = {
                    val newVisible = !AppPrefs.isSubButtonsVisible(this)
                    AppPrefs.setSubButtonsVisible(this, newVisible)
                    applySubButtonsVisibility()
                    BaroAnalytics.logSubButtonsVisibilityToggle(this)
                    dismissPopupMenu()
                    showToast(if (newVisible) Strings.get(this, "sub_shown_toast", lang) else Strings.get(this, "sub_hidden_toast", lang))
                },
                onLongPress = {},
            ),
            SystemItem(
                iconRes = R.drawable.ic_menu_lock,
                label = Strings.get(this, "lock_short", lang),
                onColor = "#FF453A".toColorInt(),
                isOn = { AppPrefs.isPositionLocked(this) },
                onTap = {
                    val newLocked = !AppPrefs.isPositionLocked(this)
                    AppPrefs.setPositionLocked(this, newLocked)
                    BaroAnalytics.logPositionLockToggle(this)
                    dismissPopupMenu()
                    showToast(if (newLocked) Strings.get(this, "locked_toast", lang) else Strings.get(this, "unlocked_toast", lang))
                },
                onLongPress = {},
            ),
            SystemItem(
                iconRes = R.drawable.ic_menu_group,
                label = Strings.get(this, "group_short", lang),
                onColor = "#30D158".toColorInt(),
                isOn = { AppPrefs.isGroupingEnabled(this) },
                onTap = {
                    val newGrouped = !AppPrefs.isGroupingEnabled(this)
                    AppPrefs.setGroupingEnabled(this, newGrouped)
                    BaroAnalytics.logGroupToggle(this)
                    dismissPopupMenu()
                    showToast(if (newGrouped) Strings.get(this, "group_on_toast", lang) else Strings.get(this, "group_off_toast", lang))
                },
                onLongPress = {},
            ),
            SystemItem(
                iconRes = R.drawable.ic_menu_align,
                label = Strings.get(this, "align_short", lang),
                onColor = "#5E5CE6".toColorInt(),
                isOn = { true },
                onTap = {
                    alignAllIcons()
                    BaroAnalytics.logAlignIcons(this)
                    dismissPopupMenu()
                },
                onLongPress = {},
            ),
            SystemItem(
                iconRes = R.drawable.ic_menu_home,
                label = Strings.get(this, "app_short", lang),
                onColor = "#FF9F0A".toColorInt(),
                isOn = { true },
                onTap = {
                    val launchIntent = Intent(this, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    }
                    startActivity(launchIntent)
                    dismissPopupMenu()
                },
                onLongPress = {},
            ),
        );

        val tileRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val spacing = (8 * density).toInt()
        val tileHeight = (48 * density).toInt()

        for ((iconRes, _, label, _, isOn, onTap, _) in tileItems) {
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
            }

            val iconView = ImageView(this).apply {
                setImageResource(iconRes)
                val sIcon = (15 * density).toInt()
                layoutParams = LinearLayout.LayoutParams(sIcon, sIcon)
            }
            tile.addView(iconView)

            val labelView = TextView(this).apply {
                text = label
                textSize = 10f
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding((1 * density).toInt(), (5 * density).toInt(), (1 * density).toInt(), 0)
            }
            TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                labelView, 8, 10, 1, TypedValue.COMPLEX_UNIT_SP,
            )
            tile.addView(
                labelView,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )

            val state = runCatching { isOn() }.getOrNull()
            // C안: ON 타일은 민트(#3AEEB0) + 딥 네이비 아이콘/글자, OFF 타일은 #1B2447 + 보조 텍스트
            tile.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 14 * density
                if (state == true) {
                    setColor(C_MINT)
                } else {
                    setColor(C_SURFACE_ELEVATED)
                    setStroke((1 * density).toInt().coerceAtLeast(1), C_BORDER)
                }
            }
            iconView.setColorFilter(
                when (state) {
                    true -> C_BG
                    null -> C_TEXT
                    else -> C_TEXT_MUTED
                },
            )
            labelView.setTextColor(if (state == true) C_BG else C_TEXT_MUTED)

            tile.setOnClickListener {
                popupDismissHandler.removeCallbacks(popupDismissRunnable)
                onTap()
            }

            tileRow.addView(
                tile,
                LinearLayout.LayoutParams(0, tileHeight, 1f).apply {
                    setMargins(spacing / 2, 0, spacing / 2, 0)
                },
            )
        }
        rootLayout.addView(
            tileRow,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = spacing / 2
            },
        )

        val labelWidth = (78 * density).toInt()

        val currentAlpha = AppPrefs.getTransparencyAlpha(this@FloatingOverlayService)
        val isTransparent = currentAlpha < 1.0f
        if (isTransparent) {
            lastNonTransparentAlpha = currentAlpha
        }
        val currentPercent = if (isTransparent) (currentAlpha * 100).toInt() else (lastNonTransparentAlpha * 100).toInt()

        val sliderRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = 28
            }
            layoutParams = params
        }

        val tvTransValue = TextView(this).apply {
            @Suppress("SetTextI18n")
            text = "$currentPercent%"
            setTextColor(C_TEXT)
            textSize = 10.5f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 10f
                setStroke((1 * density).toInt().coerceAtLeast(1), C_BORDER)
                setColor(C_SURFACE_ELEVATED)
            }
            setPadding(4, 2, 4, 2)
            layoutParams = LinearLayout.LayoutParams(
                (44 * density).toInt(),
                (28 * density).toInt(),
            ).apply {
                leftMargin = 12
            }
        }

        val seekBar = SeekBar(this).apply {
            max = 100
            progress = currentPercent
            isEnabled = isTransparent
            alpha = if (isTransparent) 1.0f else 0.4f
            progressTintList = ColorStateList.valueOf(C_VIOLET)
            progressBackgroundTintList = ColorStateList.valueOf(C_SURFACE_ELEVATED)
            thumbTintList = ColorStateList.valueOf(C_MINT)
            val params = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1.0f,
            )
            layoutParams = params
        }

        val tvSliderLabel = TextView(this).apply {
            text = if (isTransparent) Strings.get(this@FloatingOverlayService, "transparency_on", lang).trim() else Strings.get(this@FloatingOverlayService, "transparency_off", lang).trim()
            setTextColor(if (isTransparent) C_BG else C_TEXT)
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            width = labelWidth
            height = (36 * density).toInt()
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 10f
                if (isTransparent) {
                    setStroke(2, C_MINT)
                    setColor(C_MINT)
                } else {
                    setStroke((1 * density).toInt().coerceAtLeast(1), C_BORDER)
                    setColor(C_SURFACE_ELEVATED)
                }
            }
            setPadding(8, 2, 8, 2)
            val params = LinearLayout.LayoutParams(
                labelWidth,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                rightMargin = 12
            }
            layoutParams = params
            setOnClickListener {
                popupDismissHandler.removeCallbacks(popupDismissRunnable)
                val alpha = AppPrefs.getTransparencyAlpha(this@FloatingOverlayService)
                if (alpha < 1.0f) {
                    lastNonTransparentAlpha = alpha
                    AppPrefs.setTransparencyAlpha(this@FloatingOverlayService, 1.0f)
                    text = Strings.get(this@FloatingOverlayService, "transparency_off", lang).trim()
                    setTextColor(C_TEXT)
                    (background as? GradientDrawable)?.let { bg ->
                        bg.setColor(C_SURFACE_ELEVATED)
                        bg.setStroke((1 * density).toInt().coerceAtLeast(1), C_BORDER)
                    }
                    seekBar.isEnabled = false
                    seekBar.alpha = 0.4f
                    @Suppress("SetTextI18n")
                    tvTransValue.text = "100%"
                } else {
                    val restoreAlpha = lastNonTransparentAlpha.coerceIn(0.1f, 0.9f)
                    val restorePercent = (restoreAlpha * 100).toInt()
                    AppPrefs.setTransparencyAlpha(this@FloatingOverlayService, restoreAlpha)
                    text = Strings.get(this@FloatingOverlayService, "transparency_on", lang).trim()
                    setTextColor(C_BG)
                    (background as? GradientDrawable)?.let { bg ->
                        bg.setColor(C_MINT)
                        bg.setStroke(2, C_MINT)
                    }
                    seekBar.isEnabled = true
                    seekBar.alpha = 1.0f
                    seekBar.progress = restorePercent
                    @Suppress("SetTextI18n")
                    tvTransValue.text = "$restorePercent%"
                }
                applyTransparency()
                popupDismissHandler.postDelayed(popupDismissRunnable, 5000)
            }
        }

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progressVal: Int, fromUser: Boolean) {
                popupDismissHandler.removeCallbacks(popupDismissRunnable)
                popupDismissHandler.postDelayed(popupDismissRunnable, 5000)

                val raw = progressVal.coerceIn(10, 100)
                val snapped = ((raw + 4) / 10) * 10
                val clamped = snapped.coerceIn(10, 100)
                if (sb?.progress != clamped) {
                    sb?.progress = clamped
                }

                @Suppress("SetTextI18n")
                tvTransValue.text = "$clamped%"
                val newAlpha = clamped / 100f
                lastNonTransparentAlpha = newAlpha
                AppPrefs.setTransparencyAlpha(this@FloatingOverlayService, newAlpha)
                applyTransparency()
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {
                popupDismissHandler.removeCallbacks(popupDismissRunnable)
            }
            override fun onStopTrackingTouch(sb: SeekBar?) {
                BaroAnalytics.logTransparencyChange(this@FloatingOverlayService)
                popupDismissHandler.postDelayed(popupDismissRunnable, 5000)
            }
        })

        sliderRow.addView(tvSliderLabel)
        sliderRow.addView(seekBar)
        sliderRow.addView(tvTransValue)
        rootLayout.addView(sliderRow)

        val currentSize = AppPrefs.getSize(this@FloatingOverlayService)
        val sizeSliderRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = 28
            }
            layoutParams = params
        }

        val tvSizeLabel = TextView(this).apply {
            text = Strings.get(this@FloatingOverlayService, "icon_size_label", lang).trim()
            setTextColor(C_TEXT)
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            width = labelWidth
            height = (36 * density).toInt()
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 10f
                setStroke((1 * density).toInt().coerceAtLeast(1), C_BORDER)
                setColor(C_SURFACE_ELEVATED)
            }
            setPadding(8, 2, 8, 2)
            val params = LinearLayout.LayoutParams(
                labelWidth,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                rightMargin = 12
            }
            layoutParams = params
        }

        val tvSizeValue = TextView(this).apply {
            @Suppress("SetTextI18n")
            text = "${currentSize}px"
            setTextColor(C_TEXT)
            textSize = 10.5f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 10f
                setStroke((1 * density).toInt().coerceAtLeast(1), C_BORDER)
                setColor(C_SURFACE_ELEVATED)
            }
            setPadding(4, 2, 4, 2)
            layoutParams = LinearLayout.LayoutParams(
                (44 * density).toInt(),
                (28 * density).toInt(),
            ).apply {
                leftMargin = 12
            }
        }

        val sizeSeekBar = SeekBar(this).apply {
            max = 100
            progress = ((currentSize - 100).toFloat() / 100f * 100f).toInt().coerceIn(0, 100)
            progressTintList = ColorStateList.valueOf(C_VIOLET)
            progressBackgroundTintList = ColorStateList.valueOf(C_SURFACE_ELEVATED)
            thumbTintList = ColorStateList.valueOf(C_MINT)
            val params = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1.0f,
            )
            layoutParams = params
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progressVal: Int, fromUser: Boolean) {
                    popupDismissHandler.removeCallbacks(popupDismissRunnable)
                    popupDismissHandler.postDelayed(popupDismissRunnable, 5000)

                    val newSize = (100 + (progressVal / 100f) * 100f).toInt().coerceIn(100, 200)
                    val snapped = ((newSize / 20f).roundToLong() * 20).coerceIn(100L, 200L).toInt()
                    @Suppress("SetTextI18n")
                    tvSizeValue.text = "${snapped}px"
                    AppPrefs.setSize(this@FloatingOverlayService, snapped)
                    updateAllButtonSizes()
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {
                    popupDismissHandler.removeCallbacks(popupDismissRunnable)
                }
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    BaroAnalytics.logIconSizeChange(this@FloatingOverlayService)
                    popupDismissHandler.postDelayed(popupDismissRunnable, 5000)
                }
            })
        }

        sizeSliderRow.addView(tvSizeLabel)
        sizeSliderRow.addView(sizeSeekBar)
        sizeSliderRow.addView(tvSizeValue)
        rootLayout.addView(sizeSliderRow)

        rootLayout.measure(
            View.MeasureSpec.makeMeasureSpec(popupWidth, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        val measuredPopupW = rootLayout.measuredWidth.coerceAtLeast(popupWidth)
        val popupH = rootLayout.measuredHeight.coerceAtLeast((60 * density).toInt())

        val clampedX = mainParams.x.coerceIn(10, (screenWidth - measuredPopupW - 10).coerceAtLeast(10))
        val clampedY = if (mainParams.y + buttonSize + 12 + popupH > screenHeight) {
            (mainParams.y - popupH - 12).coerceAtLeast(10)
        } else {
            mainParams.y + buttonSize + 12
        }

        val fullScreenContainer = FrameLayout(this).apply {
            layoutParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                else
                    @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = 0
                y = 0
            }
            @Suppress("ClickableViewAccessibility")
            setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_DOWN) {
                    val location = intArrayOf(0, 0)
                    rootLayout.getLocationOnScreen(location)
                    val rx = event.rawX
                    val ry = event.rawY
                    val left = location[0].toFloat()
                    val top = location[1].toFloat()
                    val right = left + measuredPopupW
                    val bottom = top + popupH

                    if (rx !in left..right || ry !in top..bottom) {
                        dismissPopupMenu()
                        true
                    } else {
                        popupDismissHandler.removeCallbacks(popupDismissRunnable)
                        popupDismissHandler.postDelayed(popupDismissRunnable, 5000)
                        false
                    }
                } else {
                    false
                }
            }

            val popupContainerParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                leftMargin = clampedX
                topMargin = clampedY
            }
            addView(rootLayout, popupContainerParams)
        }

        popupMenuView = null
        isPopupMenuShowing = false
        try {
            windowManager.addView(fullScreenContainer, fullScreenContainer.layoutParams)
            popupMenuView = fullScreenContainer
            isPopupMenuShowing = true
            applyTransparency()
        } catch (_: Exception) {
            popupMenuView = null
            isPopupMenuShowing = false
        }
    }

    private fun applySubButtonsVisibility() {
        val isVisible = AppPrefs.isSubButtonsVisible(this)
        for (view in floatingViews) {
            view.visibility = if (isVisible) View.VISIBLE else View.GONE
        }
    }

    private fun applyTransparency() {
        val alphaVal = AppPrefs.getTransparencyAlpha(this)
        mainButtonView?.alpha = alphaVal
        popupMenuView?.alpha = 1.0f
        for (view in floatingViews) {
            view.alpha = alphaVal
        }
    }

    private fun createFloatingButtons() {
        val buttonSize = AppPrefs.getSize(this)
        val buttonCount = AppPrefs.getButtonCount(this)

        createMainFloatingButton(buttonSize)

        // 현재 버튼 구성에 남아 있는 스탑워치 슬롯(숨김이어도 상태는 보존한다).
        val stopwatchButtonIndices = (0 until buttonCount)
            .filter { AppPrefs.getPackage(this, it) == "ACTION_STOPWATCH" }
            .toSet()

        for (i in 0 until buttonCount) {
            if (!AppPrefs.isEnabled(this, i)) continue

            val (defaultX, defaultY) = Pair(100, 100 + (i + 1) * (buttonSize + 10))
            val (savedX, savedY) = AppPrefs.getPosition(this, i, defaultX, defaultY)

            val pkg = AppPrefs.getPackage(this, i)
            val groupIdx = AppPrefs.getButtonGroup(this, i)
            val strokeColor = getBorderColorForGroup(groupIdx)

            // C안 보조 플로팅 버튼: 딥 네이비 서피스(#141B38, 72%) 둥근 사각형 + 그룹 색 테두리
            val backgroundDrawable = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = (buttonSize * 0.20f).coerceAtLeast(16f)
                setStroke(4, strokeColor)
                setColor(0xB8141B38.toInt())
            }

            val langForLabel = AppPrefs.getLanguage(this)
            val buttonLabel = when {
                pkg.isNullOrEmpty() -> Strings.get(this, "no_app", langForLabel)
                // 기능 버튼은 지원 대상이면 화면 라벨과 같은 우선순위(직접 지정 > 기능 기본 이름)를 쓰고,
                // 지원하지 않는 기능(카운터·스탑워치·볼륨 등)은 기존처럼 기능 전체 이름을 읽어 준다.
                pkg.startsWith("ACTION_") -> resolveFloatingLabel(i, pkg) ?: actionLabel(pkg, langForLabel)
                // 접근성 읽기(contentDescription)도 화면에 보이는 라벨과 같은 우선순위(직접 지정 > 앱 이름)를 쓴다.
                else -> resolveFloatingLabel(i, pkg) ?: runCatching {
                    val appInfo = packageManager.getApplicationInfo(pkg, 0)
                    packageManager.getApplicationLabel(appInfo).toString()
                }.getOrDefault(pkg)
            }

            val container = FrameLayout(this).apply {
                layoutParams = WindowManager.LayoutParams(
                    buttonSize,
                    buttonSize,
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    else
                        @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    PixelFormat.TRANSLUCENT,
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = savedX
                    y = savedY
                }
                background = backgroundDrawable
                clipToOutline = true
                setPadding(0, 0, 0, 0)
                tag = i
                contentDescription = buttonLabel
            }

            ensureNoOverlap(container.layoutParams as WindowManager.LayoutParams, buttonSize, container)

            val imageView = ImageView(this).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ).apply {
                    val imageMargin = (buttonSize * 0.08f).toInt()
                    setMargins(imageMargin, imageMargin, imageMargin, imageMargin)
                }
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setBackgroundColor(Color.TRANSPARENT)
                setPadding(0, 0, 0, 0)

                when (pkg) {
                    "ACTION_FLASHLIGHT" -> {
                        setImageResource(R.drawable.ic_flashlight)
                        if (FlashlightHelper.isTorchOn) {
                            setColorFilter("#FFD700".toColorInt())
                        } else {
                            setColorFilter(C_TEXT_MUTED)
                        }
                    }
                    "ACTION_COUNTER" -> setImageDrawable(null)
                    "ACTION_STOPWATCH" -> setImageDrawable(null)
                    "ACTION_VOLUME" -> {
                        val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
                        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                        val volPercent = (curVol * 100) / maxVol
                        if (volPercent == 0) {
                            setImageResource(R.drawable.ic_qs_volume)
                            setColorFilter(C_TEXT_DIM)
                        } else {
                            setImageResource(R.drawable.ic_qs_volume)
                            setColorFilter(C_MINT)
                        }
                    }
                    "ACTION_WIFI" -> setImageResource(R.drawable.ic_qs_wifi)
                    "ACTION_BLUETOOTH" -> setImageResource(R.drawable.ic_qs_bluetooth)
                    "ACTION_GPS" -> setImageResource(R.drawable.ic_qs_location)
                    "ACTION_RINGER" -> setImageResource(R.drawable.ic_qs_ringer)
                    "ACTION_DARK_MODE" -> setImageResource(R.drawable.ic_qs_dark)
                    "ACTION_SYSTEM_PANEL" -> setImageResource(R.drawable.ic_qs_panel)
                    "ACTION_VOICE_TOGGLE" -> setImageResource(R.drawable.ic_qs_voice)
                    else -> {
                        if (!pkg.isNullOrEmpty()) {
                            try {
                                val icon = packageManager.getApplicationIcon(pkg)
                                setImageDrawable(icon)
                            } catch (_: Exception) {
                                setImageResource(android.R.drawable.ic_menu_compass)
                            }
                        } else {
                            setImageResource(android.R.drawable.ic_menu_compass)
                        }
                    }
                }
            }
            container.addView(imageView)

            val dynamicTextSize = getOverlayTextSize(buttonSize, pkg)

            val textView = TextView(this).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER,
                )
                setTextColor(if (pkg == "ACTION_VOLUME") C_MINT else C_TEXT)
                textSize = dynamicTextSize
                setTypeface(null, Typeface.BOLD)
                setShadowLayer(10f, 2f, 2f, Color.BLACK)
                if (pkg == "ACTION_VOLUME") {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = 8f
                        setColor(0xE61B2447.toInt())
                    }
                    setPadding(8, 2, 8, 2)
                }
                visibility = View.GONE
            }
            container.addView(textView)

            when (pkg) {
                "ACTION_COUNTER" -> {
                    textView.visibility = View.VISIBLE
                    val currentCount = AppPrefs.getCounter(this, i)
                    textView.text = currentCount.toString()
                }
                "ACTION_STOPWATCH" -> {
                    textView.visibility = View.VISIBLE
                    val state = stopwatchStates.getOrPut(i) { StopwatchState() }
                    textView.text = formatStopwatch(state.elapsedMs(SystemClock.elapsedRealtime()))
                    stopwatchTextViews[i] = textView
                }
                "ACTION_VOLUME" -> {
                    textView.visibility = View.VISIBLE
                    val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
                    val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                    val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                    val volPercent = (curVol * 100) / maxVol
                    @Suppress("SetTextI18n")
                    textView.text = "$volPercent%"
                }
            }

            // 아이콘 아래 컴팩트 라벨: 직접 지정 라벨 > 기능 기본 이름(ACTION_*) 또는 앱 이름 > 없으면 숨김.
            // 카운터·스탑워치·볼륨(ACTION_COUNTER/STOPWATCH/VOLUME)은 resolveFloatingLabel이 null을 돌려
            // 라벨을 붙이지 않고 기존 숫자·시간·볼륨 textView 동작을 그대로 둔다.
            val floatingLabel = resolveFloatingLabel(i, pkg)
            if (!floatingLabel.isNullOrEmpty()) {
                val labelMetrics = getFloatingLabelMetrics(buttonSize)
                val labelView = TextView(this).apply {
                    tag = TAG_FLOATING_LABEL
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
                    ).apply {
                        val side = (buttonSize * 0.08f).toInt().coerceAtLeast(3)
                        val bottom = FloatingLabelLayout.bottomMargin(buttonSize)
                        setMargins(side, 0, side, bottom)
                    }
                    text = floatingLabel
                    // 글자 크기는 밀도·글꼴 배율을 반영한 px로 계산해 둔 값(FloatingLabelLayout)을 쓴다.
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, labelMetrics.textPx)
                    setTextColor(C_TEXT)
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    includeFontPadding = false
                    setShadowLayer(4f, 0f, 1f, Color.BLACK)
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = (buttonSize * 0.08f).coerceAtLeast(6f)
                        setColor(0xB30B1026.toInt())
                    }
                    val padH = (buttonSize * 0.025f).toInt().coerceAtLeast(2)
                    val padV = FloatingLabelLayout.padV(buttonSize)
                    setPadding(padH, padV, padH, padV)
                }
                container.addView(labelView)

                // 라벨이 아래 자리를 차지하도록 아이콘 영역을 아이콘 위쪽으로 올린다.
                // 기본 19%지만 실제 라벨 높이·큰 글꼴에서 겹치지 않는 최소값은 labelMetrics.spacePx가 보장한다.
                val imageParams = imageView.layoutParams as FrameLayout.LayoutParams
                val imageMargin = (buttonSize * 0.08f).toInt()
                imageParams.setMargins(imageMargin, imageMargin, imageMargin, labelMetrics.spacePx)
                imageView.layoutParams = imageParams
            }

            // 스탑워치 타이머 상태는 서비스가 슬롯별로 관리한다(뷰 로컬 타이머는 재생성 시 중복·초기화됨).
            var isDragging = false
            var startX = 0f
            var startY = 0f
            var initialX = 0
            var initialY = 0
            val initialPositions = mutableMapOf<View, Pair<Int, Int>>()
            var hasLongPressed = false
            val longPressHandler = Handler(Looper.getMainLooper())
            val longPressRunnable = Runnable {
                hasLongPressed = true
                if (pkg == "ACTION_COUNTER") {
                    AppPrefs.setCounter(this, i, 0)
                    @Suppress("SetTextI18n")
                    textView.text = "0"
                    BaroAnalytics.logCounterUse(this)
                    showToast(Strings.get(this, "counter_reset", AppPrefs.getLanguage(this)))
                } else if (pkg == "ACTION_STOPWATCH") {
                    val state = stopwatchStates.getOrPut(i) { StopwatchState() }
                    state.isRunning = false
                    state.accumulatedMs = 0L
                    state.startedAtRealtimeMs = 0L
                    cancelStopwatchTicker(i)
                    @Suppress("SetTextI18n")
                    textView.text = "00:00"
                    BaroAnalytics.logStopwatchUse(this)
                    showToast(Strings.get(this, "timer_reset", AppPrefs.getLanguage(this)))
                }
            }

            @Suppress("ClickableViewAccessibility")
            container.setOnTouchListener { v, event ->
                val params = v.layoutParams as WindowManager.LayoutParams
                val currentButtonSize = AppPrefs.getSize(this)
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = event.rawX
                        startY = event.rawY
                        initialX = params.x
                        initialY = params.y
                        isDragging = false
                        hasLongPressed = false

                        if (pkg == "ACTION_COUNTER" || pkg == "ACTION_STOPWATCH") {
                            longPressHandler.postDelayed(longPressRunnable, 1500)
                        }

                        val isGroupingActive = AppPrefs.isGroupingEnabled(this)
                        val myGroup = AppPrefs.getButtonGroup(this, i)
                        initialPositions.clear()
                        if (isGroupingActive && myGroup > 0) {
                            if (myGroup == 1) {
                                mainButtonView?.let {
                                    val mp = it.layoutParams as WindowManager.LayoutParams
                                    initialPositions[it] = Pair(mp.x, mp.y)
                                }
                            }
                            for (view in floatingViews) {
                                val idx = view.tag as? Int ?: continue
                                if (AppPrefs.getButtonGroup(this, idx) == myGroup) {
                                    val p = view.layoutParams as WindowManager.LayoutParams
                                    initialPositions[view] = Pair(p.x, p.y)
                                }
                            }
                        }
                        false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.rawX - startX
                        val dy = event.rawY - startY
                        if (!isDragging && (abs(dx) > 10 || abs(dy) > 10)) {
                            isDragging = true
                            longPressHandler.removeCallbacks(longPressRunnable)
                        }
                        if (isDragging) {
                            if (!AppPrefs.isPositionLocked(this)) {
                                dismissPopupMenu()
                                val isGroupingActive = AppPrefs.isGroupingEnabled(this)
                                val myGroup = AppPrefs.getButtonGroup(this, i)
                                if (isGroupingActive && myGroup > 0 && initialPositions.isNotEmpty()) {
                                    val (screenWidth, screenHeight) = getScreenSize()
                                    val maxX = (screenWidth - currentButtonSize).coerceAtLeast(0)
                                    val maxY = (screenHeight - currentButtonSize - 200).coerceAtLeast(0)

                                    val dxInt = dx.toInt()
                                    val dyInt = dy.toInt()

                                    var validDx = dxInt
                                    var validDy = dyInt
                                    for ((_, initPos) in initialPositions) {
                                        val targetX = initPos.first + validDx
                                        val targetY = initPos.second + validDy
                                        if (targetX < 0) validDx -= targetX
                                        if (targetX > maxX) validDx -= (targetX - maxX)
                                        if (targetY < 0) validDy -= targetY
                                        if (targetY > maxY) validDy -= (targetY - maxY)
                                    }

                                    for ((view, initPos) in initialPositions) {
                                        val p = view.layoutParams as WindowManager.LayoutParams
                                        p.x = initPos.first + validDx
                                        p.y = initPos.second + validDy
                                        windowManager.updateViewLayout(view, p)
                                    }
                                    updateAlignmentGuides(v, params, currentButtonSize)
                                } else {
                                    val (screenWidth, screenHeight) = getScreenSize()
                                    val maxX = (screenWidth - currentButtonSize).coerceAtLeast(0)
                                    val maxY = (screenHeight - currentButtonSize - 200).coerceAtLeast(0)
                                    params.x = (initialX + dx.toInt()).coerceIn(0, maxX)
                                    params.y = (initialY + dy.toInt()).coerceIn(0, maxY)
                                    updateAlignmentGuides(v, params, currentButtonSize)
                                    windowManager.updateViewLayout(v, params)
                                }
                            }
                            true
                        } else {
                            false
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        guideOverlayView?.clearGuides()
                        longPressHandler.removeCallbacks(longPressRunnable)
                        if (isDragging) {
                            isDragging = false
                            if (!AppPrefs.isPositionLocked(this)) {
                                val isGroupingActive = AppPrefs.isGroupingEnabled(this)
                                val myGroup = AppPrefs.getButtonGroup(this, i)
                                if (isGroupingActive && myGroup > 0) {
                                    val groupViews = initialPositions.keys.toList()
                                    resolveGroupOverlap(groupViews, currentButtonSize)
                                } else {
                                    resolveAllOverlaps(priorityViews = listOf(v), forcedButtonSize = currentButtonSize)
                                }
                            }
                            true
                        } else {
                            if (!hasLongPressed) {
                                if (!AppPrefs.isDailyActivationActive(this)) {
                                    val lang = AppPrefs.getLanguage(this)
                                    showToast(Strings.get(this, "daily_activation_required_toast", lang))
                                    runCatching {
                                        val openIntent = Intent(this, MainActivity::class.java).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                        }
                                        startActivity(openIntent)
                                    }
                                    return@setOnTouchListener true
                                }
                                AppPrefs.incrementFloatingUseCount(this)
                                when (pkg) {
                                    "ACTION_FLASHLIGHT" -> {
                                        // 전체 버튼을 다시 만들면 돌아가는 스탑워치가 초기화되므로 아이콘 색만 바로 바꾼다.
                                        val torchOn = FlashlightHelper.toggle(this)
                                        BaroAnalytics.logFlashlightToggle(this)
                                        imageView.setColorFilter(if (torchOn) "#FFD700".toColorInt() else C_TEXT_MUTED)
                                    }
                                    "ACTION_COUNTER" -> {
                                        val now = System.currentTimeMillis()
                                        val lastTap = lastCounterTapTimeMap[i] ?: 0L
                                        if (now - lastTap < 350L) {
                                            val currentVal = AppPrefs.getCounter(this, i)
                                            val newCount = (currentVal - 2).coerceAtLeast(0)
                                            AppPrefs.setCounter(this, i, newCount)
                                            textView.text = newCount.toString()
                                            BaroAnalytics.logCounterUse(this)
                                            val lang = AppPrefs.getLanguage(this)
                                            showToast(String.format(Strings.get(this, "counter_decrement_toast", lang), newCount))
                                        } else {
                                            val count = AppPrefs.incrementCounter(this, i)
                                            textView.text = count.toString()
                                            BaroAnalytics.logCounterUse(this)
                                        }
                                        lastCounterTapTimeMap[i] = now
                                    }
                                    "ACTION_STOPWATCH" -> {
                                        val state = stopwatchStates.getOrPut(i) { StopwatchState() }
                                        val now = SystemClock.elapsedRealtime()
                                        stopwatchTextViews[i] = textView
                                        if (!state.isRunning) {
                                            state.startedAtRealtimeMs = now
                                            state.isRunning = true
                                            textView.text = formatStopwatch(state.elapsedMs(now))
                                            scheduleStopwatchTicker(i)
                                            BaroAnalytics.logStopwatchUse(this)
                                            showToast(Strings.get(this, "timer_start", AppPrefs.getLanguage(this)))
                                        } else {
                                            state.accumulatedMs = state.elapsedMs(now)
                                            state.isRunning = false
                                            state.startedAtRealtimeMs = 0L
                                            cancelStopwatchTicker(i)
                                            textView.text = formatStopwatch(state.accumulatedMs)
                                            BaroAnalytics.logStopwatchUse(this)
                                            showToast(Strings.get(this, "timer_stop", AppPrefs.getLanguage(this)))
                                        }
                                    }
                                    "ACTION_VOLUME" -> {
                                        dismissPopupMenu()
                                        showSystemPanelPopup(v)
                                    }
                                    "ACTION_SYSTEM_PANEL" -> {
                                        dismissPopupMenu()
                                        showSystemPanelPopup(v)
                                    }
                                    "ACTION_WIFI" -> {
                                        val intent = Intent(Settings.ACTION_WIFI_SETTINGS).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        startActivity(intent)
                                    }
                                    "ACTION_BLUETOOTH" -> {
                                        val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        startActivity(intent)
                                    }
                                    "ACTION_GPS" -> {
                                        val intent = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        startActivity(intent)
                                    }
                                    "ACTION_DATA" -> {
                                        val intent = Intent(Settings.ACTION_WIRELESS_SETTINGS).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        startActivity(intent)
                                    }
                                    "ACTION_RINGER" -> {
                                        val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
                                        val lang = AppPrefs.getLanguage(this)
                                        val changed = runCatching {
                                            when (audioManager.ringerMode) {
                                                AudioManager.RINGER_MODE_NORMAL -> {
                                                    audioManager.ringerMode = AudioManager.RINGER_MODE_VIBRATE
                                                    showToast(Strings.get(this, "ringer_vibrate_toast", lang))
                                                }
                                                AudioManager.RINGER_MODE_VIBRATE -> {
                                                    audioManager.ringerMode = AudioManager.RINGER_MODE_SILENT
                                                    showToast(Strings.get(this, "ringer_silent_toast", lang))
                                                }
                                                else -> {
                                                    audioManager.ringerMode = AudioManager.RINGER_MODE_NORMAL
                                                    showToast(Strings.get(this, "ringer_normal_toast", lang))
                                                }
                                            }
                                        }.isSuccess
                                        if (!changed) {
                                            runCatching {
                                                startActivity(
                                                    Intent(Settings.ACTION_SOUND_SETTINGS).apply {
                                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                    "ACTION_DARK_MODE" -> {
                                        // Android 일반 앱은 시스템 다크모드를 직접 바꿀 수 없으므로 디스플레이(다크모드) 설정을 연다.
                                        val lang = AppPrefs.getLanguage(this)
                                        val displayIntent = Intent(Settings.ACTION_DISPLAY_SETTINGS).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        runCatching { startActivity(displayIntent) }.onFailure {
                                            runCatching {
                                                startActivity(
                                                    Intent(Settings.ACTION_SETTINGS).apply {
                                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                    }
                                                )
                                            }
                                        }
                                        showToast(Strings.get(this, "dark_mode_settings_toast", lang))
                                    }
                                    "ACTION_VOICE_TOGGLE" -> {
                                        handleVoiceToggleTap()
                                    }
                                    else -> {
                                        if (pkg.isNullOrEmpty()) {
                                            showToast(Strings.get(this, "no_func_toast", AppPrefs.getLanguage(this)))
                                            val launchIntent = Intent(this, MainActivity::class.java).apply {
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                                            }
                                            startActivity(launchIntent)
                                        } else {
                                            val launchIntent = packageManager.getLaunchIntentForPackage(pkg)
                                            if (launchIntent != null) {
                                                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                BaroAnalytics.logAppLaunch(this)
                                                startActivity(launchIntent)
                                            }
                                        }
                                    }
                                }
                            }
                            v.performClick()
                            false
                        }
                    }
                    else -> false
                }
            }

            val params = container.layoutParams as WindowManager.LayoutParams
            floatingViews.add(container)
            windowManager.addView(container, params)
        }

        // 구성에서 사라진 슬롯의 스탑워치 상태는 정리하고, 실행 중인 스탑워치는 화면 복원 후 타이머를 다시 건다.
        val staleStopwatchIndices = stopwatchStates.keys.filter { it !in stopwatchButtonIndices }
        for (idx in staleStopwatchIndices) {
            cancelStopwatchTicker(idx)
            stopwatchStates.remove(idx)
        }
        for (idx in stopwatchButtonIndices) {
            if (stopwatchTextViews[idx] != null && stopwatchStates[idx]?.isRunning == true) {
                scheduleStopwatchTicker(idx)
            }
        }

        resolveAllOverlaps(forcedButtonSize = buttonSize)
        applySubButtonsVisibility()
        applyTransparency()
    }

    private fun updateAllButtonSizes() {
        val newSize = AppPrefs.getSize(this)
        mainButtonView?.let { container ->
            val params = container.layoutParams as WindowManager.LayoutParams
            params.width = newSize
            params.height = newSize
            for (childIndex in 0 until (container as FrameLayout).childCount) {
                when (val child = container.getChildAt(childIndex)) {
                    is ImageView -> {
                        val imageParams = child.layoutParams as? FrameLayout.LayoutParams ?: continue
                        val imageMargin = (newSize * 0.08f).toInt()
                        imageParams.setMargins(imageMargin, imageMargin, imageMargin, imageMargin)
                        child.layoutParams = imageParams
                    }
                    is TextView -> {
                        child.textSize = getOverlayTextSize(newSize, null)
                    }
                }
            }
            try {
                windowManager.updateViewLayout(container, params)
            } catch (_: Exception) {}
        }

        for (view in floatingViews) {
            val container = view as? FrameLayout ?: continue
            val params = container.layoutParams as WindowManager.LayoutParams
            params.width = newSize
            params.height = newSize
            val index = container.tag as? Int
            val pkg = index?.let { AppPrefs.getPackage(this, index) }
            val hasFloatingLabel = (0 until container.childCount).any { container.getChildAt(it).tag == TAG_FLOATING_LABEL }

            for (childIndex in 0 until container.childCount) {
                when (val child = container.getChildAt(childIndex)) {
                    is ImageView -> {
                        val imageParams = child.layoutParams as? FrameLayout.LayoutParams ?: continue
                        val imageMargin = (newSize * 0.08f).toInt()
                        val bottomMargin = if (hasFloatingLabel) {
                            getFloatingLabelMetrics(newSize).spacePx
                        } else {
                            imageMargin
                        }
                        imageParams.setMargins(imageMargin, imageMargin, imageMargin, bottomMargin)
                        child.layoutParams = imageParams
                    }
                    is TextView -> {
                        if (child.tag == TAG_FLOATING_LABEL) {
                            val labelMetrics = getFloatingLabelMetrics(newSize)
                            child.setTextSize(TypedValue.COMPLEX_UNIT_PX, labelMetrics.textPx)
                            (child.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                                val side = (newSize * 0.08f).toInt().coerceAtLeast(3)
                                lp.setMargins(side, 0, side, FloatingLabelLayout.bottomMargin(newSize))
                                child.layoutParams = lp
                            }
                            val padH = (newSize * 0.025f).toInt().coerceAtLeast(2)
                            val padV = FloatingLabelLayout.padV(newSize)
                            child.setPadding(padH, padV, padH, padV)
                        } else {
                            child.textSize = getOverlayTextSize(newSize, pkg)
                        }
                    }
                }
            }

            try {
                windowManager.updateViewLayout(container, params)
            } catch (_: Exception) {}
        }
        resolveAllOverlaps(forcedButtonSize = newSize)
        applySubButtonsVisibility()
        applyTransparency()
    }

    private fun startForegroundService() {
        val channelId = "floating_overlay_channel"
        val lang = AppPrefs.getLanguage(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                Strings.get(this, "notification_channel_name", lang),
                NotificationManager.IMPORTANCE_LOW,
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }

        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle(Strings.get(this, "service_title", lang))
            .setContentText(Strings.get(this, "service_text", lang))
            .setSmallIcon(R.drawable.ic_flashlight)
            .build()

        startForeground(1, notification)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        FlashlightHelper.unregisterStateCallback()
        popupDismissHandler.removeCallbacks(popupDismissRunnable)
        systemPanelDismissHandler.removeCallbacks(systemPanelDismissRunnable)
        cancelAllStopwatchTickers()
        stopwatchStates.clear()
        stopwatchTextViews.clear()
        removeGuideOverlay()
        removeAllButtons()
        super.onDestroy()
    }
}

data class SystemItem(
    val iconRes: Int,
    val offIconRes: Int = 0,
    val label: String,
    val onColor: Int = 0xFF0284C7.toInt(),
    val isOn: () -> Boolean?,
    val onTap: () -> Unit,
    val onLongPress: () -> Unit,
)
