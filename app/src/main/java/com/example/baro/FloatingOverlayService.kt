package com.example.baro

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.view.isNotEmpty
import androidx.core.view.isVisible
import androidx.core.graphics.toColorInt
import androidx.core.net.toUri
import android.provider.Settings
import android.util.TypedValue
import androidx.core.widget.TextViewCompat
import kotlin.math.abs
import kotlin.math.roundToLong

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


    private val expirationHandler = Handler(Looper.getMainLooper())
    private val expirationRecheck = Runnable { recheckExpiredRewardButtons() }
    private var clockChangeReceiverRegistered = false
    private val clockChangeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            recheckExpiredRewardButtons()
        }
    }

    class AlignmentGuideView(context: Context) : View(context) {
        private val paint = Paint().apply {
            color = "#38BDF8".toColorInt() // Bright Sky Blue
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
        const val ACTION_RECHECK_EXPIRATIONS = "com.example.baro.ACTION_RECHECK_EXPIRATIONS"
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        startForegroundService()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val clockChangeFilter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        ContextCompat.registerReceiver(
            this,
            clockChangeReceiver,
            clockChangeFilter,
            ContextCompat.RECEIVER_EXPORTED,
        )
        clockChangeReceiverRegistered = true
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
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
            ACTION_UPDATE_BUTTONS, ACTION_UPDATE_SETTINGS -> recreateFloatingButtons()
            ACTION_RECHECK_EXPIRATIONS -> recheckExpiredRewardButtons()
        }
        return START_STICKY
    }

    private fun removeAllButtons() {
        dismissPopupMenu()
        dismissSystemPanelPopup()
        guideOverlayView?.clearGuides()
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

    private fun getOverlayTextSize(buttonSize: Int, pkg: String?): Float = when (pkg) {
        "ACTION_STOPWATCH" -> (buttonSize * 0.09f).coerceIn(7f, 18f)
        "ACTION_COUNTER" -> (buttonSize * 0.12f).coerceIn(6f, 20f)
        "ACTION_VOLUME" -> (buttonSize * 0.11f).coerceIn(6f, 20f)
        else -> (buttonSize * 0.22f).coerceIn(10f, 32f)
    }

    private fun getScreenSize(): Pair<Int, Int> {
        val displayMetrics = resources.displayMetrics
        return Pair(displayMetrics.widthPixels, displayMetrics.heightPixels)
    }

    private fun getBorderColorForGroup(groupId: Int): Int {
        return when (groupId) {
            1 -> "#EF4444".toColorInt() // Red for Group 1 (including BARO main icon)
            2 -> "#FFD700".toColorInt() // Yellow for Group 2
            3 -> "#3B82F6".toColorInt() // Blue for Group 3
            else -> "#EF4444".toColorInt() // Default Red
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

            // Check X alignment (Center, Left, Right)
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

            // Check Y alignment (Center, Top, Bottom)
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
        val strokeColor = getBorderColorForGroup(1)

        val backgroundDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 24f
            setStroke(4, strokeColor)
            setColor(0xF00F172A.toInt())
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
            setPadding(0, 0, 0, 0)
            tag = "MAIN_BUTTON"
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

        @Suppress("ClickableViewAccessibility") // drag-only handler; clicks go through setOnClickListener below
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

    private fun resetSystemPanelDismissTimer() {
        systemPanelDismissHandler.removeCallbacks(systemPanelDismissRunnable)
        systemPanelDismissHandler.postDelayed(systemPanelDismissRunnable, 5000)
    }


    private fun getPanelItemOrder(): List<String> {
        val default = listOf("wifi", "bluetooth", "data", "gps", "ringer", "dark", "volume", "brightness")
        val saved = AppPrefs.getPanelItemOrder(this)
        val known = default.toSet()
        val result = saved.filter { it in known }.toMutableList()
        for (id in default) if (id !in result) result.add(id)
        return result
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

    @Suppress("DEPRECATION") // allNetworks: no public non-deprecated API for cellular-on state from a normal app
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
                cornerRadius = 20f
                setStroke(2, "#475569".toColorInt())
                setColor(0xF40F172A.toInt())
            }
            setPadding(20, 16, 20, 16)
            @Suppress("ClickableViewAccessibility") // touch-anywhere resets dismiss timer; no click semantics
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
            setTextColor(Color.WHITE)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val editButton = TextView(this).apply {
            text = Strings.get(this@FloatingOverlayService, "panel_edit", lang)
            setTextColor(Color.WHITE)
            textSize = 11f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 8 * density
                setStroke(2, "#475569".toColorInt())
                setColor("#334155".toColorInt())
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

        val itemsList = mutableListOf<SystemItem>()
        for (id in getPanelItemOrder()) {
            when (id) {
                "wifi" -> itemsList.add(
                    SystemItem(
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
                                showToast(if (lang == "en") "Wi-Fi Toggled" else "Wi-Fi 토글됨")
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
                    SystemItem(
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
                                    showToast(if (lang == "en") "Bluetooth Toggled" else "블루투스 토글됨")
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
                    SystemItem(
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
                    SystemItem(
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
                    SystemItem(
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
                                if (lang == "en") { if (mannersOn) "Manners Mode Off" else "Manners Mode On" }
                                else { if (mannersOn) "매너모드 해제" else "매너모드 켜짐" },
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
                    SystemItem(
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

        val grid = GridLayout(this).apply {
            columnCount = 3
        }
        val spacing = (8 * density).toInt()
        val tileWidth = (popupWidth - 56 - spacing * 4) / 3
        val tileHeight = (43 * density).toInt()
        val tileUpdates = mutableListOf<() -> Unit>()

        for ((iconRes, offIconRes, label, onColor, isOn, onTap, onLongPress) in itemsList) {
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
                tile.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 14 * density
                    setColor(if (state == true) onColor else "#1E293B".toColorInt())
                }
                iconView.setColorFilter(
                    when (state) {
                        true -> Color.WHITE
                        null -> "#CBD5E1".toColorInt()
                        else -> "#64748B".toColorInt()
                    },
                )
                labelView.setTextColor(if (state == true) Color.WHITE else "#94A3B8".toColorInt())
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

            grid.addView(
                tile,
                GridLayout.LayoutParams().apply {
                    width = tileWidth
                    height = tileHeight
                    setMargins(spacing / 2, spacing / 2, spacing / 2, spacing / 2)
                },
            )
        }
        var lastGrid: GridLayout? = null

        fun flushGrid() {
            val g = lastGrid ?: return
            if (g.isNotEmpty()) rootLayout.addView(g)
            lastGrid = null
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
                @Suppress("SetTextI18n") // percent label: dynamic numeric, not translatable prose
                text = "${(initVal * 100) / maxVal.coerceAtLeast(1)}%"
                setTextColor(Color.WHITE)
                textSize = 10.5f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 10f
                    setStroke(2, "#475569".toColorInt())
                    setColor("#1E293B".toColorInt())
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
                setTextColor(Color.WHITE)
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
                labelPill.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 10f
                    if (active) {
                        setStroke(2, labelActiveColor)
                        setColor(labelActiveColor)
                    } else {
                        setStroke(2, "#475569".toColorInt())
                        setColor("#1E293B".toColorInt())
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
                thumbTintList = ColorStateList.valueOf(Color.WHITE)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, value: Int, fromUser: Boolean) {
                        if (fromUser) {
                            resetSystemPanelDismissTimer()
                            onUserChange(value)
                            @Suppress("SetTextI18n") // percent label: dynamic numeric, not translatable prose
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

        for (id in getPanelItemOrder()) {
            if (id == "volume") {
                flushGrid()
                rootLayout.addView(
                makeSliderRow(
                    labelText = Strings.get(this@FloatingOverlayService, "pill_muted", lang),
                    pillIdleText = Strings.get(this@FloatingOverlayService, "pill_volume", lang),
                    maxVal = audioManagerForPanel.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1),
                    initVal = audioManagerForPanel.getStreamVolume(AudioManager.STREAM_MUSIC),
                    accent = 0xFF2563EB.toInt(),
                    enabled = true,
                    onUserChange = { value ->
                        if (value > 0) lastNonZeroVolume = value
                        runCatching {
                            @Suppress("BooleanParameter") // AudioManager is Java; named args not available
                            audioManagerForPanel.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0)
                        }
                    },
                    onClickDisabled = null,
                    labelActive = {
                        audioManagerForPanel.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
                    },
                    labelActiveColor = 0xFFEF4444.toInt(),
                    onLabelClick = {
                        val cur = audioManagerForPanel.getStreamVolume(AudioManager.STREAM_MUSIC)
                        if (cur > 0) {
                            lastNonZeroVolume = cur
                            runCatching {
                                audioManagerForPanel.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0) // flags: none
                            }
                            showToast(Strings.get(this@FloatingOverlayService, "muted_toast", lang))
                        } else {
                            val restore = if (lastNonZeroVolume > 0) lastNonZeroVolume else (audioManagerForPanel.getStreamMaxVolume(AudioManager.STREAM_MUSIC) / 2).coerceAtLeast(1)
                            runCatching {
                                audioManagerForPanel.setStreamVolume(AudioManager.STREAM_MUSIC, restore, 0) // flags: none
                            }
                            showToast(Strings.get(this@FloatingOverlayService, "unmuted_toast", lang))
                        }
                        dismissSystemPanelPopup()
                        showSystemPanelPopup(anchorView)
                    },
                ),
                )
            } else if (id == "brightness") {
                flushGrid()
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
                    accent = 0xFFF59E0B.toInt(),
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
                            showToast(if (lang == "en") "Permission required" else "시스템 설정 권한이 필요합니다.")
                        }
                        dismissSystemPanelPopup()
                        showSystemPanelPopup(anchorView)
                    },
                ),
                )
            } else {
                if (lastGrid == null) {
                    lastGrid = grid
                }
            }
        }
        flushGrid()

        val hintText = TextView(this).apply {
            text = Strings.get(this@FloatingOverlayService, "system_panel_hint", lang)
            setTextColor(Color.WHITE)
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
            @Suppress("ClickableViewAccessibility") // outside-tap dismiss; no click semantics needed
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
        } catch (_: Throwable) {
        }
        resetSystemPanelDismissTimer()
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

        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle(Strings.get(this, "panel_edit_title", lang))
            .setMultiChoiceItems(
                allItems.map { (_, label) -> label }.toTypedArray(),
                checked.toBooleanArray(),
            ) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val kept = getPanelItemOrder().filter { it in orderedSet }
                val order = kept + allItems.map { (id, _) -> id }.filter { it !in kept && checked[indices[it]!!] }
                savePanelItemOrder(order)
                showSystemPanelPopup(anchorView)
            }
            .setNeutralButton(Strings.get(this, "panel_edit_reset", lang)) { _, _ ->
                savePanelItemOrder(emptyList())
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
        // 타일 5개를 가로 한 줄로 놓기 위해 팝업 폭을 340dp로 넓히되, 화면 밖으로 나가지 않게 제한한다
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
                cornerRadius = 20f
                setStroke(2, "#475569".toColorInt())
                setColor(0xF40F172A.toInt())
            }
            setPadding(20, 16, 20, 16)
            @Suppress("ClickableViewAccessibility") // touch-anywhere resets dismiss timer; no click semantics
            setOnTouchListener { _, _ ->
                popupDismissHandler.removeCallbacks(popupDismissRunnable)
                popupDismissHandler.postDelayed(popupDismissRunnable, 5000)
                false
            }
        }

        val titleText = TextView(this).apply {
            text = Strings.get(this@FloatingOverlayService, "app_menu_title", lang)
            setTextColor(Color.WHITE)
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
                    BaroAnalytics.logSubButtonsVisibilityToggle(this, newVisible)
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
                    BaroAnalytics.logPositionLockToggle(this, newLocked)
                    dismissPopupMenu()
                    recreateFloatingButtons()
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
                    BaroAnalytics.logGroupToggle(this, newGrouped)
                    dismissPopupMenu()
                    showToast(if (newGrouped) Strings.get(this, "group_on_toast", lang) else Strings.get(this, "group_off_toast", lang))
                },
                onLongPress = {},
            ),
            SystemItem(
                iconRes = R.drawable.ic_menu_align,
                label = Strings.get(this, "align_short", lang),
                onColor = "#5E5CE6".toColorInt(),
                // 정렬은 켜고 끄는 상태가 없는 동작 버튼이지만, 요청대로 항상 불 켜진 색으로 보여 준다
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
                // 바로 홈(앱) 이동도 상태가 없는 동작 버튼이지만, 요청대로 항상 불 켜진 색으로 보여 준다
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
        )

        // 5개 타일을 가로 1열로 균등 배치 (weight 1f)
        val tileRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val spacing = (8 * density).toInt()
        val tileHeight = (44 * density).toInt()

        for ((iconRes, _, label, onColor, isOn, onTap, _) in tileItems) {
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
            // 팝업 폭·글꼴 크기 설정과 한글/영문 라벨 길이에 따라 잘리지 않도록 8~10sp 사이에서 자동 축소
            TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                labelView, 8, 10, 1, TypedValue.COMPLEX_UNIT_SP,
            )
            tile.addView(
                labelView,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )

            val state = runCatching { isOn() }.getOrNull()
            tile.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 14 * density
                setColor(if (state == true) onColor else "#1E293B".toColorInt())
            }
            iconView.setColorFilter(
                when (state) {
                    true -> Color.WHITE
                    null -> "#CBD5E1".toColorInt()
                    else -> "#64748B".toColorInt()
                },
            )
            labelView.setTextColor(if (state == true) Color.WHITE else "#94A3B8".toColorInt())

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

        // Transparency Slider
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
            @Suppress("SetTextI18n") // percent readout: dynamic numeric, not translatable prose
            text = "$currentPercent%"
            setTextColor(Color.WHITE)
            textSize = 10.5f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 10f
                setStroke(2, "#475569".toColorInt())
                setColor("#1E293B".toColorInt())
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
            val params = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1.0f,
            )
            layoutParams = params
        }

        val tvSliderLabel = TextView(this).apply {
            text = if (isTransparent) Strings.get(this@FloatingOverlayService, "transparency_on", lang).trim() else Strings.get(this@FloatingOverlayService, "transparency_off", lang).trim()
            setTextColor(Color.WHITE)
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            width = labelWidth
            height = (36 * density).toInt()
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 10f
                setStroke(2, "#475569".toColorInt())
                setColor(if (isTransparent) "#0284C7".toColorInt() else "#1E293B".toColorInt())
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
                    (background as? GradientDrawable)?.let { bg ->
                        bg.setColor("#1E293B".toColorInt())
                        bg.setStroke(2, "#475569".toColorInt())
                    }
                    seekBar.isEnabled = false
                    seekBar.alpha = 0.4f
                    @Suppress("SetTextI18n") // fixed 100% readout: locale-neutral
                    tvTransValue.text = "100%"
                } else {
                    val restoreAlpha = lastNonTransparentAlpha.coerceIn(0.1f, 0.9f)
                    val restorePercent = (restoreAlpha * 100).toInt()
                    AppPrefs.setTransparencyAlpha(this@FloatingOverlayService, restoreAlpha)
                    text = Strings.get(this@FloatingOverlayService, "transparency_on", lang).trim()
                    (background as? GradientDrawable)?.let { bg ->
                        bg.setColor("#0284C7".toColorInt())
                        bg.setStroke(2, "#0284C7".toColorInt())
                    }
                    seekBar.isEnabled = true
                    seekBar.alpha = 1.0f
                    seekBar.progress = restorePercent
                    @Suppress("SetTextI18n") // percent readout: dynamic numeric, not translatable prose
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

                @Suppress("SetTextI18n") // percent readout: dynamic numeric, not translatable prose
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
                BaroAnalytics.logTransparencyChange(this@FloatingOverlayService, ((lastNonTransparentAlpha) * 100).toInt())
                popupDismissHandler.postDelayed(popupDismissRunnable, 5000)
            }
        })

        sliderRow.addView(tvSliderLabel)
        sliderRow.addView(seekBar)
        sliderRow.addView(tvTransValue)
        rootLayout.addView(sliderRow)

        // Button Size Slider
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
            setTextColor(Color.WHITE)
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            width = labelWidth
            height = (36 * density).toInt()
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 10f
                setStroke(2, "#475569".toColorInt())
                setColor("#1E293B".toColorInt())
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
            @Suppress("SetTextI18n") // px readout: dynamic numeric, not translatable prose
            text = "${currentSize}px"
            setTextColor(Color.WHITE)
            textSize = 10.5f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 10f
                setStroke(2, "#475569".toColorInt())
                setColor("#1E293B".toColorInt())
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
                    @Suppress("SetTextI18n") // px readout: dynamic numeric, not translatable prose
                    tvSizeValue.text = "${snapped}px"
                    AppPrefs.setSize(this@FloatingOverlayService, snapped)
                    updateAllButtonSizes()
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {
                    popupDismissHandler.removeCallbacks(popupDismissRunnable)
                }
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    BaroAnalytics.logIconSizeChange(this@FloatingOverlayService, AppPrefs.getSize(this@FloatingOverlayService))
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
            @Suppress("ClickableViewAccessibility") // outside-tap dismiss; no click semantics needed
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

        popupMenuView = fullScreenContainer
        isPopupMenuShowing = true
        windowManager.addView(fullScreenContainer, fullScreenContainer.layoutParams)
        applyTransparency()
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
        val now = System.currentTimeMillis()

        createMainFloatingButton(buttonSize)

        for (i in 0 until buttonCount) {
            if (!AppPrefs.isEnabled(this, i)) continue

            if (i >= 10) {
                val expiration = AppPrefs.getButtonExpiration(this, i)
                if (!AppPrefs.isTimeEntitlementActive(expiration, now)) continue
            }

            val (defaultX, defaultY) = Pair(100, 100 + (i + 1) * (buttonSize + 10))
            val (savedX, savedY) = AppPrefs.getPosition(this, i, defaultX, defaultY)

            val pkg = AppPrefs.getPackage(this, i)
            val groupIdx = AppPrefs.getButtonGroup(this, i)
            val strokeColor = getBorderColorForGroup(groupIdx)

            val backgroundDrawable = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 16f
                setStroke(4, strokeColor)
                setColor(0x88000000.toInt())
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
                setPadding(0, 0, 0, 0)
                tag = i
            }

            ensureNoOverlap(container.layoutParams as WindowManager.LayoutParams, buttonSize, container)

            val imageView = ImageView(this).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ).apply {
                    val imageMargin = (buttonSize * 0.04f).toInt()
                    setMargins(imageMargin, imageMargin, imageMargin, imageMargin)
                }
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setBackgroundColor(Color.TRANSPARENT)
                setPadding(0, 0, 0, 0)

                when (pkg) {
                    "ACTION_FLASHLIGHT" -> {
                        setImageResource(R.drawable.ic_flashlight)
                        if (FlashlightHelper.isTorchOn) {
                            setColorFilter("#FFD700".toColorInt()) // Yellow light ON
                        } else {
                            setColorFilter("#94A3B8".toColorInt()) // Gray light OFF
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
                            setColorFilter("#64748B".toColorInt())
                        } else {
                            setImageResource(R.drawable.ic_qs_volume)
                            setColorFilter("#FACC15".toColorInt())
                        }
                    }
                    "ACTION_WIFI" -> setImageResource(R.drawable.ic_qs_wifi)
                    "ACTION_BLUETOOTH" -> setImageResource(R.drawable.ic_qs_bluetooth)
                    "ACTION_GPS" -> setImageResource(R.drawable.ic_qs_location)
                    "ACTION_RINGER" -> setImageResource(R.drawable.ic_qs_ringer)
                    "ACTION_DARK_MODE" -> setImageResource(R.drawable.ic_qs_dark)
                    "ACTION_SYSTEM_PANEL" -> setImageResource(R.drawable.ic_qs_panel)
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
                setTextColor(if (pkg == "ACTION_VOLUME") "#FACC15".toColorInt() else Color.WHITE)
                textSize = dynamicTextSize
                setTypeface(null, Typeface.BOLD)
                setShadowLayer(10f, 2f, 2f, Color.BLACK)
                if (pkg == "ACTION_VOLUME") {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = 8f
                        setColor(0xCC0F172A.toInt())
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
                @Suppress("SetTextI18n") // stopwatch digits are locale-neutral
                textView.text = "00:00"
                }
                "ACTION_VOLUME" -> {
                textView.visibility = View.VISIBLE
                val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
                val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                val volPercent = (curVol * 100) / maxVol
                @Suppress("SetTextI18n") // percent badge: dynamic numeric, not translatable prose
                textView.text = "$volPercent%"
                }
            }

            var timerSeconds = 0
            var isTimerRunning = false
            val handler = Handler(Looper.getMainLooper())
            val timerRunnable = object : Runnable {
                override fun run() {
                    if (isTimerRunning) {
                        timerSeconds++
                        val mins = timerSeconds / 60
                        val secs = timerSeconds % 60
                        textView.text = String.format(java.util.Locale.getDefault(), "%02d:%02d", mins, secs)
                        handler.postDelayed(this, 1000)
                    }
                }
            }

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
                    @Suppress("SetTextI18n") // counter zero digit: locale-neutral
                    textView.text = "0"
                    BaroAnalytics.logCounterUse(this, "reset", 0)
                    showToast("카운터 리셋 완료!")
                } else if (pkg == "ACTION_STOPWATCH") {
                    isTimerRunning = false
                    handler.removeCallbacks(timerRunnable)
                    timerSeconds = 0
                    @Suppress("SetTextI18n") // stopwatch digits are locale-neutral
                    textView.text = "00:00"
                    BaroAnalytics.logStopwatchUse(this, "reset")
                    showToast("타이머 리셋 완료!")
                }
            }

            @Suppress("ClickableViewAccessibility") // drag-only handler; clicks go through setOnClickListener above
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
                                when (pkg) {
                                    "ACTION_FLASHLIGHT" -> {
                                        FlashlightHelper.toggle(this)
                                        BaroAnalytics.logFlashlightToggle(this, FlashlightHelper.isTorchOn)
                                        recreateFloatingButtons()
                                    }
                                    "ACTION_COUNTER" -> {
                                        val now = System.currentTimeMillis()
                                        val lastTap = lastCounterTapTimeMap[i] ?: 0L
                                        if (now - lastTap < 350L) {
                                            val currentVal = AppPrefs.getCounter(this, i)
                                            val newCount = (currentVal - 2).coerceAtLeast(0)
                                            AppPrefs.setCounter(this, i, newCount)
                                            textView.text = newCount.toString()
                                            BaroAnalytics.logCounterUse(this, "decrement", newCount)
                                            showToast("카운터 -1 (현재: $newCount)")
                                        } else {
                                            val count = AppPrefs.incrementCounter(this, i)
                                            textView.text = count.toString()
                                            BaroAnalytics.logCounterUse(this, "increment", count)
                                        }
                                        lastCounterTapTimeMap[i] = now
                                    }
                                    "ACTION_STOPWATCH" -> {
                                        isTimerRunning = !isTimerRunning
                                        if (isTimerRunning) {
                                            handler.post(timerRunnable)
                                            BaroAnalytics.logStopwatchUse(this, "start")
                                            showToast("타이머 시작")
                                        } else {
                                            handler.removeCallbacks(timerRunnable)
                                            BaroAnalytics.logStopwatchUse(this, "pause")
                                            showToast("타이머 정지")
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
                                    "ACTION_RINGER" -> {
                                        val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
                                        val lang = AppPrefs.getLanguage(this)
                                        when (audioManager.ringerMode) {
                                            AudioManager.RINGER_MODE_NORMAL -> {
                                                audioManager.ringerMode = AudioManager.RINGER_MODE_VIBRATE
                                                showToast(if (lang == "en") "Vibrate Mode" else "진동 모드")
                                            }
                                            AudioManager.RINGER_MODE_VIBRATE -> {
                                                audioManager.ringerMode = AudioManager.RINGER_MODE_SILENT
                                                showToast(if (lang == "en") "Silent Mode" else "무음 모드")
                                            }
                                            else -> {
                                                audioManager.ringerMode = AudioManager.RINGER_MODE_NORMAL
                                                showToast(if (lang == "en") "Ringing Mode" else "벨소리 모드")
                                            }
                                        }
                                        recreateFloatingButtons()
                                    }
                                    "ACTION_DARK_MODE" -> {
                                        val nightMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                                        val newMode = if (nightMode == Configuration.UI_MODE_NIGHT_YES) {
                                            AppCompatDelegate.MODE_NIGHT_NO
                                        } else {
                                            AppCompatDelegate.MODE_NIGHT_YES
                                        }
                                        AppCompatDelegate.setDefaultNightMode(newMode)
                                        val lang = AppPrefs.getLanguage(this)
                                        showToast(if (lang == "en") "Dark Mode Toggled" else "다크모드 토글됨")
                                    }
                                    else -> {
                                        if (pkg.isNullOrEmpty()) {
                                            showToast("지정된 앱이 없습니다. 메인 화면으로 이동합니다.")
                                            val launchIntent = Intent(this, MainActivity::class.java).apply {
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                                            }
                                            startActivity(launchIntent)
                                        } else {
                                            val launchIntent = packageManager.getLaunchIntentForPackage(pkg)
                                            if (launchIntent != null) {
                                                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                BaroAnalytics.logAppLaunch(this, pkg)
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
        resolveAllOverlaps(forcedButtonSize = buttonSize)
        applySubButtonsVisibility()
        applyTransparency()
        scheduleNextExpirationCheck()
    }

    private fun scheduleNextExpirationCheck() {
        expirationHandler.removeCallbacks(expirationRecheck)

        val now = System.currentTimeMillis()
        val buttonCount = AppPrefs.getButtonCount(this)
        val nextExpiration = (10 until buttonCount)
            .map { AppPrefs.getButtonExpiration(this, it) }
            .filter { AppPrefs.isTimeEntitlementActive(it, now) }
            .minOrNull()
            ?: return

        expirationHandler.postDelayed(expirationRecheck, (nextExpiration - now).coerceAtLeast(1L))
    }

    private fun recheckExpiredRewardButtons() {
        val now = System.currentTimeMillis()
        val buttonCount = AppPrefs.getButtonCount(this)
        val hasNewlyEligibleButton = (10 until buttonCount).any { index ->
            AppPrefs.isEnabled(this, index) &&
                AppPrefs.isTimeEntitlementActive(AppPrefs.getButtonExpiration(this, index), now) &&
                floatingViews.none { it.tag == index }
        }
        if (hasNewlyEligibleButton) {
            recreateFloatingButtons()
            return
        }

        val iterator = floatingViews.iterator()
        while (iterator.hasNext()) {
            val view = iterator.next()
            val index = view.tag as? Int ?: continue
            if (index >= 10 && !AppPrefs.isTimeEntitlementActive(AppPrefs.getButtonExpiration(this, index), now)) {
                try {
                    windowManager.removeView(view)
                } catch (_: Exception) {}
                iterator.remove()
            }
        }
        scheduleNextExpirationCheck()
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
                        child.textSize = (newSize * 0.15f).coerceIn(9f, 15f)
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

            for (childIndex in 0 until container.childCount) {
                when (val child = container.getChildAt(childIndex)) {
                    is ImageView -> {
                        val imageParams = child.layoutParams as? FrameLayout.LayoutParams ?: continue
                        val imageMargin = (newSize * 0.04f).toInt()
                        imageMargin.let {
                            imageParams.setMargins(it, it, it, it)
                        }
                        child.layoutParams = imageParams
                    }
                    is TextView -> child.textSize = getOverlayTextSize(newSize, pkg)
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Floating Overlay Service",
                NotificationManager.IMPORTANCE_LOW,
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }

        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("플로팅 앱 실행 중")
            .setContentText("화면에 플로팅 버튼이 표시되어 있습니다.")
            .setSmallIcon(R.drawable.ic_flashlight)
            .build()

        startForeground(1, notification)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        popupDismissHandler.removeCallbacks(popupDismissRunnable)
        expirationHandler.removeCallbacks(expirationRecheck)
        systemPanelDismissHandler.removeCallbacks(systemPanelDismissRunnable)
        if (clockChangeReceiverRegistered) {
            unregisterReceiver(clockChangeReceiver)
            clockChangeReceiverRegistered = false
        }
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
