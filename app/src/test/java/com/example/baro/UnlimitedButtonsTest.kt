package com.example.baro

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 바로 1.2.24: 버튼 개수 10개 상한 해제 검증.
 * 기본 3개 무료 + 보상형 광고 1회 시청당 1개씩 상한 없이 추가, 백업/복원에서도 10개 이상 보존된다.
 */
class UnlimitedButtonsTest {
    @Test
    fun rewardedButtonAdditionHasNoUpperLimit() {
        val reward = FakePreferences(mapOf("rewarded_button_count" to 10))

        assertEquals(11, AppPrefs.addRewardedButton(reward.preferences))
        assertEquals(12, AppPrefs.addRewardedButton(reward.preferences))

        var expected = 12
        repeat(20) {
            expected += 1
            assertEquals(expected, AppPrefs.addRewardedButton(reward.preferences))
        }
        assertEquals(32, AppPrefs.getButtonCount(reward.preferences))
    }

    @Test
    fun rewardedAdditionStartsFromDefaultThree() {
        val reward = FakePreferences()
        assertEquals(3, AppPrefs.getButtonCount(reward.preferences))
        assertEquals(4, AppPrefs.addRewardedButton(reward.preferences))
        assertEquals(5, AppPrefs.addRewardedButton(reward.preferences))
    }

    @Test
    fun buttonCountStillHasLowerBoundOfOne() {
        val reward = FakePreferences(mapOf("rewarded_button_count" to 0))
        assertEquals(AppPrefs.MIN_BUTTON_COUNT, AppPrefs.getButtonCount(reward.preferences))
    }

    @Test
    fun backupRoundTripPreservesTwelveButtons() {
        val prefs = FakePreferences()
        val rewardPrefs = FakePreferences(mapOf("rewarded_button_count" to 12))
        for (i in 0 until 12) {
            prefs.values["button_package_$i"] = "com.example.app$i"
            prefs.values["button_x_$i"] = 100 + i
            prefs.values["button_y_$i"] = 200 + i
            prefs.values["button_label_$i"] = "라벨$i"
        }
        val sourceCtx = FakeContext(prefs.preferences, rewardPrefs.preferences)
        AppPrefs.setPreferencesForTest(prefs.preferences, rewardPrefs.preferences)

        val exported = SettingsBackup.exportJson(sourceCtx)
        val settings = JSONObject(exported).getJSONObject("settings")
        assertEquals(12, settings.getInt("buttonCount"))
        assertEquals(12, settings.getJSONArray("buttons").length())

        val preview = SettingsBackup.preview(exported)
        assertTrue(preview is SettingsBackup.PreviewResult.Ready)
        assertEquals(12, (preview as SettingsBackup.PreviewResult.Ready).buttonCount)

        // 다른 기기(빈 설정)로 복원
        val fresh = FakePreferences()
        val freshReward = FakePreferences()
        val freshCtx = FakeContext(fresh.preferences, freshReward.preferences)
        AppPrefs.setPreferencesForTest(fresh.preferences, freshReward.preferences)

        val result = SettingsBackup.importJson(freshCtx, exported)
        assertEquals(SettingsBackup.ImportResult.Success(appliedButtons = 12, skippedButtons = 0), result)
        assertEquals(12, AppPrefs.getButtonCount(freshCtx))
        for (i in 0 until 12) {
            assertEquals("com.example.app$i", AppPrefs.getPackage(freshCtx, i))
            assertEquals("라벨$i", AppPrefs.getButtonLabel(freshCtx, i))
            assertEquals(100 + i, AppPrefs.getPosition(freshCtx, i, 0, 0).first)
        }
    }

    @Test
    fun restoreKeepsButtonsWellPastTenUpToDefenseCap() {
        // 10개 상한 해제 후에는 15개 백업도 그대로 복원된다.
        val prefs = FakePreferences()
        val rewardPrefs = FakePreferences(mapOf("rewarded_button_count" to 15))
        for (i in 0 until 15) {
            prefs.values["button_package_$i"] = "com.example.app$i"
        }
        val sourceCtx = FakeContext(prefs.preferences, rewardPrefs.preferences)
        AppPrefs.setPreferencesForTest(prefs.preferences, rewardPrefs.preferences)
        val exported = SettingsBackup.exportJson(sourceCtx)

        val fresh = FakePreferences()
        val freshReward = FakePreferences()
        val freshCtx = FakeContext(fresh.preferences, freshReward.preferences)
        AppPrefs.setPreferencesForTest(fresh.preferences, freshReward.preferences)

        assertEquals(
            SettingsBackup.ImportResult.Success(appliedButtons = 15, skippedButtons = 0),
            SettingsBackup.importJson(freshCtx, exported)
        )
        assertEquals(15, AppPrefs.getButtonCount(freshCtx))
        assertEquals("com.example.app14", AppPrefs.getPackage(freshCtx, 14))
    }

    @Test
    fun abnormalBackupIsCappedAtDefenseLimit() {
        val buttons = JSONArray()
        for (i in 0 until 150) {
            buttons.put(JSONObject().put("index", i).put("package", "com.example.app$i"))
        }
        val root = JSONObject()
            .put("app", "baro")
            .put("formatVersion", 1)
            .put(
                "settings",
                JSONObject().put("buttonCount", 150).put("buttons", buttons)
            )
        val raw = root.toString()

        val preview = SettingsBackup.preview(raw)
        assertTrue(preview is SettingsBackup.PreviewResult.Ready)
        assertEquals(AppPrefs.MAX_RESTORE_BUTTON_COUNT, (preview as SettingsBackup.PreviewResult.Ready).buttonCount)

        val fresh = FakePreferences()
        val freshReward = FakePreferences()
        val freshCtx = FakeContext(fresh.preferences, freshReward.preferences)
        AppPrefs.setPreferencesForTest(fresh.preferences, freshReward.preferences)

        val result = SettingsBackup.importJson(freshCtx, raw)
        assertEquals(
            SettingsBackup.ImportResult.Success(
                appliedButtons = AppPrefs.MAX_RESTORE_BUTTON_COUNT,
                skippedButtons = 150 - AppPrefs.MAX_RESTORE_BUTTON_COUNT
            ),
            result
        )
        assertEquals(AppPrefs.MAX_RESTORE_BUTTON_COUNT, AppPrefs.getButtonCount(freshCtx))
    }

    @Test
    fun addButtonStringsAvoidUnlimitedAndTenClaims() {
        val ctx = FakeContext(FakePreferences().preferences, FakePreferences().preferences)

        val koAdd = Strings.get(ctx, "ad_add", "ko")
        val koHint = Strings.get(ctx, "ad_add_hint", "ko")
        assertTrue(koAdd, koAdd.contains("광고 보고 버튼 추가"))
        assertFalse(koAdd.contains("무제한"))
        assertFalse(koHint.contains("무제한"))
        assertFalse(koHint.contains("10개"))

        val enAdd = Strings.get(ctx, "ad_add", "en")
        val enHint = Strings.get(ctx, "ad_add_hint", "en")
        assertTrue(enAdd, enAdd.contains("Watch an ad to add a button"))
        assertFalse(enAdd.lowercase().contains("unlimited"))
        assertFalse(enHint.lowercase().contains("unlimited"))
        assertFalse(enHint.contains("10"))
    }

    private class FakeContext(
        private val prefs: SharedPreferences,
        private val rewardPrefs: SharedPreferences,
    ) : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this

        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences =
            if (name == "reward_entitlement_prefs") rewardPrefs else prefs
    }

    private class FakePreferences(
        initialValues: Map<String, Any> = emptyMap()
    ) {
        val values = initialValues.toMutableMap()

        val preferences: SharedPreferences = proxy(SharedPreferences::class.java) { method, args ->
            when (method) {
                "getAll" -> values.toMap()
                "getInt" -> (values[args!![0] as String] as? Int) ?: args[1] as Int
                "getLong" -> (values[args!![0] as String] as? Long) ?: args[1] as Long
                "getFloat" -> (values[args!![0] as String] as? Float) ?: args[1] as Float
                "getBoolean" -> (values[args!![0] as String] as? Boolean) ?: args[1] as Boolean
                "getString" -> values[args!![0] as String] as? String ?: args[1] as String?
                "contains" -> values.containsKey(args!![0] as String)
                "edit" -> newEditor()
                "registerOnSharedPreferenceChangeListener",
                "unregisterOnSharedPreferenceChangeListener" -> null
                "toString" -> "FakePreferences"
                "hashCode" -> System.identityHashCode(this)
                "equals" -> this === args?.get(0)
                else -> error("Unexpected SharedPreferences method: $method")
            }
        }

        private fun newEditor(): SharedPreferences.Editor {
            val updates = mutableMapOf<String, Any>()
            val removals = mutableSetOf<String>()
            var clear = false
            lateinit var editor: SharedPreferences.Editor
            editor = proxy(SharedPreferences.Editor::class.java) { method, args ->
                when {
                    method.startsWith("put") -> {
                        val key = args!![0] as String
                        updates[key] = args[1]!!
                        removals.remove(key)
                        editor
                    }
                    method == "remove" -> {
                        val key = args!![0] as String
                        updates.remove(key)
                        removals.add(key)
                        editor
                    }
                    method == "clear" -> {
                        clear = true
                        editor
                    }
                    method == "commit" || method == "apply" -> {
                        if (clear) values.clear()
                        removals.forEach(values::remove)
                        values.putAll(updates)
                        if (method == "commit") true else null
                    }
                    method == "toString" -> "FakePreferences.Editor"
                    method == "hashCode" -> System.identityHashCode(editor)
                    method == "equals" -> editor === args?.get(0)
                    else -> error("Unexpected SharedPreferences.Editor method: $method")
                }
            }
            return editor
        }

        private fun <T> proxy(type: Class<T>, handler: (String, Array<out Any?>?) -> Any?): T {
            val invocationHandler = InvocationHandler { _, method, args ->
                handler(method.name, args)
            }
            @Suppress("UNCHECKED_CAST")
            return Proxy.newProxyInstance(type.classLoader, arrayOf(type), invocationHandler) as T
        }
    }
}
