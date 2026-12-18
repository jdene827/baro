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
    private const val DEFAULT_BUTTON_COUNT = 3
    const val MIN_BUTTON_COUNT = 1
    const val MAX_FREE_BUTTON_COUNT = 10
    const val MIN_TRANSPARENCY_ALPHA = 0.10f
    val DEFAULT_PANEL_ITEMS: List<String> = listOf(
        "wifi", "bluetooth", "data", "gps", "ringer", "dark", "volume", "brightness"
    )

    @Volatile
    private var cachedPrefs: SharedPreferences? = null
    @Volatile
    private var cachedRewardPrefs: SharedPreferences? = null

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
        prefs.edit().putString("$KEY_BUTTON_PACKAGE$buttonIndex", packageName).apply()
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

    fun getButtonCount(context: Context): Int {
        // 기본은 3개며, 사용자가 삭제해 1개까지 줄일 수 있다. 4개 이상 쓰던 사용자는 개수·배치·패키지가 그대로 유지된다.
        val count = rewardPreferences(context).getInt(KEY_REWARDED_BUTTON_COUNT, DEFAULT_BUTTON_COUNT)
        return count.coerceAtLeast(MIN_BUTTON_COUNT)
    }

    fun setButtonCount(context: Context, count: Int) {
        rewardPreferences(context).edit().putInt(KEY_REWARDED_BUTTON_COUNT, count.coerceAtLeast(MIN_BUTTON_COUNT)).apply()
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

    fun addRewardedButton(context: Context): Int {
        val prefs = rewardPreferences(context)
        val currentCount = getButtonCount(context)
        if (currentCount < MAX_FREE_BUTTON_COUNT) {
            val newCount = currentCount + 1
            prefs.edit().putInt(KEY_REWARDED_BUTTON_COUNT, newCount).apply()
            return newCount
        }
        return currentCount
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

            editor.putString("$KEY_BUTTON_PACKAGE$i", nextPkg)
            editor.putInt("$KEY_BUTTON_X$i", nextX)
            editor.putInt("$KEY_BUTTON_Y$i", nextY)
            editor.putInt("$KEY_COUNTER$i", nextCounter)
            editor.putBoolean("$KEY_BUTTON_ENABLED$i", nextEnabled)
            editor.putInt("$KEY_BUTTON_GROUP$i", nextGroup)
        }

        editor.remove("$KEY_BUTTON_PACKAGE${count - 1}")
        editor.remove("$KEY_BUTTON_X${count - 1}")
        editor.remove("$KEY_BUTTON_Y${count - 1}")
        editor.remove("$KEY_COUNTER${count - 1}")
        editor.remove("$KEY_BUTTON_ENABLED${count - 1}")
        editor.remove("$KEY_BUTTON_GROUP${count - 1}")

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
            val counter: Int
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
                    counter = getCounter(context, i)
                )
            )
        }

        val moved = buttons.removeAt(fromIndex)
        buttons.add(toIndex, moved)

        for (i in buttons.indices) {
            val b = buttons[i]
            setPackage(context, i, b.pkg)
            setEnabled(context, i, b.enabled)
            setButtonGroup(context, i, b.group)
            setPosition(context, i, b.posX, b.posY)
            setCounter(context, i, b.counter)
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
}
