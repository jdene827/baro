package com.example.baro

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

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

    /** 가져오기 전에 파일을 검증하고 확인 다이얼로그에 보여 줄 요약을 돌려준다. */
    sealed interface PreviewResult {
        data class Ready(val exportedAt: String?, val appVersionName: String?, val buttonCount: Int) : PreviewResult
        data class Rejected(val error: ImportResult) : PreviewResult
    }

    fun preview(raw: String): PreviewResult {
        if (raw.isEmpty() || raw.toByteArray(Charsets.UTF_8).size > MAX_FILE_SIZE) {
            return PreviewResult.Rejected(ImportResult.ReadError)
        }
        val root = try {
            JSONObject(raw)
        } catch (_: Exception) {
            return PreviewResult.Rejected(ImportResult.NotBaroFile)
        }
        if (root.optString("app") != "baro") {
            return PreviewResult.Rejected(ImportResult.NotBaroFile)
        }
        val formatVersion = root.optInt("formatVersion", -1)
        if (formatVersion > FORMAT_VERSION) {
            return PreviewResult.Rejected(ImportResult.UnsupportedVersion)
        }
        if (formatVersion < 1) {
            return PreviewResult.Rejected(ImportResult.NotBaroFile)
        }
        val settings = root.optJSONObject("settings")
            ?: return PreviewResult.Rejected(ImportResult.NotBaroFile)
        val buttonsArray = settings.optJSONArray("buttons")
        val buttonCount = settings.optInt("buttonCount", buttonsArray?.length() ?: 0)
            .coerceIn(AppPrefs.MIN_BUTTON_COUNT, AppPrefs.MAX_RESTORE_BUTTON_COUNT)
        return PreviewResult.Ready(
            exportedAt = root.optString("exportedAt", null)?.takeIf { it.isNotBlank() },
            appVersionName = root.optString("appVersionName", null)?.takeIf { it.isNotBlank() },
            buttonCount = buttonCount,
        )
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

        root.put("appVersionName", BuildConfig.VERSION_NAME)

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

        val panelList = AppPrefs.getEffectivePanelItemOrder(context)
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
            // 직접 지정 라벨(비어 있으면 null). 키를 항상 넣어 "라벨 없음"과 "구버전 백업(라벨 필드 없음)"을 구분한다.
            btnObj.put("label", AppPrefs.getButtonLabel(context, i) ?: JSONObject.NULL)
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
        val counter: Int,
        val label: String?,
        val labelSpecified: Boolean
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
        val validAlpha = if (hasTransparency) settings.optDouble("transparencyAlpha", 1.0).toFloat().coerceIn(AppPrefs.MIN_TRANSPARENCY_ALPHA, 1.0f) else null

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
        val buttonsArray = settings.optJSONArray("buttons")
        val fileButtonCount = settings.optInt("buttonCount", buttonsArray?.length() ?: currentCount)
        // 현재 기기 개수가 아니라 백업 파일의 버튼 개수를 반영한다(파일에 2개만 있으면 2개만 복원).
        // 버튼 개수 상한은 없고, 비정상으로 큰 백업 파일만 방어용 상한으로 잘라낸다.
        val finalButtonCount = fileButtonCount.coerceIn(AppPrefs.MIN_BUTTON_COUNT, AppPrefs.MAX_RESTORE_BUTTON_COUNT)

        val validatedButtons = mutableListOf<ValidatedButton>()

        var totalButtonsInFile = 0
        if (buttonsArray != null) {
            totalButtonsInFile = buttonsArray.length()
            for (i in 0 until buttonsArray.length()) {
                val bObj = buttonsArray.optJSONObject(i) ?: continue
                val bIndex = bObj.optInt("index", -1)
                if (bIndex < 0 || bIndex >= AppPrefs.MAX_RESTORE_BUTTON_COUNT) continue

                val rawPkg = if (bObj.isNull("package")) null else bObj.optString("package", null)
                if (rawPkg != null && rawPkg.length > 200) continue

                val x = bObj.optInt("x", 100).coerceAtLeast(0)
                val y = bObj.optInt("y", 100 + (bIndex + 1) * 130).coerceAtLeast(0)
                val group = bObj.optInt("group", 1).coerceIn(1, 3)
                val enabled = bObj.optBoolean("enabled", true)
                val counter = bObj.optInt("counter", 0)

                // 라벨은 1.2.17 검토 보완으로 추가된 선택 필드다. 구버전 백업에는 키가 없으므로
                // 그때는 labelSpecified=false로 두고 기존 동작(패키지 변경 시에만 라벨 제거)을 유지한다.
                val labelSpecified = bObj.has("label")
                val parsedLabel = if (labelSpecified && !bObj.isNull("label")) {
                    AppPrefs.sanitizeButtonLabel(bObj.optString("label", ""))
                } else {
                    null
                }
                // 일반 앱 버튼과 라벨을 지원하는 기능(ACTION_*) 버튼의 커스텀 라벨을 함께 복원한다.
                val label = if (AppPrefs.supportsButtonLabel(rawPkg)) parsedLabel else null

                validatedButtons.add(
                    ValidatedButton(bIndex, rawPkg, x, y, group, enabled, counter, label, labelSpecified)
                )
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
        if (panelItemOrderList != null && panelItemOrderList.isNotEmpty()) {
            // 빈 패널 목록은 유효하지 않은(또는 예전 버그로 비어 있는) 값이므로 기본값으로 덮어쓰지 않고
            // 현재 설정을 그대로 보존한다. 최소 1개 항목은 savePanelItemOrder에서도 보장한다.
            AppPrefs.savePanelItemOrder(context, panelItemOrderList)
        }

        AppPrefs.setButtonCount(context, finalButtonCount)

        val byIndex = validatedButtons.filter { it.index < finalButtonCount }.associateBy { it.index }
        val highestSlot = maxOf(
            currentCount,
            finalButtonCount,
            (validatedButtons.maxOfOrNull { it.index } ?: -1) + 1
        )
        for (i in 0 until highestSlot) {
            val btn = byIndex[i]
            if (i < finalButtonCount && btn != null) {
                AppPrefs.setPackage(context, i, btn.pkg)
                AppPrefs.setPosition(context, i, btn.x, btn.y)
                AppPrefs.setButtonGroup(context, i, btn.group)
                AppPrefs.setEnabled(context, i, btn.enabled)
                AppPrefs.setCounter(context, i, btn.counter)
                if (btn.labelSpecified) {
                    // setPackage는 패키지가 바뀔 때 라벨을 지우므로, 패키지를 쓴 뒤에 백업의 라벨을 되살린다.
                    AppPrefs.setButtonLabel(context, i, btn.label)
                }
            } else {
                // 백업 파일에 없는 슬롯과 줄어든 버튼 개수 밖의 남는 슬롯은 정리한다.
                AppPrefs.clearButtonSlot(context, i)
            }
        }

        val appliedButtons = byIndex.size
        val skippedButtons = validatedButtons.count { it.index >= finalButtonCount } +
            (totalButtonsInFile - validatedButtons.size).coerceAtLeast(0)
        return ImportResult.Success(appliedButtons, skippedButtons)
    }
}
