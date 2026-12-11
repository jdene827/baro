package com.example.baro

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max
import kotlin.math.min

object SettingsBackup {
    const val FORMAT_VERSION = 1
    private const val MAX_FILE_SIZE = 256 * 1024 // 256KB

    private val VALID_PANEL_ITEMS = setOf(
        "wifi", "bluetooth", "data", "gps",
        "ringer", "dark", "volume", "brightness"
    )

    sealed interface ImportResult {
        data class Success(val appliedButtons: Int, val skippedButtons: Int) : ImportResult
        object NotBaroFile : ImportResult
        object UnsupportedVersion : ImportResult
        object ReadError : ImportResult
    }

    fun suggestFileName(lang: String): String {
        val sdf = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US)
        return "baro-settings-${sdf.format(Date())}.json"
    }

    fun exportJson(context: Context): String {
        val root = JSONObject()
        root.put("app", "baro")
        root.put("formatVersion", FORMAT_VERSION)

        val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).apply {
            timeZone = TimeZone.getDefault()
        }
        root.put("exportedAt", isoFormat.format(Date()))

        val versionName = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrDefault("1.2.13")
        root.put("appVersionName", versionName)

        val settings = JSONObject()
        settings.put("language", AppPrefs.getLanguageMode(context))
        settings.put("buttonSize", AppPrefs.getSize(context))
        settings.put("transparencyAlpha", AppPrefs.getTransparencyAlpha(context).toDouble())
        settings.put("positionLocked", AppPrefs.isPositionLocked(context))
        settings.put("groupingEnabled", AppPrefs.isGroupingEnabled(context))
        settings.put("subButtonsVisible", AppPrefs.isSubButtonsVisible(context))

        val (mainX, mainY) = AppPrefs.getMainButtonPosition(context)
        val mainButtonObj = JSONObject().apply {
            put("x", mainX)
            put("y", mainY)
        }
        settings.put("mainButton", mainButtonObj)

        val panelList = AppPrefs.getPanelItemOrder(context)
        val panelArray = JSONArray()
        for (item in panelList) {
            panelArray.put(item)
        }
        settings.put("panelItemOrder", panelArray)

        val count = AppPrefs.getButtonCount(context)
        settings.put("buttonCount", count)

        val buttonsArray = JSONArray()
        for (i in 0 until count) {
            val btnObj = JSONObject()
            btnObj.put("index", i)
            val pkg = AppPrefs.getPackage(context, i)
            if (pkg != null) {
                btnObj.put("package", pkg)
            } else {
                btnObj.put("package", JSONObject.NULL)
            }
            val (x, y) = AppPrefs.getPosition(context, i, 100, 100 + (i + 1) * 130)
            btnObj.put("x", x)
            btnObj.put("y", y)
            btnObj.put("group", AppPrefs.getButtonGroup(context, i))
            btnObj.put("enabled", AppPrefs.isEnabled(context, i))
            btnObj.put("counter", AppPrefs.getCounter(context, i))
            buttonsArray.put(btnObj)
        }
        settings.put("buttons", buttonsArray)

        root.put("settings", settings)
        return root.toString(2)
    }

    private data class ValidatedButton(
        val index: Int,
        val pkg: String?,
        val x: Int,
        val y: Int,
        val group: Int,
        val enabled: Boolean,
        val counter: Int
    )

    fun importJson(context: Context, raw: String): ImportResult {
        if (raw.isEmpty() || raw.toByteArray(Charsets.UTF_8).size > MAX_FILE_SIZE) {
            return ImportResult.ReadError
        }

        val root = try {
            JSONObject(raw)
        } catch (_: Exception) {
            return ImportResult.NotBaroFile
        }

        if (root.optString("app") != "baro") {
            return ImportResult.NotBaroFile
        }

        val formatVersion = root.optInt("formatVersion", -1)
        if (formatVersion > FORMAT_VERSION) {
            return ImportResult.UnsupportedVersion
        }
        if (formatVersion < 1) {
            return ImportResult.NotBaroFile
        }

        val settings = root.optJSONObject("settings") ?: return ImportResult.NotBaroFile

        val lang = settings.optString("language", "")
        val validLang = if (lang == "ko" || lang == "en" || lang == "auto") lang else null

        val hasButtonSize = settings.has("buttonSize")
        val validButtonSize = if (hasButtonSize) settings.optInt("buttonSize", 120).coerceIn(100, 200) else null

        val hasTransparency = settings.has("transparencyAlpha")
        val validAlpha = if (hasTransparency) settings.optDouble("transparencyAlpha", 1.0).toFloat().coerceIn(0.15f, 1.0f) else null

        val positionLocked = if (settings.has("positionLocked")) settings.optBoolean("positionLocked") else null
        val groupingEnabled = if (settings.has("groupingEnabled")) settings.optBoolean("groupingEnabled") else null
        val subButtonsVisible = if (settings.has("subButtonsVisible")) settings.optBoolean("subButtonsVisible") else null

        val mainButtonObj = settings.optJSONObject("mainButton")
        val validMainX = mainButtonObj?.optInt("x", 40)?.coerceAtLeast(0)
        val validMainY = mainButtonObj?.optInt("y", 100)?.coerceAtLeast(0)

        val panelItemOrderList = if (settings.has("panelItemOrder")) {
            val arr = settings.optJSONArray("panelItemOrder")
            if (arr != null) {
                val list = mutableListOf<String>()
                for (idx in 0 until arr.length()) {
                    val item = arr.optString(idx, "")
                    if (item in VALID_PANEL_ITEMS && item !in list) {
                        list.add(item)
                    }
                }
                list
            } else {
                emptyList()
            }
        } else {
            null
        }

        val currentCount = AppPrefs.getButtonCount(context)
        val fileButtonCount = settings.optInt("buttonCount", settings.optJSONArray("buttons")?.length() ?: currentCount)
        val finalButtonCount = max(currentCount, fileButtonCount).coerceAtMost(AppPrefs.MAX_FREE_BUTTON_COUNT)

        val buttonsArray = settings.optJSONArray("buttons")
        val validatedButtons = mutableListOf<ValidatedButton>()

        var totalButtonsInFile = 0
        if (buttonsArray != null) {
            totalButtonsInFile = buttonsArray.length()
            for (i in 0 until buttonsArray.length()) {
                val bObj = buttonsArray.optJSONObject(i) ?: continue
                val bIndex = bObj.optInt("index", -1)
                if (bIndex < 0 || bIndex >= AppPrefs.MAX_FREE_BUTTON_COUNT) continue

                val rawPkg = if (bObj.isNull("package")) null else bObj.optString("package", null)
                if (rawPkg != null && rawPkg.length > 200) continue

                val x = bObj.optInt("x", 100).coerceAtLeast(0)
                val y = bObj.optInt("y", 100 + (bIndex + 1) * 130).coerceAtLeast(0)
                val group = bObj.optInt("group", 1).coerceIn(1, 3)
                val enabled = bObj.optBoolean("enabled", true)
                val counter = bObj.optInt("counter", 0)

                validatedButtons.add(ValidatedButton(bIndex, rawPkg, x, y, group, enabled, counter))
            }
        }

        if (validLang != null) {
            AppPrefs.setLanguage(context, validLang)
        }
        if (validButtonSize != null) {
            AppPrefs.setSize(context, validButtonSize)
        }
        if (validAlpha != null) {
            AppPrefs.setTransparencyAlpha(context, validAlpha)
        }
        if (positionLocked != null) {
            AppPrefs.setPositionLocked(context, positionLocked)
        }
        if (groupingEnabled != null) {
            AppPrefs.setGroupingEnabled(context, groupingEnabled)
        }
        if (subButtonsVisible != null) {
            AppPrefs.setSubButtonsVisible(context, subButtonsVisible)
        }
        if (validMainX != null && validMainY != null) {
            AppPrefs.setMainButtonPosition(context, validMainX, validMainY)
        }
        if (panelItemOrderList != null) {
            AppPrefs.savePanelItemOrder(context, panelItemOrderList)
        }

        AppPrefs.setButtonCount(context, finalButtonCount)

        for (btn in validatedButtons) {
            if (btn.index < finalButtonCount) {
                AppPrefs.setPackage(context, btn.index, btn.pkg)
                AppPrefs.setPosition(context, btn.index, btn.x, btn.y)
                AppPrefs.setButtonGroup(context, btn.index, btn.group)
                AppPrefs.setEnabled(context, btn.index, btn.enabled)
                AppPrefs.setCounter(context, btn.index, btn.counter)
            }
        }

        val appliedButtons = validatedButtons.count { it.index < finalButtonCount }
        val skippedButtons = (totalButtonsInFile - AppPrefs.MAX_FREE_BUTTON_COUNT).coerceAtLeast(0)
        return ImportResult.Success(appliedButtons, skippedButtons)
    }
}
