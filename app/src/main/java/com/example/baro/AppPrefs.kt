package com.example.baro

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageInfo
import java.util.Locale

object AppPrefs {
    private const val PREF_NAME = "floating_app_prefs"
    private const val REWARD_PREF_NAME = "reward_entitlement_prefs"
    private const val KEY_BUTTON_PACKAGE = "button_package_"
    private const val KEY_BUTTON_X = "button_x_"
    private const val KEY_BUTTON_Y = "button_y_"
    private const val KEY_BUTTON_SIZE = "button_size"
    private const val KEY_REWARDED_BUTTON_COUNT = "rewarded_button_count"
    private const val LEGACY_KEY_BUTTON_COUNT = "button_count"
    private const val KEY_COUNTER = "counter_value_"
    private const val KEY_BUTTON_ENABLED = "button_enabled_"
    private const val KEY_REWARD_STATE_MIGRATED = "reward_state_migrated"
    private const val KEY_POSITION_LOCKED = "position_locked"
    private const val KEY_GROUPING_ENABLED = "grouping_enabled"
    private const val KEY_SUB_BUTTONS_VISIBLE = "sub_buttons_visible"
    private const val KEY_TRANSPARENT_MODE = "transparent_mode"
    private const val KEY_TRANSPARENCY_ALPHA = "transparency_alpha"
    private const val KEY_PANEL_ITEM_ORDER = "panel_item_order"
    private const val KEY_MAIN_BUTTON_X = "main_button_x"
    private const val KEY_MAIN_BUTTON_Y = "main_button_y"
    private const val KEY_BUTTON_GROUP = "button_group_"
    private const val KEY_LANGUAGE = "app_language"
    private const val KEY_LAST_UPDATE_PROMPT_TIME = "last_update_prompt_time"
    private const val KEY_BUTTON_LABEL = "button_label_"
    private const val KEY_REVIEW_PROMPT_SHOWN = "review_prompt_shown"
    private const val KEY_FLOATING_USE_COUNT = "floating_use_count"
    private const val KEY_REVIEW_FIRST_OPEN_TIME = "review_first_open_time"
    private const val KEY_REVIEW_LAST_AD_TIME = "review_last_ad_time"
    private const val KEY_DAILY_LAST_OPENED_AT_MS = "daily_last_opened_at_ms"
    private const val KEY_DAILY_MANUAL_ENABLED = "daily_manual_enabled"
    private const val DEFAULT_BUTTON_COUNT = 3
    const val MIN_BUTTON_COUNT = 1
    /**
     * 설정 백업/복원(JSON)에서만 쓰는 방어용 상한.
     * 앱에서 보상형 광고로 버튼을 추가하는 데는 상한이 없다(기본 3개 무료 + 광고 1회당 1개씩 계속 추가).
     * 손상되거나 비정상으로 큰 백업 파일이 슬롯을 대량으로 만들지 않도록 막는 용도다.
     */
    const val MAX_RESTORE_BUTTON_COUNT = 100
    const val MIN_TRANSPARENCY_ALPHA = 0.10f
    /** 플로팅 라벨(직접 지정) 최대 글자 수. 좁은 플로팅 버튼에서 말줄임 없이 읽히는 길이에 맞춘다. */
    const val MAX_BUTTON_LABEL_LENGTH = 12

    /**
     * 플로팅 라벨(직접 지정)을 지원하는 기능(ACTION_*) 버튼.
     * 카운터·스탑워치·볼륨(ACTION_COUNTER/STOPWATCH/VOLUME)은 가운데 숫자·시간·퍼센트 표시가
     * 하단 라벨 자리와 겹칠 수 있어 제외한다(기존 동작 유지).
     */
    val LABEL_SUPPORTED_ACTIONS: Set<String> = setOf(
        "ACTION_FLASHLIGHT",
        "ACTION_SYSTEM_PANEL",
        "ACTION_WIFI",
        "ACTION_BLUETOOTH",
        "ACTION_GPS",
        "ACTION_RINGER",
        "ACTION_DATA",
        "ACTION_DARK_MODE",
        "ACTION_VOICE_TOGGLE",
    )

    /**
     * 이 슬롯이 플로팅 라벨(직접 지정)을 지원하는지 돌려준다.
     * 일반 앱 버튼과 [LABEL_SUPPORTED_ACTIONS] 기능 버튼이 대상이며, 미지정(null)·그 밖의 ACTION_* 은 제외한다.
     */
    fun supportsButtonLabel(packageName: String?): Boolean {
        if (packageName.isNullOrEmpty()) return false
        return !packageName.startsWith("ACTION_") || packageName in LABEL_SUPPORTED_ACTIONS
    }
    val DEFAULT_PANEL_ITEMS: List<String> = listOf(
        "wifi", "bluetooth", "data", "gps", "ringer", "dark", "volume", "brightness"
    )

    @Volatile
    private var cachedPrefs: SharedPreferences? = null
    @Volatile
    private var cachedRewardPrefs: SharedPreferences? = null

    /** 단위 테스트에서 캐시된 SharedPreferences를 직접 주입하기 위한 내부 훅. */
    internal fun setPreferencesForTest(prefs: SharedPreferences, rewardPrefs: SharedPreferences) {
        cachedPrefs = prefs
        cachedRewardPrefs = rewardPrefs
    }

    private fun getPrefs(context: Context): SharedPreferences {
        var p = cachedPrefs
        if (p == null) {
            synchronized(this) {
                p = cachedPrefs
                if (p == null) {
                    p = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                    cachedPrefs = p
                }
            }
        }
        return p!!
    }

    private fun rewardPreferences(context: Context): SharedPreferences {
        var p = cachedRewardPrefs
        if (p == null) {
            synchronized(this) {
                p = cachedRewardPrefs
                if (p == null) {
                    val appContext = context.applicationContext
                    p = appContext.getSharedPreferences(REWARD_PREF_NAME, Context.MODE_PRIVATE)
                    cachedRewardPrefs = p
                    if (!p!!.getBoolean(KEY_REWARD_STATE_MIGRATED, false)) {
                        migrateLegacyRewardState(appContext, p!!)
                    }
                }
            }
        }
        return p!!
    }

    private fun migrateLegacyRewardState(context: Context, rewardPrefs: SharedPreferences) {
        if (rewardPrefs.getBoolean(KEY_REWARD_STATE_MIGRATED, false)) return
        val legacyPrefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val packageInfo = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull() ?: return

        val isExistingInstallUpgrade = migrationInstallType(packageInfo) ?: return
        migrateLegacyRewardState(rewardPrefs, legacyPrefs, isExistingInstallUpgrade)
    }

    internal fun migrationInstallType(packageInfo: PackageInfo?): Boolean? {
        if (packageInfo == null) return null

        val firstInstallTime = packageInfo.firstInstallTime
        val lastUpdateTime = packageInfo.lastUpdateTime
        if (firstInstallTime <= 0L || lastUpdateTime <= 0L) return null

        return when {
            firstInstallTime < lastUpdateTime -> true
            firstInstallTime == lastUpdateTime -> false
            else -> null
        }
    }

    internal fun migrateLegacyRewardState(
        rewardPrefs: SharedPreferences,
        legacyPrefs: SharedPreferences,
        isExistingInstallUpgrade: Boolean?
    ) {
        if (rewardPrefs.getBoolean(KEY_REWARD_STATE_MIGRATED, false)) {
            // 이미 이전을 마쳤어도 레거시 잔여 키는 정리해 둔다(만료 키는 더 이상 쓰지 않는다).
            clearLegacyRewardState(legacyPrefs)
            return
        }

        if (isExistingInstallUpgrade == null) return

        val rewardEditor = rewardPrefs.edit()
        if (isExistingInstallUpgrade) {
            rewardEditor.putInt(
                KEY_REWARDED_BUTTON_COUNT,
                legacyPrefs.getInt(LEGACY_KEY_BUTTON_COUNT, DEFAULT_BUTTON_COUNT)
            )
        } else {
            rewardEditor.putInt(KEY_REWARDED_BUTTON_COUNT, DEFAULT_BUTTON_COUNT)
        }

        if (!rewardEditor.commit()) return
        if (!rewardPrefs.edit().putBoolean(KEY_REWARD_STATE_MIGRATED, true).commit()) return

        clearLegacyRewardState(legacyPrefs)
    }

    private fun clearLegacyRewardState(legacyPrefs: SharedPreferences) {
        val editor = legacyPrefs.edit().remove(LEGACY_KEY_BUTTON_COUNT)
        editor.commit()
    }

    fun getPackage(context: Context, buttonIndex: Int): String? {
        val prefs = getPrefs(context)
        return prefs.getString("$KEY_BUTTON_PACKAGE$buttonIndex", null)
    }

    fun setPackage(context: Context, buttonIndex: Int, packageName: String?) {
        val prefs = getPrefs(context)
        val previous = prefs.getString("$KEY_BUTTON_PACKAGE$buttonIndex", null)
        val editor = prefs.edit().putString("$KEY_BUTTON_PACKAGE$buttonIndex", packageName)
        // 다른 앱/기능으로 바꾸면 슬롯에 남아 있던 사용자 지정 라벨은 지운다(새 앱 이름이 기본이 되게).
        if (previous != packageName) {
            editor.remove("$KEY_BUTTON_LABEL$buttonIndex")
        }
        editor.apply()
    }

    /**
     * 직접 지정 라벨을 저장·복원용으로 정리한다(앞뒤 공백 제거, 최대 [MAX_BUTTON_LABEL_LENGTH]자).
     * 비어 있으면 null을 돌려줘 기본 앱 이름을 쓰게 한다.
     */
    fun sanitizeButtonLabel(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        return trimmed.take(MAX_BUTTON_LABEL_LENGTH).trim().takeIf { it.isNotEmpty() }
    }

    /** 플로팅 버튼에 사용자가 직접 지정한 라벨. 비어 있으면 null. */
    fun getButtonLabel(context: Context, buttonIndex: Int): String? {
        val prefs = getPrefs(context)
        return sanitizeButtonLabel(prefs.getString("$KEY_BUTTON_LABEL$buttonIndex", null))
    }

    /** 플로팅 버튼의 사용자 지정 라벨을 저장한다. 비우면 null/빈 문자열로 저장해 기본 앱 이름을 쓰게 한다. */
    fun setButtonLabel(context: Context, buttonIndex: Int, label: String?) {
        val prefs = getPrefs(context)
        val sanitized = sanitizeButtonLabel(label)
        if (sanitized == null) {
            prefs.edit().remove("$KEY_BUTTON_LABEL$buttonIndex").apply()
        } else {
            prefs.edit().putString("$KEY_BUTTON_LABEL$buttonIndex", sanitized).apply()
        }
    }

    fun isReviewPromptShown(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_REVIEW_PROMPT_SHOWN, false)
    }

    fun setReviewPromptShown(context: Context, shown: Boolean) {
        // 평생 최대 1회 요청을 보장하기 위해 commit으로 즉시 기록한다.
        getPrefs(context).edit().putBoolean(KEY_REVIEW_PROMPT_SHOWN, shown).commit()
    }

    fun getFloatingUseCount(context: Context): Int {
        return getPrefs(context).getInt(KEY_FLOATING_USE_COUNT, 0)
    }

    fun incrementFloatingUseCount(context: Context): Int {
        val prefs = getPrefs(context)
        val count = prefs.getInt(KEY_FLOATING_USE_COUNT, 0) + 1
        prefs.edit().putInt(KEY_FLOATING_USE_COUNT, count).apply()
        return count
    }

    fun getReviewFirstOpenTime(context: Context): Long {
        return getPrefs(context).getLong(KEY_REVIEW_FIRST_OPEN_TIME, 0L)
    }

    fun ensureReviewFirstOpenTime(context: Context): Long {
        val prefs = getPrefs(context)
        val existing = prefs.getLong(KEY_REVIEW_FIRST_OPEN_TIME, 0L)
        if (existing > 0L) return existing
        val now = System.currentTimeMillis()
        prefs.edit().putLong(KEY_REVIEW_FIRST_OPEN_TIME, now).apply()
        return now
    }

    fun getReviewLastAdTime(context: Context): Long {
        return getPrefs(context).getLong(KEY_REVIEW_LAST_AD_TIME, 0L)
    }

    fun setReviewLastAdTime(context: Context, timeMillis: Long) {
        getPrefs(context).edit().putLong(KEY_REVIEW_LAST_AD_TIME, timeMillis).apply()
    }

    fun getPosition(context: Context, buttonIndex: Int, defaultX: Int, defaultY: Int): Pair<Int, Int> {
        val prefs = getPrefs(context)
        val x = prefs.getInt("$KEY_BUTTON_X$buttonIndex", defaultX)
        val y = prefs.getInt("$KEY_BUTTON_Y$buttonIndex", defaultY)
        return Pair(x, y)
    }

    fun setPosition(context: Context, buttonIndex: Int, x: Int, y: Int) {
        val prefs = getPrefs(context)
        prefs.edit().putInt("$KEY_BUTTON_X$buttonIndex", x).putInt("$KEY_BUTTON_Y$buttonIndex", y).apply()
    }

    fun getSize(context: Context): Int {
        val prefs = getPrefs(context)
        return prefs.getInt(KEY_BUTTON_SIZE, 120).coerceIn(100, 200)
    }

    fun setSize(context: Context, size: Int) {
        val prefs = getPrefs(context)
        prefs.edit().putInt(KEY_BUTTON_SIZE, size).apply()
    }

    fun getButtonCount(context: Context): Int = getButtonCount(rewardPreferences(context))

    internal fun getButtonCount(rewardPrefs: SharedPreferences): Int {
        // 기본은 3개며, 사용자가 삭제해 1개까지 줄일 수 있다. 4개 이상 쓰던 사용자는 개수·배치·패키지가 그대로 유지된다.
        // 보상형 광고로 추가한 버튼 수에는 상한이 없다.
        val count = rewardPrefs.getInt(KEY_REWARDED_BUTTON_COUNT, DEFAULT_BUTTON_COUNT)
        return count.coerceAtLeast(MIN_BUTTON_COUNT)
    }

    fun setButtonCount(context: Context, count: Int) {
        setButtonCount(rewardPreferences(context), count)
    }

    internal fun setButtonCount(rewardPrefs: SharedPreferences, count: Int) {
        rewardPrefs.edit().putInt(KEY_REWARDED_BUTTON_COUNT, count.coerceAtLeast(MIN_BUTTON_COUNT)).apply()
    }

    fun addFreeButton(context: Context): Int {
        val currentCount = getButtonCount(context)
        if (currentCount < DEFAULT_BUTTON_COUNT) {
            val newCount = currentCount + 1
            setButtonCount(context, newCount)
            return newCount
        }
        return currentCount
    }

    /** 보상형 광고 1회 시청 보상: 버튼 1개 추가. 개수 상한 없이 계속 추가할 수 있다. */
    fun addRewardedButton(context: Context): Int = addRewardedButton(rewardPreferences(context))

    internal fun addRewardedButton(rewardPrefs: SharedPreferences): Int {
        val currentCount = getButtonCount(rewardPrefs)
        val newCount = if (currentCount < Int.MAX_VALUE) currentCount + 1 else currentCount
        rewardPrefs.edit().putInt(KEY_REWARDED_BUTTON_COUNT, newCount).apply()
        return newCount
    }

    fun isEnabled(context: Context, index: Int): Boolean {
        val prefs = getPrefs(context)
        return prefs.getBoolean("$KEY_BUTTON_ENABLED$index", true)
    }

    fun setEnabled(context: Context, index: Int, enabled: Boolean) {
        val prefs = getPrefs(context)
        prefs.edit().putBoolean("$KEY_BUTTON_ENABLED$index", enabled).apply()
    }

    fun deleteButton(context: Context, index: Int) {
        val count = getButtonCount(context)
        if (count <= MIN_BUTTON_COUNT) return
        val prefs = getPrefs(context)
        val rewardPrefs = rewardPreferences(context)
        val editor = prefs.edit()
        val rewardEditor = rewardPrefs.edit()

        for (i in index until count - 1) {
            val nextPkg = prefs.getString("$KEY_BUTTON_PACKAGE${i + 1}", null)
            val nextX = prefs.getInt("$KEY_BUTTON_X${i + 1}", 100)
            val nextY = prefs.getInt("$KEY_BUTTON_Y${i + 1}", 100)
            val nextCounter = prefs.getInt("$KEY_COUNTER${i + 1}", 0)
            val nextEnabled = prefs.getBoolean("$KEY_BUTTON_ENABLED${i + 1}", true)
            val nextGroup = prefs.getInt("$KEY_BUTTON_GROUP${i + 1}", 1)
            val nextLabel = prefs.getString("$KEY_BUTTON_LABEL${i + 1}", null)

            editor.putString("$KEY_BUTTON_PACKAGE$i", nextPkg)
            editor.putInt("$KEY_BUTTON_X$i", nextX)
            editor.putInt("$KEY_BUTTON_Y$i", nextY)
            editor.putInt("$KEY_COUNTER$i", nextCounter)
            editor.putBoolean("$KEY_BUTTON_ENABLED$i", nextEnabled)
            editor.putInt("$KEY_BUTTON_GROUP$i", nextGroup)
            editor.putString("$KEY_BUTTON_LABEL$i", nextLabel)
        }

        editor.remove("$KEY_BUTTON_PACKAGE${count - 1}")
        editor.remove("$KEY_BUTTON_X${count - 1}")
        editor.remove("$KEY_BUTTON_Y${count - 1}")
        editor.remove("$KEY_COUNTER${count - 1}")
        editor.remove("$KEY_BUTTON_ENABLED${count - 1}")
        editor.remove("$KEY_BUTTON_GROUP${count - 1}")
        editor.remove("$KEY_BUTTON_LABEL${count - 1}")

        editor.apply()
        rewardEditor.putInt(KEY_REWARDED_BUTTON_COUNT, count - 1).apply()
    }

    fun clearButtonSlot(context: Context, index: Int) {
        getPrefs(context).edit()
            .remove("$KEY_BUTTON_PACKAGE$index")
            .remove("$KEY_BUTTON_X$index")
            .remove("$KEY_BUTTON_Y$index")
            .remove("$KEY_COUNTER$index")
            .remove("$KEY_BUTTON_ENABLED$index")
            .remove("$KEY_BUTTON_GROUP$index")
            .remove("$KEY_BUTTON_LABEL$index")
            .apply()
    }

    fun getCounter(context: Context, index: Int): Int {
        val prefs = getPrefs(context)
        return prefs.getInt("$KEY_COUNTER$index", 0)
    }

    fun incrementCounter(context: Context, index: Int): Int {
        val prefs = getPrefs(context)
        val count = prefs.getInt("$KEY_COUNTER$index", 0) + 1
        prefs.edit().putInt("$KEY_COUNTER$index", count).apply()
        return count
    }

    fun setCounter(context: Context, index: Int, value: Int) {
        val prefs = getPrefs(context)
        prefs.edit().putInt("$KEY_COUNTER$index", value).apply()
    }

    fun isPositionLocked(context: Context): Boolean {
        val prefs = getPrefs(context)
        return prefs.getBoolean(KEY_POSITION_LOCKED, false)
    }

    fun setPositionLocked(context: Context, locked: Boolean) {
        val prefs = getPrefs(context)
        prefs.edit().putBoolean(KEY_POSITION_LOCKED, locked).apply()
    }

    fun isGroupingEnabled(context: Context): Boolean {
        val prefs = getPrefs(context)
        return prefs.getBoolean(KEY_GROUPING_ENABLED, false)
    }

    fun setGroupingEnabled(context: Context, enabled: Boolean) {
        val prefs = getPrefs(context)
        prefs.edit().putBoolean(KEY_GROUPING_ENABLED, enabled).apply()
    }

    fun isSubButtonsVisible(context: Context): Boolean {
        val prefs = getPrefs(context)
        return prefs.getBoolean(KEY_SUB_BUTTONS_VISIBLE, true)
    }

    fun setSubButtonsVisible(context: Context, visible: Boolean) {
        val prefs = getPrefs(context)
        prefs.edit().putBoolean(KEY_SUB_BUTTONS_VISIBLE, visible).apply()
    }

    fun isTransparentMode(context: Context): Boolean {
        return getTransparencyAlpha(context) < 1.0f
    }

    fun setTransparentMode(context: Context, transparent: Boolean) {
        setTransparencyAlpha(context, if (transparent) 0.35f else 1.0f)
    }

    fun getTransparencyAlpha(context: Context): Float {
        val prefs = getPrefs(context)
        return prefs.getFloat(KEY_TRANSPARENCY_ALPHA, 1.0f).coerceIn(MIN_TRANSPARENCY_ALPHA, 1.0f)
    }

    fun setTransparencyAlpha(context: Context, alpha: Float) {
        val prefs = getPrefs(context)
        prefs.edit().putFloat(KEY_TRANSPARENCY_ALPHA, alpha.coerceIn(MIN_TRANSPARENCY_ALPHA, 1.0f)).apply()
    }

    fun getMainButtonPosition(context: Context, defaultX: Int = 40, defaultY: Int = 100): Pair<Int, Int> {
        val prefs = getPrefs(context)
        val x = prefs.getInt(KEY_MAIN_BUTTON_X, defaultX)
        val y = prefs.getInt(KEY_MAIN_BUTTON_Y, defaultY)
        return Pair(x, y)
    }

    fun setMainButtonPosition(context: Context, x: Int, y: Int) {
        val prefs = getPrefs(context)
        prefs.edit().putInt(KEY_MAIN_BUTTON_X, x).putInt(KEY_MAIN_BUTTON_Y, y).apply()
    }

    fun getButtonGroup(context: Context, index: Int): Int {
        val prefs = getPrefs(context)
        return prefs.getInt("$KEY_BUTTON_GROUP$index", 1)
    }

    fun setButtonGroup(context: Context, index: Int, groupId: Int) {
        val prefs = getPrefs(context)
        prefs.edit().putInt("$KEY_BUTTON_GROUP$index", groupId).apply()
    }

    fun getMainButtonGroup(context: Context): Int {
        return 1
    }

    fun setMainButtonGroup(context: Context, groupId: Int) {
        // Fixed to Group 1
    }

    fun getLanguage(context: Context): String {
        val mode = getLanguageMode(context)
        if (mode == "ko" || mode == "en") return mode
        val deviceLang = Locale.getDefault().language
        return if (deviceLang.equals("ko", ignoreCase = true)) "ko" else "en"
    }

    fun getLanguageMode(context: Context): String {
        val prefs = getPrefs(context)
        return prefs.getString(KEY_LANGUAGE, "auto") ?: "auto"
    }

    fun setLanguage(context: Context, lang: String) {
        val prefs = getPrefs(context)
        when (lang) {
            "auto" -> prefs.edit().remove(KEY_LANGUAGE).apply()
            "ko", "en" -> prefs.edit().putString(KEY_LANGUAGE, lang).apply()
        }
    }

    fun moveButton(context: Context, fromIndex: Int, toIndex: Int) {
        if (fromIndex == toIndex) return
        val count = getButtonCount(context)
        if (fromIndex !in 0 until count || toIndex !in 0 until count) return

        data class ButtonData(
            val pkg: String?,
            val enabled: Boolean,
            val group: Int,
            val posX: Int,
            val posY: Int,
            val counter: Int,
            val label: String?
        )

        val buttons = mutableListOf<ButtonData>()
        for (i in 0 until count) {
            val pos = getPosition(context, i, 100, 100 + (i + 1) * 130)
            buttons.add(
                ButtonData(
                    pkg = getPackage(context, i),
                    enabled = isEnabled(context, i),
                    group = getButtonGroup(context, i),
                    posX = pos.first,
                    posY = pos.second,
                    counter = getCounter(context, i),
                    label = getButtonLabel(context, i)
                )
            )
        }

        val moved = buttons.removeAt(fromIndex)
        buttons.add(toIndex, moved)

        for (i in buttons.indices) {
            val b = buttons[i]
            // setPackage는 패키지가 바뀔 때 라벨을 지우므로, 먼저 패키지를 쓴 뒤 라벨을 되살린다.
            setPackage(context, i, b.pkg)
            setEnabled(context, i, b.enabled)
            setButtonGroup(context, i, b.group)
            setPosition(context, i, b.posX, b.posY)
            setCounter(context, i, b.counter)
            setButtonLabel(context, i, b.label)
        }
    }

    fun getLastUpdatePromptTime(context: Context): Long {
        val prefs = getPrefs(context)
        return prefs.getLong(KEY_LAST_UPDATE_PROMPT_TIME, 0L)
    }

    fun setLastUpdatePromptTime(context: Context, timeMillis: Long) {
        val prefs = getPrefs(context)
        prefs.edit().putLong(KEY_LAST_UPDATE_PROMPT_TIME, timeMillis).apply()
    }

    fun hasPanelItemOrder(context: Context): Boolean {
        return getPrefs(context).contains(KEY_PANEL_ITEM_ORDER)
    }

    fun getPanelItemOrder(context: Context): List<String> {
        val prefs = getPrefs(context)
        val raw = prefs.getString(KEY_PANEL_ITEM_ORDER, null) ?: return emptyList()
        return sanitizePanelItemOrder(raw.split(","))
    }

    /**
     * 저장된 패널 항목 순서를 정리한다(알려진 항목만, 중복 제거, 순서 유지).
     */
    fun sanitizePanelItemOrder(order: List<String>): List<String> {
        val known = DEFAULT_PANEL_ITEMS.toSet()
        return order.map { it.trim() }.filter { it in known }.distinct()
    }

    /**
     * 실제로 화면에 보여 줄 패널 항목 목록. 저장값이 없거나 손상돼 비어 있으면 기본 목록을 쓴다.
     * (사용자가 저장한 유효한 목록은 체크 해제한 항목까지 그대로 존중한다.)
     */
    fun getEffectivePanelItemOrder(context: Context): List<String> {
        if (!hasPanelItemOrder(context)) return DEFAULT_PANEL_ITEMS
        val saved = getPanelItemOrder(context)
        return if (saved.isEmpty()) DEFAULT_PANEL_ITEMS else saved
    }

    /**
     * 패널 항목 목록을 저장한다. 빈 목록은 저장하지 않아 최소 1개 항목을 항상 유지한다.
     * apply() 대신 commit()으로 저장해 즉시(서비스/앱 재시작 후에도) 반영을 보장한다.
     */
    fun savePanelItemOrder(context: Context, order: List<String>): Boolean {
        val sanitized = sanitizePanelItemOrder(order)
        if (sanitized.isEmpty()) return false
        return getPrefs(context).edit()
            .putString(KEY_PANEL_ITEM_ORDER, sanitized.joinToString(","))
            .commit()
    }

    fun resetPanelItemOrder(context: Context) {
        getPrefs(context).edit().remove(KEY_PANEL_ITEM_ORDER).commit()
    }

    fun recordDailyAppOpened(context: Context, nowMs: Long = System.currentTimeMillis()) {
        getPrefs(context).edit().putLong(KEY_DAILY_LAST_OPENED_AT_MS, nowMs).apply()
    }

    fun getDailyLastOpenedAtMs(context: Context): Long =
        getPrefs(context).getLong(KEY_DAILY_LAST_OPENED_AT_MS, 0L)

    fun isDailyManualEnabled(context: Context): Boolean =
        getPrefs(context).getBoolean(KEY_DAILY_MANUAL_ENABLED, true)

    fun setDailyManualEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_DAILY_MANUAL_ENABLED, enabled).apply()
    }

    fun isDailyActivationActive(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean =
        DailyActivationPolicy.isActive(
            getDailyLastOpenedAtMs(context),
            nowMs,
            isDailyManualEnabled(context)
        )
}
