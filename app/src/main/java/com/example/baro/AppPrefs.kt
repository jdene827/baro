package com.example.baro

import android.content.Context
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
    private const val KEY_BUTTON_EXPIRATION = "button_expiration_"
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
    private const val DEFAULT_BUTTON_COUNT = 2
    const val MAX_FREE_BUTTON_COUNT = 10

    private fun rewardPreferences(context: Context) = context.getSharedPreferences(
        REWARD_PREF_NAME,
        Context.MODE_PRIVATE
    ).also { migrateLegacyRewardState(context, it) }

    private fun migrateLegacyRewardState(context: Context, rewardPrefs: android.content.SharedPreferences) {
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
        rewardPrefs: android.content.SharedPreferences,
        legacyPrefs: android.content.SharedPreferences,
        isExistingInstallUpgrade: Boolean?
    ) {
        val legacyExpirationKeys = legacyPrefs.all.keys.filter { it.startsWith(KEY_BUTTON_EXPIRATION) }

        if (rewardPrefs.getBoolean(KEY_REWARD_STATE_MIGRATED, false)) {
            clearLegacyRewardState(legacyPrefs, legacyExpirationKeys)
            return
        }
        if (isExistingInstallUpgrade == null) return

        val rewardEditor = rewardPrefs.edit()
        if (isExistingInstallUpgrade) {
            rewardEditor.putInt(
                KEY_REWARDED_BUTTON_COUNT,
                legacyPrefs.getInt(LEGACY_KEY_BUTTON_COUNT, DEFAULT_BUTTON_COUNT)
            )
            legacyExpirationKeys.forEach { key ->
                (legacyPrefs.all[key] as? Long)?.let { expiration ->
                    rewardEditor.putLong(key, expiration)
                }
            }
        } else {
            // A fresh install may have restored a pre-migration backup. Do not restore its rewards.
            rewardEditor.putInt(KEY_REWARDED_BUTTON_COUNT, DEFAULT_BUTTON_COUNT)
        }

        // Persist the payload first. If this fails, leave the legacy source untouched.
        if (!rewardEditor.commit()) return

        // The marker is written only after the reward data is durable.
        if (!rewardPrefs.edit().putBoolean(KEY_REWARD_STATE_MIGRATED, true).commit()) return

        clearLegacyRewardState(legacyPrefs, legacyExpirationKeys)
    }

    private fun clearLegacyRewardState(
        legacyPrefs: android.content.SharedPreferences,
        legacyExpirationKeys: List<String>
    ) {
        val editor = legacyPrefs.edit().remove(LEGACY_KEY_BUTTON_COUNT)
        legacyExpirationKeys.forEach(editor::remove)
        editor.commit()
    }

    fun getPackage(context: Context, buttonIndex: Int): String? {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return prefs.getString("$KEY_BUTTON_PACKAGE$buttonIndex", null)
    }

    fun setPackage(context: Context, buttonIndex: Int, packageName: String?) {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString("$KEY_BUTTON_PACKAGE$buttonIndex", packageName).apply()
    }

    fun getPosition(context: Context, buttonIndex: Int, defaultX: Int, defaultY: Int): Pair<Int, Int> {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val x = prefs.getInt("$KEY_BUTTON_X$buttonIndex", defaultX)
        val y = prefs.getInt("$KEY_BUTTON_Y$buttonIndex", defaultY)
        return Pair(x, y)
    }

    fun setPosition(context: Context, buttonIndex: Int, x: Int, y: Int) {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt("$KEY_BUTTON_X$buttonIndex", x).putInt("$KEY_BUTTON_Y$buttonIndex", y).apply()
    }

    fun getSize(context: Context): Int {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_BUTTON_SIZE, 120).coerceIn(100, 200)
    }

    fun setSize(context: Context, size: Int) {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt(KEY_BUTTON_SIZE, size).apply()
    }

    fun getButtonCount(context: Context): Int {
        val count = rewardPreferences(context).getInt(KEY_REWARDED_BUTTON_COUNT, DEFAULT_BUTTON_COUNT)
        return count.coerceAtLeast(DEFAULT_BUTTON_COUNT)
    }

    fun setButtonCount(context: Context, count: Int) {
        rewardPreferences(context).edit().putInt(KEY_REWARDED_BUTTON_COUNT, count.coerceAtLeast(DEFAULT_BUTTON_COUNT)).apply()
    }

    fun addFreeButton(context: Context): Int {
        val currentCount = getButtonCount(context)
        if (currentCount < MAX_FREE_BUTTON_COUNT) {
            val newCount = currentCount + 1
            setButtonCount(context, newCount)
            return newCount
        }
        return currentCount
    }

    fun getButtonExpiration(context: Context, index: Int): Long {
        return rewardPreferences(context).getLong("$KEY_BUTTON_EXPIRATION$index", 0L)
    }

    fun isTimeEntitlementActive(expiration: Long, now: Long = System.currentTimeMillis()): Boolean {
        return expiration > now
    }

    fun addRewardedButton(context: Context, expiration: Long): Int {
        val prefs = rewardPreferences(context)
        val currentCount = getButtonCount(context)
        val newCount = currentCount + 1
        prefs.edit()
            .putInt(KEY_REWARDED_BUTTON_COUNT, newCount)
            .putLong("$KEY_BUTTON_EXPIRATION$currentCount", expiration)
            .apply()
        return newCount
    }

    fun setButtonExpiration(context: Context, index: Int, expiration: Long) {
        rewardPreferences(context).edit().putLong("$KEY_BUTTON_EXPIRATION$index", expiration).apply()
    }

    fun extendButtonExpiration(context: Context, index: Int) {
        val prefs = rewardPreferences(context)
        val now = System.currentTimeMillis()
        val extensionMillis = 120L * 60 * 60 * 1000 // 120 hours per ad
        val maxLimitMillis = 120L * 60 * 60 * 1000 // 120 hours cap from now
        val currentExp = prefs.getLong("$KEY_BUTTON_EXPIRATION$index", now)
        val baseTime = if (currentExp > now) currentExp else now
        val newExp = (baseTime + extensionMillis).coerceAtMost(now + maxLimitMillis)
        prefs.edit().putLong("$KEY_BUTTON_EXPIRATION$index", newExp).apply()
    }

    fun isEnabled(context: Context, index: Int): Boolean {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean("$KEY_BUTTON_ENABLED$index", true)
    }

    fun setEnabled(context: Context, index: Int, enabled: Boolean) {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean("$KEY_BUTTON_ENABLED$index", enabled).apply()
    }

    fun deleteButton(context: Context, index: Int) {
        val count = getButtonCount(context)
        if (count <= 1) return
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val rewardPrefs = rewardPreferences(context)
        val editor = prefs.edit()
        val rewardEditor = rewardPrefs.edit()

        for (i in index until count - 1) {
            val nextPkg = prefs.getString("$KEY_BUTTON_PACKAGE${i + 1}", null)
            val nextX = prefs.getInt("$KEY_BUTTON_X${i + 1}", 100)
            val nextY = prefs.getInt("$KEY_BUTTON_Y${i + 1}", 100)
            val nextCounter = prefs.getInt("$KEY_COUNTER${i + 1}", 0)
            val nextEnabled = prefs.getBoolean("$KEY_BUTTON_ENABLED${i + 1}", true)
            val nextExp = rewardPrefs.getLong("$KEY_BUTTON_EXPIRATION${i + 1}", 0L)

            editor.putString("$KEY_BUTTON_PACKAGE$i", nextPkg)
            editor.putInt("$KEY_BUTTON_X$i", nextX)
            editor.putInt("$KEY_BUTTON_Y$i", nextY)
            editor.putInt("$KEY_COUNTER$i", nextCounter)
            editor.putBoolean("$KEY_BUTTON_ENABLED$i", nextEnabled)
            rewardEditor.putLong("$KEY_BUTTON_EXPIRATION$i", nextExp)
        }

        editor.remove("$KEY_BUTTON_PACKAGE${count - 1}")
        editor.remove("$KEY_BUTTON_X${count - 1}")
        editor.remove("$KEY_BUTTON_Y${count - 1}")
        editor.remove("$KEY_COUNTER${count - 1}")
        editor.remove("$KEY_BUTTON_ENABLED${count - 1}")
        rewardEditor.remove("$KEY_BUTTON_EXPIRATION${count - 1}")

        editor.apply()
        rewardEditor.putInt(KEY_REWARDED_BUTTON_COUNT, count - 1).apply()
    }

    fun getCounter(context: Context, index: Int): Int {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return prefs.getInt("$KEY_COUNTER$index", 0)
    }

    fun incrementCounter(context: Context, index: Int): Int {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val count = prefs.getInt("$KEY_COUNTER$index", 0) + 1
        prefs.edit().putInt("$KEY_COUNTER$index", count).apply()
        return count
    }

    fun setCounter(context: Context, index: Int, value: Int) {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt("$KEY_COUNTER$index", value).apply()
    }

    fun isPositionLocked(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_POSITION_LOCKED, false)
    }

    fun setPositionLocked(context: Context, locked: Boolean) {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_POSITION_LOCKED, locked).apply()
    }

    fun isGroupingEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_GROUPING_ENABLED, false)
    }

    fun setGroupingEnabled(context: Context, enabled: Boolean) {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_GROUPING_ENABLED, enabled).apply()
    }

    fun isSubButtonsVisible(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_SUB_BUTTONS_VISIBLE, true)
    }

    fun setSubButtonsVisible(context: Context, visible: Boolean) {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_SUB_BUTTONS_VISIBLE, visible).apply()
    }

    fun isTransparentMode(context: Context): Boolean {
        return getTransparencyAlpha(context) < 1.0f
    }

    fun setTransparentMode(context: Context, transparent: Boolean) {
        setTransparencyAlpha(context, if (transparent) 0.35f else 1.0f)
    }

    fun getTransparencyAlpha(context: Context): Float {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return prefs.getFloat(KEY_TRANSPARENCY_ALPHA, 1.0f).coerceIn(0.15f, 1.0f)
    }

    fun setTransparencyAlpha(context: Context, alpha: Float) {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit().putFloat(KEY_TRANSPARENCY_ALPHA, alpha.coerceIn(0.15f, 1.0f)).apply()
    }

    fun getMainButtonPosition(context: Context, defaultX: Int = 40, defaultY: Int = 100): Pair<Int, Int> {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val x = prefs.getInt(KEY_MAIN_BUTTON_X, defaultX)
        val y = prefs.getInt(KEY_MAIN_BUTTON_Y, defaultY)
        return Pair(x, y)
    }

    fun setMainButtonPosition(context: Context, x: Int, y: Int) {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt(KEY_MAIN_BUTTON_X, x).putInt(KEY_MAIN_BUTTON_Y, y).apply()
    }

    fun getButtonGroup(context: Context, index: Int): Int {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return prefs.getInt("$KEY_BUTTON_GROUP$index", 1)
    }

    fun setButtonGroup(context: Context, index: Int, groupId: Int) {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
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
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_LANGUAGE, "auto") ?: "auto"
    }

    fun setLanguage(context: Context, lang: String) {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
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
            val expiration: Long,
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
                    expiration = getButtonExpiration(context, i),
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
            setButtonExpiration(context, i, b.expiration)
            setCounter(context, i, b.counter)
        }
    }

    fun getLastUpdatePromptTime(context: Context): Long {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return prefs.getLong(KEY_LAST_UPDATE_PROMPT_TIME, 0L)
    }

    fun setLastUpdatePromptTime(context: Context, timeMillis: Long) {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit().putLong(KEY_LAST_UPDATE_PROMPT_TIME, timeMillis).apply()
    }

    fun getPanelItemOrder(context: Context): List<String> {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_PANEL_ITEM_ORDER, null) ?: return emptyList()
        return raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    }

    fun savePanelItemOrder(context: Context, order: List<String>) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_PANEL_ITEM_ORDER, order.joinToString(","))
            .apply()
    }

}
