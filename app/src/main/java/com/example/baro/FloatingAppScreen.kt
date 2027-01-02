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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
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
    textColor: Color = TextPrimary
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

// C안: 딥 네이비 배경(#0B1026) · 카드 #141B38 · 바이올렛 #6D5CFF · 민트 #3AEEB0 · 소프트 화이트 #F2F4FF
private val IOSBackground = SurfaceBase
private val IOSCardBackground = SurfaceCard
private val IOSCardBorder = BorderStrokeColor
private val IOSBlue = AccentBlue
private val IOSGreen = MintAccent
private val IOSRed = DangerRed
private val IOSOrange = WarningAmber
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
    val tint: Color,
    val onClick: () -> Unit
)

const val BANNER_AD_UNIT_ID = "ca-app-pub-1638720085697677/8191783887"
const val REWARDED_AD_UNIT_ID = "ca-app-pub-1638720085697677/7263126854"
const val EXIT_BANNER_AD_UNIT_ID = "ca-app-pub-1638720085697677/7339847542"

private const val TEST_BANNER_AD_UNIT_ID = "ca-app-pub-3940256099942544/6300978111"
private const val TEST_REWARDED_AD_UNIT_ID = "ca-app-pub-3940256099942544/5224354917"
private const val TEST_EXIT_BANNER_AD_UNIT_ID = "ca-app-pub-3940256099942544/6300978111"

const val PRIVACY_POLICY_URL = "https://jdene827g.github.io/baro/privacy.html"
// 실제 applicationId(BuildConfig.APPLICATION_ID = app.baro)와 항상 같은 스토어 주소를 쓴다.
val PLAY_STORE_WEB_URL = "https://play.google.com/store/apps/details?id=${BuildConfig.APPLICATION_ID}"

// 하단 '함께 쓰기 좋은 앱 · 퀵터치' 카드에서 연결하는 퀵터치(리모콘 스위치) 앱.
// 보이스 터치 토글 대상(FloatingOverlayService.VOICE_TOGGLE_PACKAGE)과 같은 패키지다.
const val QUICK_TOUCH_PACKAGE = "com.jdene.riderremote"
const val QUICK_TOUCH_TEST_PACKAGE = "com.jdene.riderremote.test"
const val QUICK_TOUCH_MARKET_URL = "market://details?id=$QUICK_TOUCH_PACKAGE"
const val QUICK_TOUCH_PLAY_STORE_URL = "https://play.google.com/store/apps/details?id=$QUICK_TOUCH_PACKAGE"

/**
 * 하단 '함께 쓰기 좋은 앱 · 퀵터치' 카드가 찾아볼 패키지 순서.
 * 정식 퀵터치(com.jdene.riderremote)를 먼저 보고, 없을 때만 나란히 설치한 테스트 앱(.test)을 본다.
 */
fun quickTouchPackageCandidates(): List<String> = listOf(QUICK_TOUCH_PACKAGE, QUICK_TOUCH_TEST_PACKAGE)

/** 설치돼 있고 열 화면이 있는 '퀵터치' 패키지(우선순위가 가장 높은 것). 없으면 null. Android 11+ 는 매니페스트 <queries> 선언으로 조회한다. */
fun findInstalledQuickTouchPackage(context: Context): String? {
    val pm = context.packageManager
    return quickTouchPackageCandidates().firstOrNull { pkg ->
        runCatching { pm.getLaunchIntentForPackage(pkg) }.getOrNull() != null
    }
}

fun isQuickTouchInstalled(context: Context): Boolean = findInstalledQuickTouchPackage(context) != null

/** 퀵터치 앱을 엽니다. 설치돼 있지 않거나 열지 못하면 Play 스토어 설치 화면으로 넘어갑니다. */
private fun openQuickTouchApp(context: Context) {
    val pkg = findInstalledQuickTouchPackage(context)
    val launchIntent = pkg?.let { runCatching { context.packageManager.getLaunchIntentForPackage(it) }.getOrNull() }
    val opened = launchIntent != null && runCatching { context.startActivity(launchIntent) }.isSuccess
    if (!opened) openQuickTouchPlayStore(context)
}

/** Play 스토어 앱(market://)을 먼저 열고, 없으면 웹 주소로 Play 스토어 설치 화면을 엽니다. */
private fun openQuickTouchPlayStore(context: Context) {
    val market = Intent(Intent.ACTION_VIEW, Uri.parse(QUICK_TOUCH_MARKET_URL))
    if (runCatching { context.startActivity(market) }.isSuccess) return
    val web = Intent(Intent.ACTION_VIEW, Uri.parse(QUICK_TOUCH_PLAY_STORE_URL))
    runCatching { context.startActivity(web) }.onFailure {
        Toast.makeText(
            context,
            Strings.get(context, "companion_quick_touch_open_failed", AppPrefs.getLanguage(context)),
            Toast.LENGTH_SHORT
        ).show()
    }
}

private val ACTIVE_BANNER_AD_UNIT_ID =
    if (BuildConfig.USE_TEST_ADS) TEST_BANNER_AD_UNIT_ID else BANNER_AD_UNIT_ID

private val ACTIVE_REWARDED_AD_UNIT_ID =
    if (BuildConfig.USE_TEST_ADS) TEST_REWARDED_AD_UNIT_ID else REWARDED_AD_UNIT_ID

private val ACTIVE_EXIT_BANNER_AD_UNIT_ID =
    if (BuildConfig.USE_TEST_ADS) TEST_EXIT_BANNER_AD_UNIT_ID else EXIT_BANNER_AD_UNIT_ID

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
        // UMP 동의 전(또는 유럽에서 거부한 경우)에는 광고를 요청하지 않는다.
        if (!ConsentManager.canRequestAds.value) {
            Toast.makeText(context, Strings.get(context, "rewarded_ad_load_fail", AppPrefs.getLanguage(context)), Toast.LENGTH_SHORT).show()
            onFinished()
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
        if (!ConsentManager.canRequestAds.value) {
            val request = pendingRequest
            pendingRequest = null
            if (request != null) {
                Toast.makeText(context, Strings.get(context, "rewarded_ad_load_fail", AppPrefs.getLanguage(context)), Toast.LENGTH_SHORT).show()
                request.onFinished()
            }
            return
        }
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
                        Toast.makeText(context, Strings.get(context, "rewarded_ad_load_fail", AppPrefs.getLanguage(context)), Toast.LENGTH_SHORT).show()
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
            // 보상형 광고가 닫힌 시각 — 인앱 리뷰 요청의 광고 직후 쿨다운에 쓴다.
            applicationContext?.let { AppPrefs.setReviewLastAdTime(it, System.currentTimeMillis()) }
            request.onFinished()
            if (reloadNextAd) loadAd()
        }
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() { finish(reloadNextAd = true) }
            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                Toast.makeText(activity, Strings.get(activity, "rewarded_ad_show_fail", AppPrefs.getLanguage(activity)), Toast.LENGTH_SHORT).show()
                finish(reloadNextAd = true)
            }
        }
        try {
            ad.show(activity) { request.onRewardEarned() }
        } catch (_: RuntimeException) {
            Toast.makeText(activity, Strings.get(activity, "rewarded_ad_show_fail", AppPrefs.getLanguage(activity)), Toast.LENGTH_SHORT).show()
            finish(reloadNextAd = true)
        }
    }
}

fun showRewardedAd(context: Context, onRewardEarned: () -> Unit, onAdClosed: () -> Unit) {
    RewardedAdManager.show(context, onRewardEarned, onAdClosed)
}

@Composable
fun GoogleAdBanner() {
    // UMP 동의가 확정(canRequestAds=true)된 뒤에만 배너 뷰를 만들고 광고를 요청한다.
    val canRequestAds by ConsentManager.canRequestAds.collectAsState()
    if (!canRequestAds) return
    val context = LocalContext.current
    val currentAdUnitId = ACTIVE_BANNER_AD_UNIT_ID
    BoxWithConstraints(modifier = Modifier.fillMaxWidth().wrapContentHeight()) {
        val widthDp = maxWidth.value.toInt().coerceAtLeast(320)
        key(widthDp, currentAdUnitId) {
            val adView = remember(widthDp, currentAdUnitId) {
                AdView(context).apply {
                    adUnitId = currentAdUnitId
                    setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(context, widthDp))
                }
            }
            DisposableEffect(adView) {
                adView.loadAd(AdRequest.Builder().build())
                onDispose { adView.destroy() }
            }
            AndroidView(factory = { adView }, modifier = Modifier.fillMaxWidth().wrapContentHeight())
        }
    }
}

@Composable
fun ExitBannerAd() {
    val canRequestAds by ConsentManager.canRequestAds.collectAsState()
    if (!canRequestAds) return
    val context = LocalContext.current
    val adView = remember {
        AdView(context).apply {
            adUnitId = ACTIVE_EXIT_BANNER_AD_UNIT_ID
            setAdSize(AdSize.MEDIUM_RECTANGLE)
        }
    }
    DisposableEffect(adView) {
        adView.loadAd(AdRequest.Builder().build())
        onDispose { adView.destroy() }
    }
    AndroidView(factory = { adView }, modifier = Modifier.size(300.dp, 250.dp))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FloatingAppScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    // UMP 동의 상태 — 광고는 동의가 확정된 뒤에만 요청하고, 개인정보 옵션 항목은 REQUIRED일 때만 보여 준다.
    val canRequestAds by ConsentManager.canRequestAds.collectAsState()
    val privacyOptionsRequired by ConsentManager.privacyOptionsRequired.collectAsState()

    var hasPermission by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Settings.canDrawOverlays(context)
            } else {
                true
            }
        )
    }

    var hasNotificationPermission by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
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
    var languageMode by remember { mutableStateOf(AppPrefs.getLanguageMode(context)) }
    var resumeTick by remember { mutableIntStateOf(0) }
    // 퀵터치 앱 설치 여부 — Play 스토어에서 설치하고 돌아오면 버튼이 '퀵터치 열기'로 바뀌도록 ON_RESUME 마다 다시 확인한다.
    var quickTouchInstalled by remember { mutableStateOf(isQuickTouchInstalled(context)) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        hasNotificationPermission = isGranted
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    hasPermission = Settings.canDrawOverlays(context)
                }
                hasNotificationPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                isServiceActive = isServiceRunning(context, FloatingOverlayService::class.java)
                isSubButtonsVisible = AppPrefs.isSubButtonsVisible(context)
                isTransparentMode = AppPrefs.isTransparentMode(context)
                transparencyAlpha = AppPrefs.getTransparencyAlpha(context)
                isPositionLocked = AppPrefs.isPositionLocked(context)
                isGroupingOn = AppPrefs.isGroupingEnabled(context)
                languageMode = AppPrefs.getLanguageMode(context)
                currentLang = AppPrefs.getLanguage(context)
                quickTouchInstalled = isQuickTouchInstalled(context)
                resumeTick++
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
    // 라벨 입력칸에 포커스가 있는 카드. 입력 중에는 카드 순서 드래그를 끄어 글자 선택·길게 누르기를 가로채지 않는다.
    var labelEditingIndex by remember { mutableStateOf<Int?>(null) }
    var draggingOffsetY by remember { mutableFloatStateOf(0f) }
    val cardHeightPx = with(LocalDensity.current) { 140.dp.toPx() }
    val listState = rememberLazyListState()
    var buttonCount by remember { mutableStateOf(AppPrefs.getButtonCount(context)) }

    // 단일 스크롤 화면에서 버튼 카드는 앞쪽 item(권한 안내·시작/중지·바로 홈·카운트 라벨) 뒤에 온다.
    // 드래그 자동 스크롤이 엉뚱한 item 을 보지 않도록 LazyColumn 인덱스로 환산한다.
    val buttonsStartIndex = if (hasPermission) 3 else 4

    LaunchedEffect(draggedIndex, draggingOffsetY) {
        val current = draggedIndex ?: return@LaunchedEffect
        while (draggedIndex != null) {
            val layoutInfo = listState.layoutInfo
            val viewportHeight = layoutInfo.viewportSize.height
            val draggedItem = layoutInfo.visibleItemsInfo.find { it.index == buttonsStartIndex + current }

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
    var pendingImport by remember { mutableStateOf<Pair<String, SettingsBackup.PreviewResult.Ready>?>(null) }

    fun showImportErrorToast(result: SettingsBackup.ImportResult) {
        val msgKey = when (result) {
            is SettingsBackup.ImportResult.NotBaroFile -> "backup_import_not_baro"
            is SettingsBackup.ImportResult.UnsupportedVersion -> "backup_import_newer"
            is SettingsBackup.ImportResult.ReadError -> "backup_import_fail"
            is SettingsBackup.ImportResult.Success -> "backup_import_ok"
        }
        Toast.makeText(context, Strings.get(context, msgKey, currentLang), Toast.LENGTH_SHORT).show()
    }

    fun applyBackupImport(raw: String) {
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
                languageMode = AppPrefs.getLanguageMode(context)
                refreshTrigger++
                updateServiceButtons(context)
                if (result.skippedButtons > 0) {
                    val msg = String.format(Strings.get(context, "backup_import_limited", currentLang), result.appliedButtons)
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(context, Strings.get(context, "backup_import_ok", currentLang), Toast.LENGTH_SHORT).show()
                }
            }
            is SettingsBackup.ImportResult.NotBaroFile -> showImportErrorToast(result)
            is SettingsBackup.ImportResult.UnsupportedVersion -> showImportErrorToast(result)
            is SettingsBackup.ImportResult.ReadError -> showImportErrorToast(result)
        }
    }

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
                // 바로 덮어쓰지 않는다. 파일을 검증한 뒤 사용자 확인 다이얼로그를 거쳐 적용한다.
                when (val preview = SettingsBackup.preview(raw)) {
                    is SettingsBackup.PreviewResult.Ready -> pendingImport = raw to preview
                    is SettingsBackup.PreviewResult.Rejected -> showImportErrorToast(preview.error)
                }
            }
        }
    }

    var isWatchingAd by remember { mutableStateOf(false) }
    var showExitDialog by remember { mutableStateOf(false) }
    var pendingUpdateInfo by remember { mutableStateOf<Pair<com.google.android.play.core.appupdate.AppUpdateInfo, com.google.android.play.core.appupdate.AppUpdateManager>?>(null) }

    // 인앱 리뷰: 화면이 다시 보일 때만(첫 구성 제외) 조건을 조용히 검사한다.
    // 플로팅/광고·다이얼로그·앱 선택·라벨 입력 중에는 방해하지 않도록 조용한 상태일 때만 호출한다.
    LaunchedEffect(resumeTick) {
        if (resumeTick == 0) return@LaunchedEffect
        delay(1500L) // 첫 프레임·화면 전환 직후가 아닌 안정된 뒤에 조용히 검사
        val activity = context as? Activity
        val busy = isWatchingAd || showExitDialog || pendingImport != null ||
            pendingUpdateInfo != null || selectedButtonIndex != null || labelEditingIndex != null
        if (activity != null && !busy && activity.hasWindowFocus()) {
            InAppReviewManager.maybeRequestReview(activity)
        }
    }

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
            title = { Text(Strings.get(context, "update_title", currentLang), color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = { Text(Strings.get(context, "update_msg", currentLang), color = IOSSubText) },
            confirmButton = {
                TextButton(onClick = {
                    val activity = context as? Activity
                    if (activity != null) {
                        InAppUpdateManager.startFlexibleUpdate(activity, info, manager)
                    }
                    pendingUpdateInfo = null
                }) {
                    Text(Strings.get(context, "update_btn", currentLang), color = MintAccent, fontWeight = FontWeight.Bold)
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

    val importToConfirm = pendingImport
    if (importToConfirm != null) {
        val (pendingRaw, summary) = importToConfirm
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            containerColor = IOSCardBackground,
            shape = RoundedCornerShape(24.dp),
            title = {
                Text(
                    Strings.get(context, "backup_import_confirm_title", currentLang),
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column {
                    Text(
                        Strings.get(context, "backup_import_confirm_msg", currentLang),
                        color = IOSSubText
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = String.format(
                            Strings.get(context, "backup_import_confirm_info", currentLang),
                            summary.exportedAt ?: "-",
                            summary.appVersionName ?: "-"
                        ),
                        color = IOSSubText,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingImport = null
                    applyBackupImport(pendingRaw)
                }) {
                    Text(
                        Strings.get(context, "backup_import", currentLang),
                        color = MintAccent,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingImport = null }) {
                    Text(Strings.get(context, "cancel", currentLang), color = IOSSubText)
                }
            }
        )
    }

    if (showExitDialog) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { showExitDialog = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = IOSCardBackground,
                border = BorderStroke(1.dp, IOSCardBorder),
                // 360dp 폰 기준: 360 - 좌우 12 - 내부 좌우 16x2 = 304dp 로 300dp 광고가 잘리지 않는다
                modifier = Modifier
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 12.dp)
                    .fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    horizontalAlignment = Alignment.Start
                ) {
                    Text(
                        text = Strings.get(context, "exit_title", currentLang),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = Strings.get(context, "exit_msg", currentLang),
                        style = MaterialTheme.typography.bodyMedium,
                        color = IOSSubText,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    if (canRequestAds) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(250.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            ExitBannerAd()
                        }
                        Spacer(modifier = Modifier.height(24.dp))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = { showExitDialog = false },
                            shape = RoundedCornerShape(14.dp),
                            color = NavySurfaceElevated,
                            border = BorderStroke(1.dp, IOSCardBorder),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.fillMaxSize()
                            ) {
                                Text(
                                    text = Strings.get(context, "cancel", currentLang),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        Surface(
                            onClick = {
                                showExitDialog = false
                                val serviceIntent = Intent(context, FloatingOverlayService::class.java)
                                context.stopService(serviceIntent)
                                (context as? Activity)?.finish()
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = IOSRed,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.fillMaxSize()
                            ) {
                                Text(
                                    text = Strings.get(context, "exit_btn", currentLang),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    var isAppsLoading by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        launch(Dispatchers.IO) {
            // MobileAds.initialize 는 ConsentManager 가 UMP 동의 확인 뒤에만 호출한다.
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
        modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = IOSBackground,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = IOSBackground,
                    titleContentColor = TextPrimary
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
                                    color = TextPrimary
                                )
                                Surface(
                                    color = MintAccent,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = Strings.get(context, "badge_text"),
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = NavyBackground,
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(IOSBackground)
                    .navigationBarsPadding()
            ) {
                GoogleAdBanner()
            }
        }
    ) { innerPadding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .padding(innerPadding)
                .imePadding()
                .fillMaxSize()
                .background(IOSBackground)
                .padding(horizontal = 16.dp, vertical = 6.dp),
            contentPadding = PaddingValues(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                var dailyManualEnabled by remember { mutableStateOf(AppPrefs.isDailyManualEnabled(context)) }
                val dailyNowMs = remember(dailyManualEnabled) { System.currentTimeMillis() }
                val dailyLastOpenedAtMs = remember(dailyNowMs) { AppPrefs.getDailyLastOpenedAtMs(context) }
                val dailyActive = DailyActivationPolicy.isActive(dailyLastOpenedAtMs, dailyNowMs, dailyManualEnabled)
                Surface(
                    shape = RoundedCornerShape(BentoCornerCard),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, if (dailyActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = Strings.get(context, "daily_activation_title", currentLang),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = Strings.get(context, "daily_activation_desc", currentLang),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = if (dailyActive) {
                                    Strings.get(context, "daily_activation_badge_active", currentLang)
                                        .format(
                                            DailyActivationPolicy.remainingHours(dailyLastOpenedAtMs, dailyNowMs, dailyManualEnabled),
                                            DailyActivationPolicy.remainingMinutes(dailyLastOpenedAtMs, dailyNowMs, dailyManualEnabled)
                                        )
                                } else {
                                    Strings.get(context, "daily_activation_badge_expired", currentLang)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (dailyActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                        }
                        Switch(
                            checked = dailyManualEnabled,
                            onCheckedChange = { checked ->
                                dailyManualEnabled = checked
                                AppPrefs.setDailyManualEnabled(context, checked)
                                if (checked) {
                                    AppPrefs.recordDailyAppOpened(context)
                                }
                            }
                        )
                    }
                }
            }
            if (!hasPermission) {
                item {
                    Surface(
                        shape = RoundedCornerShape(BentoCornerCard),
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
                                color = TextPrimary,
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
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            item {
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
                                // Android 13+ 에서는 실행 상태 알림을 보여 주기 위해 알림 권한을 요청한다.
                                // 거부해도 오버레이 자체는 정상 동작한다.
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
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
                    color = if (isServiceActive) MintAccent else VioletPrimary,
                    border = if (isServiceActive) BorderStroke(1.5.dp, MintAccent) else null,
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .then(
                                if (isServiceActive) Modifier
                                else Modifier.background(
                                    Brush.horizontalGradient(listOf(VioletPrimary, VioletDeep))
                                )
                            )
                    ) {
                        Text(
                            text = if (isServiceActive) Strings.get(context, "running", currentLang) else Strings.get(context, "stopped", currentLang),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = if (isServiceActive) NavyBackground else TextPrimary
                        )
                    }
                }
            }

            item {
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
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Text(
                            text = Strings.get(context, "go_home", currentLang),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MintAccent
                        )
                    }
                }
            }

            item {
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
            }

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
                        .pointerInput(index, labelEditingIndex == index) {
                            // 라벨 입력 중인 카드는 길게 누르기 드래그를 받지 않는다(입력칸의 글자 선택·길게 누르기가 먼저 동작).
                            if (labelEditingIndex == index) return@pointerInput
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
                    onLabelEditingChanged = { editing ->
                        labelEditingIndex = if (editing) index else labelEditingIndex.takeUnless { it == index }
                    },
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
                                color = TextPrimary
                            )
                        }
                    }
                } else {
                    // 4번째 버튼부터는 보상형 광고 1회 시청으로 버튼 1개를 추가한다. 개수 상한은 없다.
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
                                    color = TextPrimary
                                )
                            }
                        }
                    }
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(BentoCornerCard),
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
                            color = TextPrimary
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
                                colors = SliderDefaults.colors(
                                    thumbColor = MintAccent,
                                    activeTrackColor = VioletPrimary,
                                    inactiveTrackColor = NavySurfaceElevated,
                                    activeTickColor = VioletDeep,
                                    inactiveTickColor = NavyBorder
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "${buttonSizeVal}px",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(BentoCornerCard),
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
                            color = TextPrimary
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
                                valueRange = 0.1f..1.0f,
                                colors = SliderDefaults.colors(
                                    thumbColor = MintAccent,
                                    activeTrackColor = VioletPrimary,
                                    inactiveTrackColor = NavySurfaceElevated,
                                    activeTickColor = VioletDeep,
                                    inactiveTickColor = NavyBorder
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "${(transparencyAlpha * 100).toInt()}%",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(BentoCornerCard),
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
                                color = TextPrimary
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
                                checkedThumbColor = TextPrimary,
                                checkedTrackColor = MintAccent,
                                checkedBorderColor = MintAccent,
                                uncheckedThumbColor = TextSecondary,
                                uncheckedTrackColor = NavySurfaceElevated,
                                uncheckedBorderColor = BorderStrokeColor
                            )
                        )
                    }
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(BentoCornerCard),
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
                            color = TextPrimary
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
                                text = Strings.get(context, "notification_permission_label", currentLang),
                                style = MaterialTheme.typography.bodyMedium,
                                color = IOSSubText
                            )
                            val notificationGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || hasNotificationPermission
                            if (notificationGranted) {
                                Text(
                                    text = Strings.get(context, "notification_permission_ok", currentLang),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                    color = IOSGreen
                                )
                            } else {
                                Surface(
                                    onClick = {
                                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    color = IOSBlue
                                ) {
                                    Text(
                                        text = Strings.get(context, "permission_btn", currentLang),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextPrimary,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(BentoCornerCard),
                    color = IOSCardBackground,
                    border = BorderStroke(1.dp, IOSCardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = Strings.get(context, "language_label", currentLang),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary
                        )
                        val autoLabelKey = if (java.util.Locale.getDefault().language.equals("ko", ignoreCase = true)) {
                            "language_auto_ko"
                        } else {
                            "language_auto_en"
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf("auto" to autoLabelKey, "ko" to "language_ko", "en" to "language_en").forEach { (mode, labelKey) ->
                                val selected = languageMode == mode
                                Surface(
                                    onClick = {
                                        AppPrefs.setLanguage(context, mode)
                                        languageMode = AppPrefs.getLanguageMode(context)
                                        currentLang = AppPrefs.getLanguage(context)
                                        if (isServiceRunning(context, FloatingOverlayService::class.java)) {
                                            val intent = Intent(context, FloatingOverlayService::class.java).apply {
                                                action = FloatingOverlayService.ACTION_UPDATE_SETTINGS
                                            }
                                            context.startService(intent)
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (selected) MintAccent else NavySurfaceElevated,
                                    border = BorderStroke(1.dp, if (selected) MintAccent else BorderStrokeColor),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(42.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                        Text(
                                            text = Strings.get(context, labelKey, currentLang),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) NavyBackground else TextPrimary,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                Surface(
                    onClick = {
                        val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${BuildConfig.APPLICATION_ID}"))
                        val played = runCatching { context.startActivity(market) }.isSuccess
                        if (!played) {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PLAY_STORE_WEB_URL)))
                            }.onFailure {
                                Toast.makeText(context, Strings.get(context, "rate_review_open_failed", currentLang), Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    shape = RoundedCornerShape(BentoCornerCard),
                    color = IOSCardBackground,
                    border = BorderStroke(1.dp, IOSCardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = Strings.get(context, "rate_review_title", currentLang),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary
                        )
                        Text(
                            text = Strings.get(context, "rate_review_desc", currentLang),
                            style = MaterialTheme.typography.bodySmall,
                            color = IOSSubText
                        )
                    }
                }
            }

            item {
                Surface(
                    onClick = {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, Strings.get(context, "recommend_share_text", currentLang))
                        }
                        runCatching {
                            context.startActivity(Intent.createChooser(send, Strings.get(context, "recommend_chooser_title", currentLang)))
                        }.onFailure {
                            Toast.makeText(context, Strings.get(context, "recommend_share_fail", currentLang), Toast.LENGTH_SHORT).show()
                        }
                    },
                    shape = RoundedCornerShape(BentoCornerCard),
                    color = IOSCardBackground,
                    border = BorderStroke(1.dp, IOSCardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = Strings.get(context, "recommend_title", currentLang),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary
                        )
                        Text(
                            text = Strings.get(context, "recommend_desc", currentLang),
                            style = MaterialTheme.typography.bodySmall,
                            color = IOSSubText
                        )
                    }
                }
            }

            item {
                Surface(
                    onClick = {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_POLICY_URL))
                        runCatching { context.startActivity(intent) }.onFailure {
                            Toast.makeText(
                                context,
                                Strings.get(context, "privacy_policy_open_failed", currentLang),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    shape = RoundedCornerShape(BentoCornerCard),
                    color = IOSCardBackground,
                    border = BorderStroke(1.dp, IOSCardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = Strings.get(context, "privacy_policy_title", currentLang),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary
                        )
                        Text(
                            text = Strings.get(context, "privacy_policy_desc", currentLang),
                            style = MaterialTheme.typography.bodySmall,
                            color = IOSSubText
                        )
                    }
                }
            }

            // UMP가 개인정보 옵션 진입점을 요구(REQUIRED)하는 지역에서만 보인다 — 한국 등 비대상 지역에는 숨김.
            if (privacyOptionsRequired) {
                item {
                    Surface(
                        onClick = {
                            val activity = context.findActivity()
                            if (activity != null) {
                                ConsentManager.showPrivacyOptionsForm(activity) { errorMessage ->
                                    if (errorMessage != null) {
                                        Toast.makeText(
                                            context,
                                            Strings.get(context, "privacy_options_open_failed", currentLang),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            }
                        },
                        shape = RoundedCornerShape(BentoCornerCard),
                        color = IOSCardBackground,
                        border = BorderStroke(1.dp, IOSCardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = Strings.get(context, "privacy_options_title", currentLang),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary
                            )
                            Text(
                                text = Strings.get(context, "privacy_options_desc", currentLang),
                                style = MaterialTheme.typography.bodySmall,
                                color = IOSSubText
                            )
                        }
                    }
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(BentoCornerCard),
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
                            color = TextPrimary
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
                                shape = RoundedCornerShape(14.dp),
                                color = IOSBlue,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                    Text(
                                        text = Strings.get(context, "backup_export", currentLang),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                        color = TextPrimary
                                    )
                                }
                            }
                            Surface(
                                onClick = {
                                    importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                                },
                                shape = RoundedCornerShape(14.dp),
                                color = NavySurfaceElevated,
                                border = BorderStroke(1.dp, BorderStrokeColor),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                    Text(
                                        text = Strings.get(context, "backup_import", currentLang),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                        color = TextPrimary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 하단: 함께 쓰기 좋은 앱 · 퀵터치 — 설치 시 '퀵터치 열기' / 미설치 시 'Play 스토어에서 보기'
            item {
                QuickTouchCompanionCard(
                    quickTouchInstalled = quickTouchInstalled,
                    currentLang = currentLang,
                    onOpenQuickTouch = { openQuickTouchApp(context) },
                    onOpenPlayStore = { openQuickTouchPlayStore(context) }
                )
            }
        }

        if (isWatchingAd) {
            AlertDialog(
                onDismissRequest = {},
                containerColor = IOSCardBackground,
                shape = RoundedCornerShape(24.dp),
                title = { Text(Strings.get(context, "ad_add_loading", currentLang), color = TextPrimary, fontWeight = FontWeight.Bold) },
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
                        .fillMaxHeight(0.85f)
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
                                color = TextPrimary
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
                                        Text("←", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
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
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                onClick = { showAppPickerInDialog = true },
                                shape = RoundedCornerShape(18.dp),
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
                                            color = TextPrimary.copy(alpha = 0.2f),
                                            modifier = Modifier.size(36.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                                Text("📱", fontSize = 18.sp)
                                            }
                                        }
                                        Text(
                                            text = Strings.get(context, "add_app_btn", currentLang),
                                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                                            color = TextPrimary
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
                                    desc = Strings.get(context, "flashlight_desc", currentLang),
                                    tint = WarningAmber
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
                                    desc = Strings.get(context, "system_panel_desc", currentLang),
                                    tint = VioletPrimary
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
                                    desc = Strings.get(context, "counter_desc", currentLang),
                                    tint = MintAccent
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
                                    desc = Strings.get(context, "stopwatch_desc", currentLang),
                                    tint = Color(0xFF58C7FF)
                                ) {
                                    val idx = selectedButtonIndex!!
                                    AppPrefs.setPackage(context, idx, "ACTION_STOPWATCH")
                                    buttonPackages = List(buttonCount) { i -> AppPrefs.getPackage(context, i) }
                                    selectedButtonIndex = null
                                    updateServiceButtons(context)
                                },
                                PickerAction(
                                    icon = "🔊",
                                    title = Strings.get(context, "volume_control", currentLang),
                                    desc = Strings.get(context, "volume_desc", currentLang),
                                    tint = WarningAmber
                                ) {
                                    val idx = selectedButtonIndex!!
                                    AppPrefs.setPackage(context, idx, "ACTION_VOLUME")
                                    buttonPackages = List(buttonCount) { i -> AppPrefs.getPackage(context, i) }
                                    selectedButtonIndex = null
                                    updateServiceButtons(context)
                                },
                                PickerAction(
                                    icon = "📶",
                                    title = Strings.get(context, "wifi_toggle", currentLang),
                                    desc = Strings.get(context, "wifi_desc", currentLang),
                                    tint = Color(0xFF2563EB)
                                ) {
                                    val idx = selectedButtonIndex!!
                                    AppPrefs.setPackage(context, idx, "ACTION_WIFI")
                                    buttonPackages = List(buttonCount) { i -> AppPrefs.getPackage(context, i) }
                                    selectedButtonIndex = null
                                    updateServiceButtons(context)
                                },
                                PickerAction(
                                    icon = "🔷",
                                    title = Strings.get(context, "bluetooth_toggle", currentLang),
                                    desc = Strings.get(context, "bluetooth_desc", currentLang),
                                    tint = Color(0xFF0EA5E9)
                                ) {
                                    val idx = selectedButtonIndex!!
                                    AppPrefs.setPackage(context, idx, "ACTION_BLUETOOTH")
                                    buttonPackages = List(buttonCount) { i -> AppPrefs.getPackage(context, i) }
                                    selectedButtonIndex = null
                                    updateServiceButtons(context)
                                },
                                PickerAction(
                                    icon = "📡",
                                    title = Strings.get(context, "data_toggle", currentLang),
                                    desc = Strings.get(context, "data_desc", currentLang),
                                    tint = Color(0xFF16A34A)
                                ) {
                                    val idx = selectedButtonIndex!!
                                    AppPrefs.setPackage(context, idx, "ACTION_DATA")
                                    buttonPackages = List(buttonCount) { i -> AppPrefs.getPackage(context, i) }
                                    selectedButtonIndex = null
                                    updateServiceButtons(context)
                                },
                                PickerAction(
                                    icon = "📍",
                                    title = Strings.get(context, "gps_toggle", currentLang),
                                    desc = Strings.get(context, "gps_desc", currentLang),
                                    tint = Color(0xFFE11D48)
                                ) {
                                    val idx = selectedButtonIndex!!
                                    AppPrefs.setPackage(context, idx, "ACTION_GPS")
                                    buttonPackages = List(buttonCount) { i -> AppPrefs.getPackage(context, i) }
                                    selectedButtonIndex = null
                                    updateServiceButtons(context)
                                },
                                PickerAction(
                                    icon = "🔔",
                                    title = Strings.get(context, "ringer_toggle", currentLang),
                                    desc = Strings.get(context, "ringer_desc", currentLang),
                                    tint = Color(0xFFF59E0B)
                                ) {
                                    val idx = selectedButtonIndex!!
                                    AppPrefs.setPackage(context, idx, "ACTION_RINGER")
                                    buttonPackages = List(buttonCount) { i -> AppPrefs.getPackage(context, i) }
                                    selectedButtonIndex = null
                                    updateServiceButtons(context)
                                },
                                PickerAction(
                                    icon = "🌙",
                                    title = Strings.get(context, "dark_mode_toggle", currentLang),
                                    desc = Strings.get(context, "dark_mode_desc", currentLang),
                                    tint = VioletPrimary
                                ) {
                                    val idx = selectedButtonIndex!!
                                    AppPrefs.setPackage(context, idx, "ACTION_DARK_MODE")
                                    buttonPackages = List(buttonCount) { i -> AppPrefs.getPackage(context, i) }
                                    selectedButtonIndex = null
                                    updateServiceButtons(context)
                                },
                                PickerAction(
                                    icon = "🎙️",
                                    title = Strings.get(context, "voice_toggle", currentLang),
                                    desc = Strings.get(context, "voice_toggle_desc", currentLang),
                                    tint = MintAccent
                                ) {
                                    val idx = selectedButtonIndex!!
                                    AppPrefs.setPackage(context, idx, "ACTION_VOICE_TOGGLE")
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
                                            val tileBgColor = action.tint.copy(alpha = 0.2f)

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
                                                        color = TextPrimary,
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
                                shape = RoundedCornerShape(14.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = NavyBackground,
                                    unfocusedContainerColor = NavyBackground,
                                    focusedBorderColor = MintAccent,
                                    unfocusedBorderColor = BorderStrokeColor,
                                    focusedTextColor = TextPrimary,
                                    unfocusedTextColor = TextPrimary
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
                                                        color = TextPrimary,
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
                            border = BorderStroke(1.dp, DangerRed),
                            modifier = Modifier.height(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 16.dp)) {
                                Text(
                                    text = Strings.get(context, "unset_config", currentLang),
                                    color = DangerRed,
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

/**
 * 하단 '함께 쓰기 좋은 앱 · 퀵터치' 카드 (C안 테마).
 *
 * 퀵터치(리모콘 스위치)의 블루투스 리모콘·보이스 터치 매크로를 소개하고,
 * 설치돼 있으면 '퀵터치 열기', 설치돼 있지 않으면 'Play 스토어에서 보기' 버튼을 보여 줍니다.
 */
@Composable
fun QuickTouchCompanionCard(
    quickTouchInstalled: Boolean,
    currentLang: String,
    onOpenQuickTouch: () -> Unit,
    onOpenPlayStore: () -> Unit
) {
    val context = LocalContext.current
    Surface(
        shape = RoundedCornerShape(BentoCornerCard),
        color = IOSCardBackground,
        border = BorderStroke(1.dp, IOSCardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Brush.linearGradient(listOf(VioletPrimary, VioletDeep)))
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_qs_voice),
                        contentDescription = null,
                        tint = TextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = Strings.get(context, "companion_quick_touch_title", currentLang),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
            }
            Text(
                text = Strings.get(context, "companion_quick_touch_desc", currentLang),
                style = MaterialTheme.typography.bodySmall,
                color = IOSSubText
            )
            Surface(
                onClick = if (quickTouchInstalled) onOpenQuickTouch else onOpenPlayStore,
                shape = RoundedCornerShape(14.dp),
                color = if (quickTouchInstalled) MintAccent else IOSBlue,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    Text(
                        text = Strings.get(
                            context,
                            if (quickTouchInstalled) "companion_quick_touch_open" else "companion_quick_touch_store",
                            currentLang
                        ),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                        color = if (quickTouchInstalled) NavyBackground else TextPrimary
                    )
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
    onLabelEditingChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
    isDragging: Boolean = false,
    dragOffsetY: Float = 0f
) {
    val context = LocalContext.current

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (isDragging) NavySurfaceElevated else IOSCardBackground,
        border = BorderStroke(if (isDragging) 2.dp else 1.dp, if (isDragging) MintAccent else IOSCardBorder),
        modifier = modifier.fillMaxWidth()
    ) {
        var groupState by remember(index, refreshTrigger) { mutableStateOf(AppPrefs.getButtonGroup(context, index)) }

        val isAppButton = !pkg.isNullOrEmpty() && !pkg.startsWith("ACTION_")
        // 일반 앱 버튼과 지원 대상 기능(ACTION_*) 버튼 모두 직접 지정 라벨을 입력할 수 있다.
        val supportsLabel = AppPrefs.supportsButtonLabel(pkg)
        var labelText by remember(index, pkg, refreshTrigger) {
            mutableStateOf(if (supportsLabel) AppPrefs.getButtonLabel(context, index).orEmpty() else "")
        }
        var labelDirty by remember(index, pkg) { mutableStateOf(false) }
        var wasLabelFocused by remember(index, pkg) { mutableStateOf(false) }
        val focusManager = LocalFocusManager.current
        DisposableEffect(index, pkg) {
            onDispose {
                // 라벨 입력 중에 카드가 화면에서 사라지면 부모의 편집 상태를 해제한다.
                if (wasLabelFocused) {
                    wasLabelFocused = false
                    onLabelEditingChanged(false)
                }
                // 라벨을 고치고 다른 화면으로 바로 떠나도 플로팅 버튼에 반영되게 한다.
                if (labelDirty) {
                    labelDirty = false
                    updateServiceButtons(context)
                }
            }
        }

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
                    "ACTION_DATA" -> Strings.get(context, "data_toggle", currentLang)
                    "ACTION_DARK_MODE" -> Strings.get(context, "dark_mode_toggle", currentLang)
                    "ACTION_SYSTEM_PANEL" -> Strings.get(context, "system_panel", currentLang)
                    "ACTION_VOICE_TOGGLE" -> Strings.get(context, "voice_toggle", currentLang)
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
                            text = "${Strings.get(context, "btn_prefix", currentLang)}${index + 1}",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary
                        )
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = NavySurfaceElevated
                        ) {
                            Text(
                                text = Strings.get(context, "drag_reorder_hint", currentLang),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = IOSSubText
                            )
                        }
                    }
                    Text(
                        text = resolvedLabel,
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary,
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
                        checkedThumbColor = TextPrimary,
                        checkedTrackColor = MintAccent,
                        checkedBorderColor = MintAccent,
                        uncheckedThumbColor = TextSecondary,
                        uncheckedTrackColor = NavySurfaceElevated,
                        uncheckedBorderColor = BorderStrokeColor
                    ),
                    modifier = Modifier.scale(0.9f)
                )
            }

            if (supportsLabel) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = labelText,
                    onValueChange = { newValue ->
                        // 좌우로 긴 라벨은 1줄 말줄임(END)이라 플로팅 버튼에서 읽히는 길이(12자)로 제한한다.
                        val limited = newValue.take(AppPrefs.MAX_BUTTON_LABEL_LENGTH)
                        labelText = limited
                        labelDirty = true
                        AppPrefs.setButtonLabel(context, index, limited)
                    },
                    placeholder = {
                        Text(
                            text = Strings.get(context, "floating_label_hint", currentLang),
                            color = IOSSubText,
                            style = MaterialTheme.typography.bodySmall
                        )
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(color = TextPrimary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        focusManager.clearFocus()
                        if (labelDirty) {
                            labelDirty = false
                            updateServiceButtons(context)
                        }
                    }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { state ->
                            if (state.isFocused) {
                                wasLabelFocused = true
                                onLabelEditingChanged(true)
                            } else if (wasLabelFocused) {
                                wasLabelFocused = false
                                onLabelEditingChanged(false)
                                if (labelDirty) {
                                    labelDirty = false
                                    updateServiceButtons(context)
                                }
                            }
                        },
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = NavyBackground,
                        unfocusedContainerColor = NavyBackground,
                        focusedBorderColor = MintAccent,
                        unfocusedBorderColor = BorderStrokeColor,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedPlaceholderColor = IOSSubText,
                        unfocusedPlaceholderColor = IOSSubText
                    )
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(Strings.get(context, "group", currentLang), style = MaterialTheme.typography.bodySmall, color = IOSSubText)
                listOf(1 to Strings.get(context, "group_1", currentLang), 2 to Strings.get(context, "group_2", currentLang), 3 to Strings.get(context, "group_3", currentLang)).forEach { (grpId, label) ->
                    // 그룹 색은 라벨(그룹1(빨강)·그룹2(노랑)·그룹3(파랑))과 플로팅 버튼 테두리 색에 맞춘다.
                    val chipColor = when(grpId) {
                        1 -> Color(0xFFEF4444)
                        2 -> Color(0xFFFFD700)
                        3 -> Color(0xFF3B82F6)
                        else -> Color(0xFF3B82F6)
                    }
                    val isGroupSelected = groupState == grpId
                    Surface(
                        onClick = {
                            groupState = grpId
                            AppPrefs.setButtonGroup(context, index, grpId)
                            BaroAnalytics.logGroupChange(context)
                            if (isServiceRunning(context, FloatingOverlayService::class.java)) {
                                val intent = Intent(context, FloatingOverlayService::class.java).apply {
                                    action = FloatingOverlayService.ACTION_UPDATE_SETTINGS
                                }
                                context.startService(intent)
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isGroupSelected) chipColor else NavySurfaceElevated,
                        border = BorderStroke(1.dp, if (isGroupSelected) chipColor else BorderStrokeColor),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isGroupSelected) (if (grpId == 2) NavyBackground else TextPrimary) else TextSecondary,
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
                    shape = RoundedCornerShape(14.dp),
                    color = IOSBlue,
                    modifier = Modifier.height(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 20.dp)) {
                        Text(
                            text = Strings.get(context, "change", currentLang),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary
                        )
                    }
                }
                if (canDelete) {
                    Spacer(modifier = Modifier.width(6.dp))
                    TextButton(
                        onClick = onDeleteClick,
                        contentPadding = PaddingValues(2.dp)
                    ) {
                        Text(Strings.get(context, "delete", currentLang), style = MaterialTheme.typography.labelSmall, color = IOSRed, fontWeight = FontWeight.Bold)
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
