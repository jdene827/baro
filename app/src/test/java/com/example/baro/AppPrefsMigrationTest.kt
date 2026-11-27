package com.example.baro

import android.content.SharedPreferences
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppPrefsMigrationTest {
    @Test
    fun unavailablePackageInfoDefersMigrationAndPreservesLegacyKeys() {
        val legacy = FakePreferences(
            mapOf(
                "button_count" to (5 as Any),
                "button_expiration_3" to 1234L,
                "button_size" to (160 as Any)
            )
        )
        val rewards = FakePreferences()

        val installType = AppPrefs.migrationInstallType(null)
        assertNull(installType)
        AppPrefs.migrateLegacyRewardState(rewards.preferences, legacy.preferences, installType)

        assertEquals(5, legacy.values["button_count"])
        assertEquals(1234L, legacy.values["button_expiration_3"])
        assertEquals(160, legacy.values["button_size"])
        assertTrue(rewards.values.isEmpty())
    }

    @Test
    fun failedRewardFileCommitKeepsLegacyKeysAndCanRetry() {
        val legacy = FakePreferences(
            mapOf(
                "button_count" to (5 as Any),
                "button_expiration_3" to 1234L,
                "button_size" to (160 as Any)
            )
        )
        val rewards = FakePreferences(failCommitAt = 1)

        AppPrefs.migrateLegacyRewardState(rewards.preferences, legacy.preferences, true)

        assertEquals(5, legacy.values["button_count"])
        assertEquals(1234L, legacy.values["button_expiration_3"])
        assertFalse(rewards.values.containsKey("reward_state_migrated"))

        rewards.failCommitAt = null
        AppPrefs.migrateLegacyRewardState(rewards.preferences, legacy.preferences, true)

        assertEquals(5, rewards.values["rewarded_button_count"])
        assertEquals(1234L, rewards.values["button_expiration_3"])
        assertEquals(true, rewards.values["reward_state_migrated"])
        assertFalse(legacy.values.containsKey("button_count"))
        assertFalse(legacy.values.containsKey("button_expiration_3"))
        assertEquals(160, legacy.values["button_size"])
    }

    @Test
    fun successfulMigrationPersistsDataAndMarkerThenRemovesOnlyLegacyRewardKeys() {
        val legacy = FakePreferences(
            mapOf(
                "button_count" to (4 as Any),
                "button_expiration_3" to 9876L,
                "button_size" to (180 as Any)
            )
        )
        val rewards = FakePreferences()

        AppPrefs.migrateLegacyRewardState(rewards.preferences, legacy.preferences, true)

        assertEquals(4, rewards.values["rewarded_button_count"])
        assertEquals(9876L, rewards.values["button_expiration_3"])
        assertEquals(true, rewards.values["reward_state_migrated"])
        assertFalse(legacy.values.containsKey("button_count"))
        assertFalse(legacy.values.containsKey("button_expiration_3"))
        assertEquals(180, legacy.values["button_size"])
    }

    @Test
    fun newInstallDoesNotImportRestoredLegacyRewardKeys() {
        val legacy = FakePreferences(
            mapOf(
                "button_count" to (9 as Any),
                "button_expiration_3" to 999L,
                "button_size" to (140 as Any)
            )
        )
        val rewards = FakePreferences()

        AppPrefs.migrateLegacyRewardState(rewards.preferences, legacy.preferences, false)

        assertEquals(2, rewards.values["rewarded_button_count"])
        assertEquals(true, rewards.values["reward_state_migrated"])
        assertFalse(rewards.values.containsKey("button_expiration_3"))
        assertFalse(legacy.values.containsKey("button_count"))
        assertFalse(legacy.values.containsKey("button_expiration_3"))
        assertEquals(140, legacy.values["button_size"])
    }

    @Test
    fun markerCommitFailureKeepsSourceAndRetryOnlyCleansIt() {
        val legacy = FakePreferences(
            mapOf(
                "button_count" to (6 as Any),
                "button_expiration_3" to 555L
            )
        )
        val rewards = FakePreferences(failCommitAt = 2)

        AppPrefs.migrateLegacyRewardState(rewards.preferences, legacy.preferences, true)

        assertEquals(6, rewards.values["rewarded_button_count"])
        assertEquals(555L, rewards.values["button_expiration_3"])
        assertEquals(6, legacy.values["button_count"])

        rewards.failCommitAt = null
        AppPrefs.migrateLegacyRewardState(rewards.preferences, legacy.preferences, true)

        assertEquals(6, rewards.values["rewarded_button_count"])
        assertFalse(legacy.values.containsKey("button_count"))
        assertFalse(legacy.values.containsKey("button_expiration_3"))
    }

    @Test
    fun completedMigrationDoesNotImportLegacyValuesAgain() {
        val legacy = FakePreferences(
            mapOf(
                "button_count" to (8 as Any),
                "button_expiration_7" to 777L
            )
        )
        val rewards = FakePreferences(
            mapOf(
                "rewarded_button_count" to 4,
                "reward_state_migrated" to true
            )
        )

        AppPrefs.migrateLegacyRewardState(rewards.preferences, legacy.preferences, true)

        assertEquals(4, rewards.values["rewarded_button_count"])
        assertFalse(legacy.values.containsKey("button_count"))
        assertFalse(legacy.values.containsKey("button_expiration_7"))
    }

    private class FakePreferences(
        initialValues: Map<String, Any> = emptyMap(),
        var failCommitAt: Int? = null
    ) {
        val values = initialValues.toMutableMap()
        private var commitCalls = 0

        val preferences: SharedPreferences = proxy(SharedPreferences::class.java) { method, args ->
            when (method) {
                "getAll" -> values.toMap()
                "getInt" -> (values[args!![0] as String] as? Int) ?: args[1] as Int
                "getLong" -> (values[args!![0] as String] as? Long) ?: args[1] as Long
                "getBoolean" -> (values[args!![0] as String] as? Boolean) ?: args[1] as Boolean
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
                        if (method == "commit") {
                            commitCalls += 1
                            failCommitAt != commitCalls
                        } else {
                            null
                        }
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
