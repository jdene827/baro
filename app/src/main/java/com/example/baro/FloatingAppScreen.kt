package com.example.baro

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.baro.ui.theme.*
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import java.lang.ref.WeakReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun BentoCard(
    modifier: Modifier = Modifier,
    containerColor: Color = SurfaceCard,
    borderColor: Color = BorderStrokeColor,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        shape = RoundedCornerShape(BentoCornerCard),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(BentoSpacing),
            content = content
        )
    }
}

@Composable
fun BentoButton(
    text: String,
    onClick: Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = AccentBlue,
    textColor: Color = Color.White
) {
    Surface(
        onClick = { onClick },
        shape = RoundedCornerShape(BentoCornerButton),
        color = containerColor,
        modifier = modifier.height(48.dp)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().padding(horizontal = BentoSpacing)) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                color = textColor
            )
        }
    }
}

@Composable
fun BentoChip(
    text: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    selectedColor: Color = AccentCyan,
    unselectedColor: Color = SurfaceElevated
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(BentoCornerChip),
        color = if (isSelected) selectedColor else unselectedColor,
        border = BorderStroke(1.dp, if (isSelected) selectedColor else BorderStrokeColor),
        modifier = Modifier.height(32.dp)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = BentoHalfSpacing)) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal),
                color = if (isSelected) Color.Black else TextPrimary
            )
        }
    }
}

private val IOSBackground = SurfaceBase
private val IOSCardBackground = SurfaceCard
private val IOSCardBorder = BorderStrokeColor
private val IOSBlue = AccentBlue
private val IOSGreen = Color(0xFF10B981)
private val IOSRed = Color(0xFFFF453A)
private val IOSOrange = Color(0xFFFF9F0A)
private val IOSIndigo = AccentSky
private val IOSSubText = TextSecondary

data class AppInfo(
    val appName: String,
    val packageName: String,
    val icon: Drawable?
)

private data class PickerAction(
    val icon: String,
    val title: String,
    val desc: String,
    val onClick: () -> Unit
)

const val BANNER_AD_UNIT_ID = "ca-app-pub-1638720085697677/8191783887"
const val REWARDED_AD_UNIT_ID = "ca-app-pub-1638720085697677/7263126854"

private const val TEST_BANNER_AD_UNIT_ID = "ca-app-pub-1638720085697677/8191783887"
private const val TEST_REWARDED_AD_UNIT_ID = "ca-app-pub-1638720085697677/7263126854"

private val ACTIVE_BANNER_AD_UNIT_ID =
    if (BuildConfig.USE_TEST_ADS) TEST_BANNER_AD_UNIT_ID else BANNER_AD_UNIT_ID

private val ACTIVE_REWARDED_AD_UNIT_ID =
    if (BuildConfig.USE_TEST_ADS) TEST_REWARDED_AD_UNIT_ID else REWARDED_AD_UNIT_ID

fun drawableToBitmap(drawable: Drawable): android.graphics.Bitmap {
    if (drawable is android.graphics.drawable.BitmapDrawable) {
        return drawable.bitmap
    }
    val bitmap = android.graphics.Bitmap.createBitmap(
        drawable.intrinsicWidth.coerceAtLeast(1),
        drawable.intrinsicHeight.coerceAtLeast(1),
        android.graphics.Bitmap.Config.ARGB_8888
    )
    val canvas = android.graphics.Canvas(bitmap)
    drawable.setBounds(0, 0, canvas.width, canvas.height)
    drawable.draw(canvas)
    return bitmap
}

fun isServiceRunning(context: Context, serviceClass: Class<*>): Boolean {
    if (serviceClass == FloatingOverlayService::class.java) {
        return FloatingOverlayService.isRunning()
    }
    return false
}

fun updateServiceButtons(context: Context) {
    if (isServiceRunning(context, FloatingOverlayService::class.java)) {
        val updateIntent = Intent(context, FloatingOverlayService::class.java).apply {
            action = FloatingOverlayService.ACTION_UPDATE_BUTTONS
        }
        context.startService(updateIntent)
    }
}

private object RewardedAdManager {
    private data class Request(
        val activityReference: WeakReference<Activity>,
        val onRewardEarned: () -> Unit,
        val onFinished: () -> Unit
    )

    private var cachedAd: RewardedAd? = null
    private var isLoading = false
    private var isShowing = false
    private var pendingRequest: Request? = null
    private var applicationContext: Context? = null

    fun show(context: Context, onRewardEarned: () -> Unit, onFinished: () -> Unit) {
        val activity = context as? Activity
        if (activity == null || isShowing || pendingRequest != null) {
            if (activity == null) onFinished()
            return
        }
        applicationContext = context.applicationContext
        val request = Request(WeakReference(activity), onRewardEarned, onFinished)
        val ad = cachedAd
        if (ad != null) {
            cachedAd = null
            present(ad, request)
        } else {
            pendingRequest = request
            loadAd()
        }
    }

    private fun loadAd() {
        val context = applicationContext ?: return
        if (isLoading || cachedAd != null) return
        isLoading = true
        RewardedAd.load(context, ACTIVE_REWARDED_AD_UNIT_ID, AdRequest.Builder().build(),
            object : RewardedAdLoadCallback() {
                override fun onAdLoaded(ad: RewardedAd) {
                    isLoading = false
                    val request = pendingRequest
                    if (request != null) {
                        pendingRequest = null
                        present(ad, request)
                    } else cachedAd = ad
                }
                override fun onAdFailedToLoad(error: LoadAdError) {
                    isLoading = false
                    val request = pendingRequest
                    if (request != null) {
                        pendingRequest = null
                        Toast.makeText(context, "보상형 광고를 불러오지 못했습니다. 다시 시도해 주세요.", Toast.LENGTH_SHORT).show()
                        request.onFinished()
                    }
                }
            })
    }

    private fun present(ad: RewardedAd, request: Request) {
        val activity = request.activityReference.get()
        if (activity == null) {
            request.onFinished()
            return
        }
        isShowing = true
        var didFinish = false
        fun finish(reloadNextAd: Boolean) {
            if (didFinish) return
            didFinish = true
            isShowing = false
            request.onFinished()
            if (reloadNextAd) loadAd()
        }
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() { finish(reloadNextAd = true) }
            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                Toast.makeText(activity, "보상형 광고를 표시하지 못했습니다.", Toast.LENGTH_SHORT).show()
                finish(reloadNextAd = true)
            }
        }
        try {
            ad.show(activity) { request.onRewardEarned() }
        } catch (_: RuntimeException) {
            Toast.makeText(activity, "보상형 광고를 표시하지 못했습니다.", Toast.LENGTH_SHORT).show()
            finish(reloadNextAd = true)
        }
    }
}

fun showRewardedAd(context: Context, onRewardEarned: () -> Unit, onAdClosed: () -> Unit) {
    RewardedAdManager.show(context, onRewardEarned, onAdClosed)
}

@Composable
fun GoogleAdBanner(position: String) {
    val context = LocalContext.current
    val currentAdUnitId = ACTIVE_BANNER_AD_UNIT_ID
    val adView = remember(currentAdUnitId) {
        AdView(context).apply {
            adUnitId = currentAdUnitId
            val density = context.resources.displayMetrics.density
            val adWidth = (context.resources.displayMetrics.widthPixels / density).toInt()
            setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(context, if (adWidth > 0) adWidth else 320))
        }
    }
    DisposableEffect(adView) {
        adView.loadAd(AdRequest.Builder().build())
        onDispose { adView.destroy() }
    }
    AndroidView(factory = { adView }, modifier = Modifier.fillMaxWidth().wrapContentHeight())
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FloatingAppScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var selectedTab by rememberSaveable { mutableStateOf(0) }

    var hasPermission by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Settings.canDrawOverlays(context)
            } else {
                true
            }
        )
    }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }

    var isServiceActive by remember {
        mutableStateOf(isServiceRunning(context, FloatingOverlayService::class.java))
    }

    var isSubButtonsVisible by remember { mutableStateOf(AppPrefs.isSubButtonsVisible(context)) }
    var isTransparentMode by remember { mutableStateOf(AppPrefs.isTransparentMode(context)) }
    var transparencyAlpha by remember { mutableStateOf(AppPrefs.getTransparencyAlpha(context)) }
    var isPositionLocked by remember { mutableStateOf(AppPrefs.isPositionLocked(context)) }
    var isGroupingOn by remember { mutableStateOf(AppPrefs.isGroupingEnabled(context)) }
    var currentLang by remember { mutableStateOf(AppPrefs.getLanguage(context)) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        hasCameraPermission = isGranted
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    hasPermission = Settings.canDrawOverlays(context)
                }
                hasCameraPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                isServiceActive = isServiceRunning(context, FloatingOverlayService::class.java)
                isSubButtonsVisible = AppPrefs.isSubButtonsVisible(context)
                isTransparentMode = AppPrefs.isTransparentMode(context)
                transparencyAlpha = AppPrefs.getTransparencyAlpha(context)
                isPositionLocked = AppPrefs.isPositionLocked(context)
                isGroupingOn = AppPrefs.isGroupingEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    var selectedButtonIndex by remember { mutableStateOf<Int?>(null) }
    var refreshTrigger by remember { mutableStateOf(0) }
    var draggedIndex by remember { mutableStateOf<Int?>(null) }
    var draggingOffsetY by remember { mutableFloatStateOf(0f) }
    val cardHeightPx = with(LocalDensity.current) { 140.dp.toPx() }
    val listState = rememberLazyListState()
    var buttonCount by remember { mutableStateOf(AppPrefs.getButtonCount(context)) }

    LaunchedEffect(draggedIndex, draggingOffsetY) {
        val current = draggedIndex ?: return@LaunchedEffect
        while (draggedIndex != null) {
            val layoutInfo = listState.layoutInfo
            val viewportHeight = layoutInfo.viewportSize.height
            val draggedItem = layoutInfo.visibleItemsInfo.find { it.index == current }

            if (draggedItem != null && viewportHeight > 0) {
                val itemTop = draggedItem.offset
                val itemBottom = draggedItem.offset + draggedItem.size
                val edgeThreshold = 120

                if (itemTop < edgeThreshold && current > 0) {
                    listState.scrollBy(-18f)
                    delay(12)
                } else if (itemBottom > viewportHeight - edgeThreshold && current < buttonCount - 1) {
                    listState.scrollBy(18f)
                    delay(12)
                } else {
                    delay(50)
                }
            } else {
                delay(50)
            }
        }
    }

    var installedApps by remember { mutableStateOf<List<AppInfo>>(emptyList()) }
    
    var buttonPackages by remember {
        mutableStateOf(
            List(buttonCount) { i -> AppPrefs.getPackage(context, i) }
        )
    }
    var buttonEnabledStates by remember {
        mutableStateOf(
            List(buttonCount) { i -> AppPrefs.isEnabled(context, i) }
        )
    }

    var buttonSizeVal by remember { mutableStateOf(AppPrefs.getSize(context)) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            val success = runCatching {
                val jsonStr = SettingsBackup.exportJson(context)
                context.contentResolver.openOutputStream(uri)?.use { os ->
                    os.write(jsonStr.toByteArray(Charsets.UTF_8))
                }
            }.isSuccess
            if (success) {
                Toast.makeText(context, Strings.get(context, "backup_export_ok", currentLang), Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, Strings.get(context, "backup_export_fail", currentLang), Toast.LENGTH_SHORT).show()
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val raw = runCatching {
                context.contentResolver.openInputStream(uri)?.use { inputStream ->
                    val bytes = inputStream.readBytes()
                    if (bytes.size > 256 * 1024) null else String(bytes, Charsets.UTF_8)
                }
            }.getOrNull()

            if (raw == null) {
                Toast.makeText(context, Strings.get(context, "backup_import_fail", currentLang), Toast.LENGTH_SHORT).show()
            } else {
                when (val result = SettingsBackup.importJson(context, raw)) {
                    is SettingsBackup.ImportResult.Success -> {
                        currentLang = AppPrefs.getLanguage(context)
                        buttonCount = AppPrefs.getButtonCount(context)
                        buttonPackages = List(buttonCount) { AppPrefs.getPackage(context, it) }
                        buttonEnabledStates = List(buttonCount) { AppPrefs.isEnabled(context, it) }
                        isPositionLocked = AppPrefs.isPositionLocked(context)
                        isGroupingOn = AppPrefs.isGroupingEnabled(context)
                        isSubButtonsVisible = AppPrefs.isSubButtonsVisible(context)
                        isTransparentMode = AppPrefs.isTransparentMode(context)
                        transparencyAlpha = AppPrefs.getTransparencyAlpha(context)
                        buttonSizeVal = AppPrefs.getSize(context)
                        refreshTrigger++
                        updateServiceButtons(context)
                        if (result.skippedButtons > 0) {
                            val msg = String.format(Strings.get(context, "backup_import_limited", currentLang), result.appliedButtons)
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        } else {
                            Toast.makeText(context, Strings.get(context, "backup_import_ok", currentLang), Toast.LENGTH_SHORT).show()
                        }
                    }
                    is SettingsBackup.ImportResult.NotBaroFile -> {
                        Toast.makeText(context, Strings.get(context, "backup_import_not_baro", currentLang), Toast.LENGTH_SHORT).show()
                    }
                    is SettingsBackup.ImportResult.UnsupportedVersion -> {
                        Toast.makeText(context, Strings.get(context, "backup_import_newer", currentLang), Toast.LENGTH_SHORT).show()
                    }
                    is SettingsBackup.ImportResult.ReadError -> {
                        Toast.makeText(context, Strings.get(context, "backup_import_fail", currentLang), Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    var isWatchingAd by remember { mutableStateOf(false) }
    var showExitDialog by remember { mutableStateOf(false) }
    var pendingUpdateInfo by remember { mutableStateOf<Pair<com.google.android.play.core.appupdate.AppUpdateInfo, com.google.android.play.core.appupdate.AppUpdateManager>?>(null) }

    LaunchedEffect(Unit) {
        val activity = context as? Activity
        if (activity != null) {
            InAppUpdateManager.checkForFlexibleUpdate(activity) { info, manager ->
                pendingUpdateInfo = Pair(info, manager)
            }
        }
    }

    androidx.activity.compose.BackHandler {
        showExitDialog = true
    }

    if (pendingUpdateInfo != null) {
        val (info, manager) = pendingUpdateInfo!!
        AlertDialog(
            onDismissRequest = {
                InAppUpdateManager.recordPromptDismissed(context)
                pendingUpdateInfo = null
            },
            containerColor = IOSCardBackground,
            shape = RoundedCornerShape(24.dp),
            title = { Text(Strings.get(context, "update_title", currentLang), color = Color.White, fontWeight = FontWeight.Bold) },
            text = { Text(Strings.get(context, "update_msg", currentLang), color = IOSSubText) },
            confirmButton = {
                TextButton(onClick = {
                    val activity = context as? Activity
                    if (activity != null) {
                        InAppUpdateManager.startFlexibleUpdate(activity, info, manager)
                    }
                    pendingUpdateInfo = null
                }) {
                    Text(Strings.get(context, "update_btn", currentLang), color = IOSBlue, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    InAppUpdateManager.recordPromptDismissed(context)
                    pendingUpdateInfo = null
                }) {
                    Text(Strings.get(context, "later_btn", currentLang), color = IOSSubText)
                }
            }
        )
    }

    if (showExitDialog) {
        AlertDialog(
            onDismissRequest = { showExitDialog = false },
            containerColor = IOSCardBackground,
            shape = RoundedCornerShape(24.dp),
            title = { Text(Strings.get(context, "exit_title", currentLang), color = Color.White, fontWeight = FontWeight.Bold) },
            text = { Text(Strings.get(context, "exit_msg", currentLang), color = IOSSubText) },
            confirmButton = {
                TextButton(onClick = {
                    showExitDialog = false
                    val serviceIntent = Intent(context, FloatingOverlayService::class.java)
                    context.stopService(serviceIntent)
                    (context as? Activity)?.finish()
                }) {
                    Text(Strings.get(context, "exit_btn", currentLang), color = IOSRed, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showExitDialog = false }) {
                    Text(Strings.get(context, "cancel", currentLang), color = IOSBlue)
                }
            }
        )
    }

    var isAppsLoading by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        launch(Dispatchers.IO) {
            MobileAds.initialize(context)
            val pm = context.packageManager
            val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(mainIntent, 0)
            }
            val apps = resolveInfos.mapNotNull { resolveInfo ->
                val appName = resolveInfo.loadLabel(pm).toString()
                val packageName = resolveInfo.activityInfo.packageName
                AppInfo(appName, packageName, null)
            }.distinctBy { it.packageName }.sortedBy { it.appName }

            withContext(Dispatchers.Main) {
                installedApps = apps
                isAppsLoading = false
            }
        }
    }

    Scaffold(
        containerColor = IOSBackground,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = IOSBackground,
                    titleContentColor = Color.White
                ),
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_launcher_foreground),
                            contentDescription = null,
                            modifier = Modifier.size(32.dp)
                        )
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "BARO",
                                    style = MaterialTheme.typography.titleLarge.copy(
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 2.sp
                                    ),
                                    color = Color.White
                                )
                                Surface(
                                    color = IOSBlue,
                                    shape = RoundedCornerShape(4.dp)
                                ) {
                                    Text(
                                        text = Strings.get(context, "badge_text"),
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            Text(
                                text = Strings.get(context, "app_description"),
                                style = MaterialTheme.typography.labelSmall,
                                color = IOSSubText
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            Column {
                GoogleAdBanner("하단")
                NavigationBar(
                    containerColor = IOSCardBackground,
                    tonalElevation = 0.dp
                ) {
                    NavigationBarItem(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        icon = { Text("📱", fontSize = 20.sp) },
                        label = { Text(Strings.get(context, "tab_buttons", currentLang)) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Color.White,
                            selectedTextColor = IOSBlue,
                            unselectedIconColor = TextSecondary,
                            unselectedTextColor = TextSecondary,
                            indicatorColor = IOSCardBorder
                        )
                    )
                    NavigationBarItem(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        icon = { Text("⚙️", fontSize = 20.sp) },
                        label = { Text(Strings.get(context, "tab_settings", currentLang)) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Color.White,
                            selectedTextColor = IOSBlue,
                            unselectedIconColor = TextSecondary,
                            unselectedTextColor = TextSecondary,
                            indicatorColor = IOSCardBorder
                        )
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .background(IOSBackground)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (selectedTab == 0) {
                if (!hasPermission) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = IOSRed.copy(alpha = 0.2f),
                        border = BorderStroke(1.dp, IOSRed),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = Strings.get(context, "permission_title", currentLang),
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold
                            )
                            Surface(
                                onClick = {
                                    val intent = Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:${context.packageName}")
                                    )
                                    context.startActivity(intent)
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = IOSRed
                            ) {
                                Text(
                                    text = Strings.get(context, "permission_btn", currentLang),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                Surface(
                    onClick = {
                        val serviceIntent = Intent(context, FloatingOverlayService::class.java)
                        if (isServiceActive) {
                            context.stopService(serviceIntent)
                            isServiceActive = false
                        } else {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(context)) {
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                )
                                context.startActivity(intent)
                            } else {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    context.startForegroundService(serviceIntent)
                                } else {
                                    context.startService(serviceIntent)
                                }
                                isServiceActive = true
                            }
                        }
                    },
                    shape = RoundedCornerShape(20.dp),
                    color = if (isServiceActive) IOSGreen else IOSRed,
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Text(
                            text = if (isServiceActive) Strings.get(context, "running", currentLang) else Strings.get(context, "stopped", currentLang),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White
                        )
                    }
                }

                Surface(
                    onClick = {
                        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                            addCategory(Intent.CATEGORY_HOME)
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                        context.startActivity(homeIntent)
                    },
                    shape = RoundedCornerShape(20.dp),
                    color = IOSCardBackground,
                    border = BorderStroke(1.dp, IOSCardBorder),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Text(
                            text = Strings.get(context, "go_home", currentLang),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = IOSBlue
                        )
                    }
                }

                val countLabel = if (currentLang == "en") {
                    "${Strings.get(context, "button_settings", currentLang)} (${buttonCount})"
                } else {
                    "${Strings.get(context, "button_settings", currentLang)} (${buttonCount}${Strings.get(context, "count_suffix", currentLang)})"
                }
                Text(
                    text = countLabel.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.sp, fontWeight = FontWeight.Bold),
                    color = IOSSubText,
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp)
                )

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(buttonCount, key = { it }) { index ->
                        val isBeingDragged = draggedIndex == index
                        val offsetY = if (isBeingDragged) draggingOffsetY else 0f

                        ButtonRowItem(
                            index = index,
                            pkg = buttonPackages.getOrNull(index),
                            isEnabled = buttonEnabledStates.getOrNull(index) ?: true,
                            canDelete = buttonCount > 1,
                            refreshTrigger = refreshTrigger,
                            currentLang = currentLang,
                            isDragging = isBeingDragged,
                            dragOffsetY = offsetY,
                            modifier = Modifier
                                .zIndex(if (isBeingDragged) 10f else 1f)
                                .graphicsLayer {
                                    translationY = offsetY
                                    scaleX = if (isBeingDragged) 1.02f else 1f
                                    scaleY = if (isBeingDragged) 1.02f else 1f
                                }
                                .pointerInput(index) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            draggedIndex = index
                                            draggingOffsetY = 0f
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            draggingOffsetY += dragAmount.y

                                            val current = draggedIndex ?: return@detectDragGesturesAfterLongPress
                                            val cardH = cardHeightPx + 10.dp.toPx()

                                            if (draggingOffsetY < -cardH * 0.45f && current > 0) {
                                                val target = current - 1
                                                AppPrefs.moveButton(context, current, target)
                                                buttonPackages = List(buttonCount) { i -> AppPrefs.getPackage(context, i) }
                                                buttonEnabledStates = List(buttonCount) { i -> AppPrefs.isEnabled(context, i) }
                                                draggedIndex = target
                                                draggingOffsetY += cardH
                                                refreshTrigger++
                                            } else if (draggingOffsetY > cardH * 0.45f && current < buttonCount - 1) {
                                                val target = current + 1
                                                AppPrefs.moveButton(context, current, target)
                                                buttonPackages = List(buttonCount) { i -> AppPrefs.getPackage(context, i) }
                                                buttonEnabledStates = List(buttonCount) { i -> AppPrefs.isEnabled(context, i) }
                                                draggedIndex = target
                                                draggingOffsetY -= cardH
                                                refreshTrigger++
                                            }
                                        },
                                        onDragEnd = {
                                            draggedIndex = null
                                            draggingOffsetY = 0f
                                            updateServiceButtons(context)
                                        },
                                        onDragCancel = {
                                            draggedIndex = null
                                            draggingOffsetY = 0f
                                            updateServiceButtons(context)
                                        }
                                    )
                                },
                            onSelectClick = { selectedButtonIndex = index },
                            onToggleEnabled = { enabled ->
                                AppPrefs.setEnabled(context, index, enabled)
                                buttonEnabledStates = List(buttonCount) { i -> AppPrefs.isEnabled(context, i) }
                                updateServiceButtons(context)
                            },
                            onDeleteClick = {
                                AppPrefs.deleteButton(context, index)
                                buttonCount = AppPrefs.getButtonCount(context)
                                buttonPackages = List(buttonCount) { i -> AppPrefs.getPackage(context, i) }
                                buttonEnabledStates = List(buttonCount) { i -> AppPrefs.isEnabled(context, i) }
                                refreshTrigger++
                                updateServiceButtons(context)
                            }
                        )
                    }

                    item {
                        Spacer(modifier = Modifier.height(2.dp))
                        if (buttonCount < 3) {
                            Surface(
                                onClick = {
                                    val newCount = AppPrefs.addFreeButton(context)
                                    buttonCount = newCount
                                    buttonPackages = List(newCount) { i -> AppPrefs.getPackage(context, i) }
                                    buttonEnabledStates = List(newCount) { i -> AppPrefs.isEnabled(context, i) }
                                    refreshTrigger++
                                    updateServiceButtons(context)
                                },
                                shape = RoundedCornerShape(18.dp),
                                color = IOSBlue,
                                modifier = Modifier.fillMaxWidth().height(48.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                    Text(
                                        text = "${Strings.get(context, "free_add", currentLang)}${buttonCount}/3)",
                                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                                        color = Color.White
                                    )
                                }
                            }
                        } else if (buttonCount < 10) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = Strings.get(context, "ad_add_hint", currentLang),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = AccentCyan,
                                    modifier = Modifier.padding(start = 4.dp)
                                )
                                Surface(
                                    onClick = {
                                        if (isWatchingAd) return@Surface
                                        isWatchingAd = true
                                        showRewardedAd(
                                            context = context,
                                            onRewardEarned = {
                                                val newCount = AppPrefs.addRewardedButton(context)
                                                buttonCount = newCount
                                                buttonPackages = List(newCount) { i -> AppPrefs.getPackage(context, i) }
                                                buttonEnabledStates = List(newCount) { i -> AppPrefs.isEnabled(context, i) }
                                            },
                                            onAdClosed = {
                                                isWatchingAd = false
                                                refreshTrigger++
                                                updateServiceButtons(context)
                                            }
                                        )
                                    },
                                    shape = RoundedCornerShape(18.dp),
                                    color = IOSIndigo,
                                    modifier = Modifier.fillMaxWidth().height(48.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                        Text(
                                            text = Strings.get(context, "ad_add", currentLang),
                                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                                            color = Color.White
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = IOSCardBackground,
                            border = BorderStroke(1.dp, IOSCardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = Strings.get(context, "setting_size_title", currentLang),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Slider(
                                        value = buttonSizeVal.toFloat(),
                                        onValueChange = {
                                            buttonSizeVal = it.toInt()
                                            AppPrefs.setSize(context, buttonSizeVal)
                                            if (isServiceRunning(context, FloatingOverlayService::class.java)) {
                                                val intent = Intent(context, FloatingOverlayService::class.java).apply {
                                                    action = FloatingOverlayService.ACTION_UPDATE_SIZE
                                                }
                                                context.startService(intent)
                                            }
                                        },
                                        valueRange = 100f..200f,
                                        steps = 4,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "${buttonSizeVal}px",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = IOSCardBackground,
                            border = BorderStroke(1.dp, IOSCardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = Strings.get(context, "setting_transparency_title", currentLang),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Slider(
                                        value = transparencyAlpha,
                                        onValueChange = {
                                            transparencyAlpha = it
                                            AppPrefs.setTransparencyAlpha(context, transparencyAlpha)
                                            if (isServiceRunning(context, FloatingOverlayService::class.java)) {
                                                val intent = Intent(context, FloatingOverlayService::class.java).apply {
                                                    action = FloatingOverlayService.ACTION_UPDATE_SETTINGS
                                                }
                                                context.startService(intent)
                                            }
                                        },
                                        valueRange = 0.2f..1.0f,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "${(transparencyAlpha * 100).toInt()}%",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = IOSCardBackground,
                            border = BorderStroke(1.dp, IOSCardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp).fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = Strings.get(context, "setting_lock_title", currentLang),
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = Color.White
                                    )
                                }
                                Switch(
                                    checked = isPositionLocked,
                                    onCheckedChange = {
                                        isPositionLocked = it
                                        AppPrefs.setPositionLocked(context, it)
                                        if (isServiceRunning(context, FloatingOverlayService::class.java)) {
                                            val intent = Intent(context, FloatingOverlayService::class.java).apply {
                                                action = FloatingOverlayService.ACTION_UPDATE_SETTINGS
                                            }
                                            context.startService(intent)
                                        }
                                    },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color.White,
                                        checkedTrackColor = IOSGreen,
                                        uncheckedThumbColor = Color.White,
                                        uncheckedTrackColor = IOSCardBorder
                                    )
                                )
                            }
                        }
                    }

                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = IOSCardBackground,
                            border = BorderStroke(1.dp, IOSCardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = Strings.get(context, "setting_permissions_title", currentLang),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = Strings.get(context, "overlay_permission_label", currentLang),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = IOSSubText
                                    )
                                    Text(
                                        text = if (hasPermission) Strings.get(context, "overlay_permission_ok", currentLang) else Strings.get(context, "overlay_permission_denied", currentLang),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                        color = if (hasPermission) IOSGreen else IOSRed
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = Strings.get(context, "camera_permission_label", currentLang),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = IOSSubText
                                    )
                                    Text(
                                        text = if (hasCameraPermission) Strings.get(context, "camera_permission_ok", currentLang) else Strings.get(context, "camera_permission_denied", currentLang),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                        color = if (hasCameraPermission) IOSGreen else IOSRed
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = IOSCardBackground,
                            border = BorderStroke(1.dp, IOSCardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = Strings.get(context, "backup_title", currentLang),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White
                                )
                                Text(
                                    text = Strings.get(context, "backup_desc", currentLang),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = IOSSubText
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Surface(
                                        onClick = {
                                            exportLauncher.launch(SettingsBackup.suggestFileName(currentLang))
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        color = IOSBlue,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(46.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                            Text(
                                                text = Strings.get(context, "backup_export", currentLang),
                                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                                color = Color.White
                                            )
                                        }
                                    }
                                    Surface(
                                        onClick = {
                                            importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        color = IOSCardBorder,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(46.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                            Text(
                                                text = Strings.get(context, "backup_import", currentLang),
                                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                                color = Color.White
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (isWatchingAd) {
            AlertDialog(
                onDismissRequest = {},
                containerColor = IOSCardBackground,
                shape = RoundedCornerShape(24.dp),
                title = { Text(Strings.get(context, "ad_add_loading", currentLang), color = Color.White, fontWeight = FontWeight.Bold) },
                text = {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        CircularProgressIndicator(color = IOSBlue)
                    }
                },
                confirmButton = {}
            )
        }

        if (selectedButtonIndex != null) {
            var showAppPickerInDialog by remember(selectedButtonIndex) { mutableStateOf(false) }
            var searchQuery by remember(selectedButtonIndex) { mutableStateOf("") }
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            var appIconsMap by remember(selectedButtonIndex) { mutableStateOf<Map<String, android.graphics.Bitmap>>(emptyMap()) }
            val screenHeight = LocalConfiguration.current.screenHeightDp.dp

            LaunchedEffect(showAppPickerInDialog) {
                if (showAppPickerInDialog && appIconsMap.isEmpty() && installedApps.isNotEmpty()) {
                    withContext(Dispatchers.IO) {
                        val pm = context.packageManager
                        val map = mutableMapOf<String, android.graphics.Bitmap>()
                        for (app in installedApps) {
                            runCatching {
                                val drawable = pm.getApplicationIcon(app.packageName)
                                map[app.packageName] = drawableToBitmap(drawable)
                            }
                        }
                        withContext(Dispatchers.Main) {
                            appIconsMap = map
                        }
                    }
                }
            }

            ModalBottomSheet(
                onDismissRequest = { selectedButtonIndex = null },
                sheetState = sheetState,
                containerColor = SurfaceElevated,
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                dragHandle = {
                    Box(
                        modifier = Modifier
                            .padding(vertical = 12.dp)
                            .width(36.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(BorderStrokeColor)
                    )
                }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(screenHeight * 0.85f)
                        .navigationBarsPadding()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (showAppPickerInDialog) Strings.get(context, "installed_apps", currentLang) else Strings.get(context, "select_action", currentLang),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = if (showAppPickerInDialog) Strings.get(context, "picker_app_subtitle", currentLang) else Strings.get(context, "picker_action_subtitle", currentLang),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (showAppPickerInDialog) {
                                Surface(
                                    onClick = { showAppPickerInDialog = false },
                                    shape = CircleShape,
                                    color = SurfaceCard,
                                    border = BorderStroke(1.dp, BorderStrokeColor),
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                        Text("←", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                    }
                                }
                            }
                            Surface(
                                onClick = { selectedButtonIndex = null },
                                shape = CircleShape,
                                color = SurfaceCard,
                                border = BorderStroke(1.dp, BorderStrokeColor),
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                    Text("✕", color = TextSecondary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    if (!showAppPickerInDialog) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                onClick = { showAppPickerInDialog = true },
                                shape = RoundedCornerShape(16.dp),
                                color = Color.Transparent,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(56.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(
                                            Brush.horizontalGradient(
                                                listOf(AccentBlue, AccentSky)
                                            )
                                        )
                                        .padding(horizontal = 16.dp),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = Color.White.copy(alpha = 0.2f),
                                            modifier = Modifier.size(36.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                                Text("📱", fontSize = 18.sp)
                                            }
                                        }
                                        Text(
                                            text = Strings.get(context, "add_app_btn", currentLang),
                                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                                            color = Color.White
                                        )
                                    }
                                }
                            }

                            Text(
                                text = Strings.get(context, "basic_functions", currentLang),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                modifier = Modifier.padding(top = 4.dp, start = 4.dp)
                            )

                            val actions = listOf(
                                PickerAction(
                                    icon = "💡",
                                    title = Strings.get(context, "flashlight", currentLang),
                                    desc = Strings.get(context, "flashlight_desc", currentLang)
                                ) {
                                    val idx = selectedButtonIndex!!
                                    AppPrefs.setPackage(context, idx, "ACTION_FLASHLIGHT")
                                    buttonPackages = List(buttonCount) { i -> AppPrefs.getPackage(context, i) }
                                    selectedButtonIndex = null
                                    updateServiceButtons(context)
                                },
                                PickerAction(
                                    icon = "⚙️",
                                    title = Strings.get(context, "system_panel", currentLang),
                                    desc = Strings.get(context, "system_panel_desc", currentLang)
                                ) {
                                    val idx = selectedButtonIndex!!
                                    AppPrefs.setPackage(context, idx, "ACTION_SYSTEM_PANEL")
                                    buttonPackages = List(buttonCount) { i -> AppPrefs.getPackage(context, i) }
                                    selectedButtonIndex = null
                                    updateServiceButtons(context)
                                },
                                PickerAction(
                                    icon = "🔢",
                                    title = Strings.get(context, "counter", currentLang),
                                    desc = Strings.get(context, "counter_desc", currentLang)
                                ) {
                                    val idx = selectedButtonIndex!!
                                    AppPrefs.setPackage(context, idx, "ACTION_COUNTER")
                                    buttonPackages = List(buttonCount) { i -> AppPrefs.getPackage(context, i) }
                                    selectedButtonIndex = null
                                    updateServiceButtons(context)
                                },
                                PickerAction(
                                    icon = "⏱️",
                                    title = Strings.get(context, "stopwatch", currentLang),
                                    desc = Strings.get(context, "stopwatch_desc", currentLang)
                                ) {
                                    val idx = selectedButtonIndex!!
                                    AppPrefs.setPackage(context, idx, "ACTION_STOPWATCH")
                                    buttonPackages = List(buttonCount) { i -> AppPrefs.getPackage(context, i) }
                                    selectedButtonIndex = null
                                    updateServiceButtons(context)
                                }
                            )

                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                actions.chunked(2).forEach { rowItems ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        rowItems.forEach { action ->
                                            val tileBgColor = when (action.title) {
                                                Strings.get(context, "flashlight", currentLang) -> Color(0xFFFFD60A).copy(alpha = 0.2f)
                                                Strings.get(context, "system_panel", currentLang) -> Color(0xFF0A84FF).copy(alpha = 0.2f)
                                                Strings.get(context, "counter", currentLang) -> Color(0xFF30D158).copy(alpha = 0.2f)
                                                else -> Color(0xFFBF5AF2).copy(alpha = 0.2f)
                                            }

                                            Surface(
                                                onClick = action.onClick,
                                                shape = RoundedCornerShape(18.dp),
                                                color = SurfaceCard,
                                                border = BorderStroke(1.dp, BorderStrokeColor),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 100.dp)
                                            ) {
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(12.dp),
                                                    verticalArrangement = Arrangement.Center
                                                ) {
                                                    Surface(
                                                        shape = RoundedCornerShape(12.dp),
                                                        color = tileBgColor,
                                                        modifier = Modifier.size(44.dp)
                                                    ) {
                                                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                                            Text(action.icon, fontSize = 22.sp)
                                                        }
                                                    }
                                                    Spacer(modifier = Modifier.height(10.dp))
                                                    Text(
                                                        text = action.title,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = Color.White,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Spacer(modifier = Modifier.height(2.dp))
                                                    Text(
                                                        text = action.desc,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = TextSecondary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp)
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text(Strings.get(context, "search_hint", currentLang), color = TextSecondary) },
                                leadingIcon = { Text("🔍", modifier = Modifier.padding(start = 12.dp, end = 4.dp)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = SurfaceCard,
                                    unfocusedContainerColor = SurfaceCard,
                                    focusedBorderColor = AccentCyan,
                                    unfocusedBorderColor = BorderStrokeColor,
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                )
                            )
                            Spacer(modifier = Modifier.height(10.dp))

                            val filteredApps = installedApps.filter {
                                it.appName.contains(searchQuery, ignoreCase = true) ||
                                    it.packageName.contains(searchQuery, ignoreCase = true)
                            }

                            if (isAppsLoading) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(24.dp), color = AccentCyan, strokeWidth = 2.dp)
                                        Text(Strings.get(context, "apps_loading", currentLang), color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            } else if (filteredApps.isEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(Strings.get(context, "apps_empty", currentLang), color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
                                }
                            } else {
                                LazyColumn(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    contentPadding = PaddingValues(vertical = 4.dp)
                                ) {
                                    items(filteredApps, key = { it.packageName }) { app ->
                                        val bitmap = remember(app.packageName, appIconsMap) { appIconsMap[app.packageName]?.asImageBitmap() }
                                        Surface(
                                            onClick = {
                                                val idx = selectedButtonIndex!!
                                                AppPrefs.setPackage(context, idx, app.packageName)
                                                buttonPackages = List(buttonCount) { i -> AppPrefs.getPackage(context, i) }
                                                selectedButtonIndex = null
                                                updateServiceButtons(context)
                                            },
                                            shape = RoundedCornerShape(14.dp),
                                            color = SurfaceCard,
                                            border = BorderStroke(1.dp, BorderStrokeColor),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(60.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .padding(horizontal = 12.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                if (bitmap != null) {
                                                    Image(
                                                        bitmap = bitmap,
                                                        contentDescription = null,
                                                        modifier = Modifier
                                                            .size(40.dp)
                                                            .clip(RoundedCornerShape(10.dp))
                                                    )
                                                } else {
                                                    Box(modifier = Modifier.size(40.dp))
                                                }
                                                Spacer(modifier = Modifier.width(12.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = app.appName,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.Medium,
                                                        color = Color.White,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = app.packageName,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = TextSecondary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(modifier = Modifier.fillMaxWidth(), thickness = 1.dp, color = BorderStrokeColor)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = {
                                val idx = selectedButtonIndex!!
                                AppPrefs.setPackage(context, idx, null)
                                buttonPackages = List(buttonCount) { i -> AppPrefs.getPackage(context, i) }
                                selectedButtonIndex = null
                                updateServiceButtons(context)
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = Color.Transparent,
                            border = BorderStroke(1.dp, Color(0xFFFF453A)),
                            modifier = Modifier.height(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 16.dp)) {
                                Text(
                                    text = Strings.get(context, "unset_config", currentLang),
                                    color = Color(0xFFFF453A),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        TextButton(onClick = { selectedButtonIndex = null }) {
                            Text(
                                text = Strings.get(context, "cancel", currentLang),
                                color = TextSecondary,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ButtonRowItem(
    index: Int,
    pkg: String?,
    isEnabled: Boolean,
    canDelete: Boolean,
    refreshTrigger: Int,
    currentLang: String,
    onSelectClick: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onDeleteClick: () -> Unit,
    modifier: Modifier = Modifier,
    isDragging: Boolean = false,
    dragOffsetY: Float = 0f
) {
    val context = LocalContext.current

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (isDragging) Color(0xFF2C2C2E) else IOSCardBackground,
        border = BorderStroke(if (isDragging) 2.dp else 1.dp, if (isDragging) IOSBlue else IOSCardBorder),
        modifier = modifier.fillMaxWidth()
    ) {
        var groupState by remember(index, refreshTrigger) { mutableStateOf(AppPrefs.getButtonGroup(context, index)) }

        val resolvedLabel = remember(pkg, currentLang) {
            if (pkg.isNullOrEmpty()) {
                Strings.get(context, "no_app", currentLang)
            } else if (pkg.startsWith("ACTION_")) {
                when (pkg) {
                    "ACTION_FLASHLIGHT" -> Strings.get(context, "flashlight", currentLang)
                    "ACTION_COUNTER" -> Strings.get(context, "counter", currentLang)
                    "ACTION_STOPWATCH" -> Strings.get(context, "stopwatch", currentLang)
                    "ACTION_VOLUME" -> Strings.get(context, "volume_control", currentLang)
                    "ACTION_WIFI" -> Strings.get(context, "wifi_toggle", currentLang)
                    "ACTION_BLUETOOTH" -> Strings.get(context, "bluetooth_toggle", currentLang)
                    "ACTION_GPS" -> Strings.get(context, "gps_toggle", currentLang)
                    "ACTION_RINGER" -> Strings.get(context, "ringer_toggle", currentLang)
                    "ACTION_DARK_MODE" -> Strings.get(context, "dark_mode_toggle", currentLang)
                    "ACTION_SYSTEM_PANEL" -> Strings.get(context, "system_panel", currentLang)
                    else -> pkg
                }
            } else {
                runCatching {
                    val pm = context.packageManager
                    val appInfo = pm.getApplicationInfo(pkg, 0)
                    pm.getApplicationLabel(appInfo).toString()
                }.getOrDefault(pkg)
            }
        }

        Column(
            modifier = Modifier
                .padding(12.dp)
                .fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "${Strings.get(context, "btn_prefix")}${index + 1}",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = IOSCardBorder
                        ) {
                            Text(
                                text = Strings.get(context, "drag_reorder_hint"),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = IOSSubText
                            )
                        }
                    }
                    Text(
                        text = resolvedLabel,
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!pkg.isNullOrEmpty() && !pkg.startsWith("ACTION_")) {
                        Text(
                            text = pkg,
                            style = MaterialTheme.typography.labelSmall,
                            color = IOSSubText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Switch(
                    checked = isEnabled,
                    onCheckedChange = onToggleEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = IOSGreen,
                        uncheckedThumbColor = Color.White,
                        uncheckedTrackColor = IOSCardBorder
                    ),
                    modifier = Modifier.scale(0.85f)
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(Strings.get(context, "group"), style = MaterialTheme.typography.bodySmall, color = IOSSubText)
                listOf(1 to Strings.get(context, "group_1"), 2 to Strings.get(context, "group_2"), 3 to Strings.get(context, "group_3")).forEach { (grpId, label) ->
                    val chipColor = when(grpId) {
                        1 -> IOSRed
                        2 -> IOSOrange
                        3 -> IOSBlue
                        else -> IOSBlue
                    }
                    val isGroupSelected = groupState == grpId
                    Surface(
                        onClick = {
                            groupState = grpId
                            AppPrefs.setButtonGroup(context, index, grpId)
                            BaroAnalytics.logGroupChange(context, index, grpId)
                            if (isServiceRunning(context, FloatingOverlayService::class.java)) {
                                val intent = Intent(context, FloatingOverlayService::class.java).apply {
                                    action = FloatingOverlayService.ACTION_UPDATE_SETTINGS
                                }
                                context.startService(intent)
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isGroupSelected) chipColor else IOSCardBorder,
                        modifier = Modifier.height(28.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                fontWeight = if (isGroupSelected) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    onClick = onSelectClick,
                    shape = RoundedCornerShape(10.dp),
                    color = IOSBlue
                ) {
                    Text(
                        text = Strings.get(context, "change"),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }
                if (canDelete) {
                    Spacer(modifier = Modifier.width(6.dp))
                    TextButton(
                        onClick = onDeleteClick,
                        contentPadding = PaddingValues(2.dp)
                    ) {
                        Text(Strings.get(context, "delete"), style = MaterialTheme.typography.labelSmall, color = IOSRed, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun ActionRowItem(
    icon: String,
    title: String,
    desc: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(icon, style = MaterialTheme.typography.titleLarge)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = IOSBlue, fontWeight = FontWeight.Bold)
            Text(desc, style = MaterialTheme.typography.bodySmall, color = IOSSubText)
        }
    }
}

@Preview(showBackground = true)
@Composable
fun FloatingAppScreenPreview() {
    BaroTheme {
        FloatingAppScreen()
    }
}
