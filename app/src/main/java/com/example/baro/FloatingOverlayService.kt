package com.example.baro

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlin.math.abs

class FloatingOverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private val floatingViews = mutableListOf<View>()
    private var mainButtonView: View? = null
    private var popupMenuView: View? = null
    private var volumeMenuView: View? = null
    private var guideOverlayView: AlignmentGuideView? = null
    private var isPopupMenuShowing = false
    private val lastCounterTapTimeMap = mutableMapOf<Int, Long>()

    private val popupDismissHandler = Handler(Looper.getMainLooper())
    private val popupDismissRunnable = Runnable { dismissPopupMenu() }

    private val volumeDismissHandler = Handler(Looper.getMainLooper())
    private val volumeDismissRunnable = Runnable { dismissVolumePopup() }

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
            color = Color.parseColor("#38BDF8") // Bright Sky Blue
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
        const val ACTION_UPDATE_SIZE = "com.example.baro.ACTION_UPDATE_SIZE"
        const val ACTION_UPDATE_BUTTONS = "com.example.baro.ACTION_UPDATE_BUTTONS"
        const val ACTION_UPDATE_SETTINGS = "com.example.baro.ACTION_UPDATE_SETTINGS"
        const val ACTION_RECHECK_EXPIRATIONS = "com.example.baro.ACTION_RECHECK_EXPIRATIONS"
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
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
            ContextCompat.RECEIVER_EXPORTED
        )
        clockChangeReceiverRegistered = true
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
                PixelFormat.TRANSLUCENT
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
        dismissVolumePopup()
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
            1 -> Color.parseColor("#EF4444") // Red for Group 1 (including BARO main icon)
            2 -> Color.parseColor("#FFD700") // Yellow for Group 2
            3 -> Color.parseColor("#3B82F6") // Blue for Group 3
            else -> Color.parseColor("#EF4444") // Default Red
        }
    }

    private fun updateAlignmentGuides(currentView: View, params: WindowManager.LayoutParams, buttonSize: Int) {
        val allViews = mutableListOf<View>()
        mainButtonView?.let { if (it != currentView) allViews.add(it) }
        for (v in floatingViews) {
            if (v != currentView && v.visibility == View.VISIBLE) allViews.add(v)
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
                        Pair(myRect.left, obs.top - buttonSize)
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
                        gp.y + sy + buttonSize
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
                            Pair(0, obs.top - buttonSize - gp.y)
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
            if (v.visibility == View.VISIBLE) {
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
        Toast.makeText(this, "그룹별로 모아서 아이콘이 정렬되었습니다!", Toast.LENGTH_SHORT).show()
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
                PixelFormat.TRANSLUCENT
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
                ViewGroup.LayoutParams.MATCH_PARENT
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
                            dismissVolumePopup()
                            val isGroupingActive = AppPrefs.isGroupingEnabled(this)
                            if (isGroupingActive && initialPositions.isNotEmpty()) {
                                val minX = initialPositions.values.minOf { it.first }
                                val maxXCoord = initialPositions.values.maxOf { it.first }
                                val minY = initialPositions.values.minOf { it.second }
                                val maxYCoord = initialPositions.values.maxOf { it.second }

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

    private fun resetVolumeDismissTimer() {
        volumeDismissHandler.removeCallbacks(volumeDismissRunnable)
        volumeDismissHandler.postDelayed(volumeDismissRunnable, 3000)
    }

    private fun showVolumePopup(anchorView: View, textView: TextView, imageView: ImageView) {
        dismissVolumePopup()

        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)

        val density = resources.displayMetrics.density
        val popupWidth = (240 * density).toInt()
        val popupHeight = (100 * density).toInt()

        val rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            minimumWidth = popupWidth
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 20f
                setStroke(2, Color.parseColor("#475569"))
                setColor(0xF40F172A.toInt())
            }
            setPadding(20, 16, 20, 16)
        }

        val label = TextView(this).apply {
            val volPercent = (curVol * 100) / maxVol
            text = "🔊 미디어 볼륨: ${volPercent}%"
            setTextColor(Color.WHITE)
            textSize = 12f
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        rootLayout.addView(label)

        val sliderRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = 12
            }
            layoutParams = params
        }

        val seekBar = SeekBar(this).apply {
            max = maxVol
            progress = curVol
            val params = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1.0f
            )
            layoutParams = params
        }

        fun updateVolUI(newVol: Int) {
            val newPercent = (newVol * 100) / maxVol
            label.text = "🔊 미디어 볼륨: ${newPercent}%"
            textView.text = "${newPercent}%"
            if (newVol == 0) {
                imageView.setImageResource(android.R.drawable.ic_lock_silent_mode)
            } else {
                imageView.setImageResource(android.R.drawable.ic_lock_silent_mode_off)
            }
            BaroAnalytics.logVolumeControlUse(this, newPercent)
        }

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progressVal: Int, fromUser: Boolean) {
                try {
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, progressVal, 0)
                } catch (_: Exception) {}
                updateVolUI(progressVal)
                resetVolumeDismissTimer()
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {
                volumeDismissHandler.removeCallbacks(volumeDismissRunnable)
            }
            override fun onStopTrackingTouch(sb: SeekBar?) {
                resetVolumeDismissTimer()
            }
        })

        // Styled (-) Volume Down Button with Vibrant Red/Rose Background
        val btnMinus = TextView(this).apply {
            text = "➖"
            textSize = 14f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 10f
                setStroke(2, Color.parseColor("#F87171"))
                setColor(Color.parseColor("#EF4444"))
            }
            setPadding(12, 6, 12, 6)
            setOnClickListener {
                resetVolumeDismissTimer()
                val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                val newVol = (current - 1).coerceAtLeast(0)
                try {
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, newVol, 0)
                } catch (_: Exception) {}
                seekBar.progress = newVol
                updateVolUI(newVol)
            }
        }

        // Styled (+) Volume Up Button with Vibrant Emerald/Green Background
        val btnPlus = TextView(this).apply {
            text = "➕"
            textSize = 14f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 10f
                setStroke(2, Color.parseColor("#34D399"))
                setColor(Color.parseColor("#10B981"))
            }
            setPadding(12, 6, 12, 6)
            setOnClickListener {
                resetVolumeDismissTimer()
                val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                val newVol = (current + 1).coerceAtMost(maxVol)
                try {
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, newVol, 0)
                } catch (_: Exception) {}
                seekBar.progress = newVol
                updateVolUI(newVol)
            }
        }

        sliderRow.addView(btnMinus)
        sliderRow.addView(seekBar)
        sliderRow.addView(btnPlus)
        rootLayout.addView(sliderRow)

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
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = 0
                y = 0
            }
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

                    if (rx < left || rx > right || ry < top || ry > bottom) {
                        dismissVolumePopup()
                        true
                    } else {
                        resetVolumeDismissTimer()
                        false
                    }
                } else {
                    false
                }
            }

            val containerParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                leftMargin = clampedX
                topMargin = clampedY
            }
            addView(rootLayout, containerParams)
        }

        volumeMenuView = fullScreenContainer
        windowManager.addView(fullScreenContainer, fullScreenContainer.layoutParams)
        resetVolumeDismissTimer()
    }

    private fun dismissVolumePopup() {
        volumeDismissHandler.removeCallbacks(volumeDismissRunnable)
        if (volumeMenuView != null) {
            try {
                windowManager.removeView(volumeMenuView)
            } catch (_: Exception) {}
            volumeMenuView = null
        }
    }

    private var lastNonTransparentAlpha = 0.5f

    private fun showPopupMenu(buttonSize: Int) {
        val lang = AppPrefs.getLanguage(this)
        val mainParams = mainButtonView?.layoutParams as? WindowManager.LayoutParams ?: return

        popupDismissHandler.removeCallbacks(popupDismissRunnable)
        popupDismissHandler.postDelayed(popupDismissRunnable, 5000)

        val rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 24f
                setStroke(2, Color.parseColor("#475569"))
                setColor(0xF40F172A.toInt())
            }
            setPadding(32, 28, 32, 28)
            setOnTouchListener { _, _ ->
                popupDismissHandler.removeCallbacks(popupDismissRunnable)
                popupDismissHandler.postDelayed(popupDismissRunnable, 5000)
                false
            }
        }

        val buttonRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val isSubVisible = AppPrefs.isSubButtonsVisible(this)
        val isLocked = AppPrefs.isPositionLocked(this)
        val isGrouped = AppPrefs.isGroupingEnabled(this)

        val btnSubToggle = createPopupButton(
            text = if (isSubVisible) Strings.get(this, "sub_on", lang) else Strings.get(this, "sub_off", lang),
            isActive = isSubVisible,
            activeColor = Color.parseColor("#0284C7")
        ) {
            val newVisible = !AppPrefs.isSubButtonsVisible(this)
            AppPrefs.setSubButtonsVisible(this, newVisible)
            applySubButtonsVisibility()
            BaroAnalytics.logSubButtonsVisibilityToggle(this, newVisible)
            dismissPopupMenu()
            Toast.makeText(this, if (newVisible) Strings.get(this, "sub_shown_toast", lang) else Strings.get(this, "sub_hidden_toast", lang), Toast.LENGTH_SHORT).show()
        }

        val btnLockToggle = createPopupButton(
            text = if (isLocked) Strings.get(this, "lock_on", lang) else Strings.get(this, "lock_off", lang),
            isActive = isLocked,
            activeColor = Color.parseColor("#DC2626")
        ) {
            val newLocked = !AppPrefs.isPositionLocked(this)
            AppPrefs.setPositionLocked(this, newLocked)
            BaroAnalytics.logPositionLockToggle(this, newLocked)
            dismissPopupMenu()
            recreateFloatingButtons()
            Toast.makeText(this, if (newLocked) Strings.get(this, "locked_toast", lang) else Strings.get(this, "unlocked_toast", lang), Toast.LENGTH_SHORT).show()
        }

        val btnGroupToggle = createPopupButton(
            text = if (isGrouped) Strings.get(this, "group_on", lang) else Strings.get(this, "group_off", lang),
            isActive = isGrouped,
            activeColor = Color.parseColor("#059669")
        ) {
            val newGrouped = !AppPrefs.isGroupingEnabled(this)
            AppPrefs.setGroupingEnabled(this, newGrouped)
            BaroAnalytics.logGroupToggle(this, newGrouped)
            dismissPopupMenu()
            Toast.makeText(this, if (newGrouped) Strings.get(this, "group_on_toast", lang) else Strings.get(this, "group_off_toast", lang), Toast.LENGTH_SHORT).show()
        }

        val btnAlign = createPopupButton(
            text = Strings.get(this, "align_icons_btn", lang),
            isActive = false,
            activeColor = Color.parseColor("#7C3AED")
        ) {
            alignAllIcons()
            BaroAnalytics.logAlignIcons(this)
            dismissPopupMenu()
        }

        val btnMainApp = createPopupButton(
            text = Strings.get(this, "go_main_app", lang),
            isActive = true,
            activeColor = Color.parseColor("#2563EB")
        ) {
            val launchIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            startActivity(launchIntent)
            dismissPopupMenu()
        }

        buttonRow.addView(btnSubToggle)
        buttonRow.addView(btnLockToggle)
        buttonRow.addView(btnGroupToggle)
        buttonRow.addView(btnAlign)
        buttonRow.addView(btnMainApp)
        rootLayout.addView(buttonRow)

        val density = resources.displayMetrics.density
        val (screenWidth, screenHeight) = getScreenSize()
        val popupWidth = (screenWidth * 0.88f).toInt().coerceIn(340, 1100)
        rootLayout.minimumWidth = popupWidth

        rootLayout.measure(
            View.MeasureSpec.makeMeasureSpec(popupWidth, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val popupW = rootLayout.measuredWidth
        val popupH = rootLayout.measuredHeight

        val labelWidth = (screenWidth * 0.32f).toInt().coerceIn(120, 180)

        // Transparency Slider
        val currentAlpha = AppPrefs.getTransparencyAlpha(this)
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
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = 28
            }
            layoutParams = params
        }

        val seekBar = SeekBar(this).apply {
            max = 100
            progress = currentPercent
            isEnabled = isTransparent
            alpha = if (isTransparent) 1.0f else 0.4f
            val params = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1.0f
            )
            layoutParams = params
        }

        val tvSliderLabel = TextView(this).apply {
            text = if (isTransparent) "${Strings.get(this@FloatingOverlayService, "transparency_on", lang)}${currentPercent}%" else Strings.get(this@FloatingOverlayService, "transparency_off", lang)
            setTextColor(Color.WHITE)
            textSize = 11f
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            width = labelWidth
            height = (36 * density).toInt()
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 10f
                setStroke(2, if (isTransparent) Color.parseColor("#34D399") else Color.parseColor("#475569"))
                setColor(if (isTransparent) Color.parseColor("#059669") else Color.parseColor("#1E293B"))
            }
            setPadding(8, 2, 8, 2)
            val params = LinearLayout.LayoutParams(
                labelWidth,
                ViewGroup.LayoutParams.WRAP_CONTENT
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
                    text = Strings.get(this@FloatingOverlayService, "transparency_off", lang)
                    (background as? GradientDrawable)?.let { bg ->
                        bg.setColor(Color.parseColor("#1E293B"))
                        bg.setStroke(2, Color.parseColor("#475569"))
                    }
                    seekBar.isEnabled = false
                    seekBar.alpha = 0.4f
                } else {
                    val restoreAlpha = lastNonTransparentAlpha.coerceIn(0.1f, 0.9f)
                    val restorePercent = (restoreAlpha * 100).toInt()
                    AppPrefs.setTransparencyAlpha(this@FloatingOverlayService, restoreAlpha)
                    text = "${Strings.get(this@FloatingOverlayService, "transparency_on", lang)}${restorePercent}%"
                    (background as? GradientDrawable)?.let { bg ->
                        bg.setColor(Color.parseColor("#059669"))
                        bg.setStroke(2, Color.parseColor("#34D399"))
                    }
                    seekBar.isEnabled = true
                    seekBar.alpha = 1.0f
                    seekBar.progress = restorePercent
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

                tvSliderLabel.text = "${Strings.get(this@FloatingOverlayService, "transparency_on", lang)}${clamped}%"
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
        rootLayout.addView(sliderRow)

        // Button Size Slider
        val currentSize = AppPrefs.getSize(this)
        val sizeSliderRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = 28
            }
            layoutParams = params
        }

        val tvSizeLabel = TextView(this).apply {
            text = "${Strings.get(this@FloatingOverlayService, "icon_size_label", lang)}${currentSize}px"
            setTextColor(Color.WHITE)
            textSize = 11.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            width = labelWidth
            height = (36 * density).toInt()
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 10f
                setStroke(2, Color.parseColor("#475569"))
                setColor(Color.parseColor("#1E293B"))
            }
            setPadding(8, 2, 8, 2)
            val params = LinearLayout.LayoutParams(
                labelWidth,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                rightMargin = 12
            }
            layoutParams = params
        }

        val sizeSeekBar = SeekBar(this).apply {
            max = 100
            progress = ((currentSize - 100).toFloat() / 100f * 100f).toInt().coerceIn(0, 100)
            val params = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1.0f
            )
            layoutParams = params
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progressVal: Int, fromUser: Boolean) {
                    popupDismissHandler.removeCallbacks(popupDismissRunnable)
                    popupDismissHandler.postDelayed(popupDismissRunnable, 5000)

                    val newSize = (100 + (progressVal / 100f) * 100f).toInt().coerceIn(100, 200)
                    val snapped = (Math.round(newSize / 20f) * 20).toInt().coerceIn(100, 200)
                    tvSizeLabel.text = "${Strings.get(this@FloatingOverlayService, "icon_size_label", lang)}${snapped}px"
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
        rootLayout.addView(sizeSliderRow)

        val clampedX = mainParams.x.coerceIn(10, (screenWidth - popupW - 10).coerceAtLeast(10))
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
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = 0
                y = 0
            }
            setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_DOWN) {
                    val location = intArrayOf(0, 0)
                    rootLayout.getLocationOnScreen(location)
                    val rx = event.rawX
                    val ry = event.rawY
                    val left = location[0].toFloat()
                    val top = location[1].toFloat()
                    val right = left + popupW
                    val bottom = top + popupH

                    if (rx < left || rx > right || ry < top || ry > bottom) {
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
                FrameLayout.LayoutParams.WRAP_CONTENT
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

    private fun createPopupButton(text: String, isActive: Boolean, activeColor: Int, onClick: () -> Unit): View {
        val bgColor = if (isActive) activeColor else Color.parseColor("#1E293B")
        val strokeColor = if (isActive) Color.parseColor("#34D399") else Color.parseColor("#475569")

        val density = resources.displayMetrics.density
        val fixedHeight = (42 * density).toInt()

        val button = TextView(this).apply {
            this.text = text
            setTextColor(Color.WHITE)
            textSize = 9f
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            maxLines = 1
            height = fixedHeight
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 12f
                setStroke(2, strokeColor)
                setColor(bgColor)
            }
            setPadding(2, 2, 2, 2)
            val params = LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1.0f
            ).apply {
                setMargins(2, 0, 2, 0)
            }
            layoutParams = params
            setOnClickListener {
                popupDismissHandler.removeCallbacks(popupDismissRunnable)
                onClick()
            }
        }
        return button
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
                    PixelFormat.TRANSLUCENT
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
                    ViewGroup.LayoutParams.MATCH_PARENT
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
                            setColorFilter(Color.parseColor("#FFD700")) // Yellow light ON
                        } else {
                            setColorFilter(Color.parseColor("#94A3B8")) // Gray light OFF
                        }
                    }
                    "ACTION_COUNTER" -> setImageDrawable(null)
                    "ACTION_STOPWATCH" -> setImageDrawable(null)
                    "ACTION_VOLUME" -> {
                        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                        val volPercent = (curVol * 100) / maxVol
                        if (volPercent == 0) {
                            setImageResource(android.R.drawable.ic_lock_silent_mode)
                        } else {
                            setImageResource(android.R.drawable.ic_lock_silent_mode_off)
                        }
                    }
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
                    Gravity.CENTER
                )
                setTextColor(if (pkg == "ACTION_VOLUME") Color.parseColor("#FACC15") else Color.WHITE)
                textSize = dynamicTextSize
                setTypeface(null, android.graphics.Typeface.BOLD)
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

            if (pkg == "ACTION_COUNTER") {
                textView.visibility = View.VISIBLE
                val currentCount = AppPrefs.getCounter(this, i)
                textView.text = currentCount.toString()
            } else if (pkg == "ACTION_STOPWATCH") {
                textView.visibility = View.VISIBLE
                textView.text = "00:00"
            } else if (pkg == "ACTION_VOLUME") {
                textView.visibility = View.VISIBLE
                val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                val volPercent = (curVol * 100) / maxVol
                textView.text = "${volPercent}%"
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
                        textView.text = String.format("%02d:%02d", mins, secs)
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
                    AppPrefs.setCounter(this@FloatingOverlayService, i, 0)
                    textView.text = "0"
                    BaroAnalytics.logCounterUse(this@FloatingOverlayService, "reset", 0)
                    Toast.makeText(this@FloatingOverlayService, "카운터 리셋 완료!", Toast.LENGTH_SHORT).show()
                } else if (pkg == "ACTION_STOPWATCH") {
                    isTimerRunning = false
                    handler.removeCallbacks(timerRunnable)
                    timerSeconds = 0
                    textView.text = "00:00"
                    BaroAnalytics.logStopwatchUse(this@FloatingOverlayService, "reset")
                    Toast.makeText(this@FloatingOverlayService, "타이머 리셋 완료!", Toast.LENGTH_SHORT).show()
                }
            }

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
                                dismissVolumePopup()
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
                                            Toast.makeText(this, "카운터 -1 (현재: ${newCount})", Toast.LENGTH_SHORT).show()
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
                                            Toast.makeText(this, "타이머 시작", Toast.LENGTH_SHORT).show()
                                        } else {
                                            handler.removeCallbacks(timerRunnable)
                                            BaroAnalytics.logStopwatchUse(this, "pause")
                                            Toast.makeText(this, "타이머 정지", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                    "ACTION_VOLUME" -> {
                                        showVolumePopup(v, textView, imageView)
                                    }
                                    else -> {
                                        if (pkg.isNullOrEmpty()) {
                                            Toast.makeText(this, "지정된 앱이 없습니다. 메인 화면으로 이동합니다.", Toast.LENGTH_SHORT).show()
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
        if (isPopupMenuShowing) {
            dismissPopupMenu()
        }
        applySubButtonsVisibility()
        applyTransparency()
    }

    private fun startForegroundService() {
        val channelId = "floating_overlay_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Floating Overlay Service",
                NotificationManager.IMPORTANCE_LOW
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
        popupDismissHandler.removeCallbacks(popupDismissRunnable)
        expirationHandler.removeCallbacks(expirationRecheck)
        volumeDismissHandler.removeCallbacks(volumeDismissRunnable)
        if (clockChangeReceiverRegistered) {
            unregisterReceiver(clockChangeReceiver)
            clockChangeReceiverRegistered = false
        }
        removeGuideOverlay()
        removeAllButtons()
        super.onDestroy()
    }
}
