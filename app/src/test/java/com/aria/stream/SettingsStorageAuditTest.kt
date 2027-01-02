package com.aria.stream

import android.content.SharedPreferences
import com.aria.stream.utils.JsonPrefsBackup
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Settings/storage audit (round 6): a corrupt prefs blob heals to
 * the shape its store expects, and a failed preservation commit
 * never replaces the damaged value with the empty shape.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsStorageAuditTest {

    private class FakePrefs(var commitSucceeds: Boolean) : SharedPreferences {
        val values = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = values.toMutableMap()
        override fun getString(key: String, defValue: String?): String? =
            values[key] as? String ?: defValue
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
            defValues
        override fun getInt(key: String, defValue: Int): Int = defValue
        override fun getLong(key: String, defValue: Long): Long = defValue
        override fun getFloat(key: String, defValue: Float): Float = defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = defValue
        override fun contains(key: String): Boolean = values.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) = Unit

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            override fun putString(key: String, value: String?) = apply { pending[key] = value }
            override fun putStringSet(key: String, values: MutableSet<String>?) = this
            override fun putInt(key: String, value: Int) = this
            override fun putLong(key: String, value: Long) = this
            override fun putFloat(key: String, value: Float) = this
            override fun putBoolean(key: String, value: Boolean) = this
            override fun remove(key: String) = this
            override fun clear() = this
            override fun commit(): Boolean {
                // Like Android: memory updates even when the disk
                // write fails; only the result says so.
                values.putAll(pending)
                return commitSucceeds
            }
            override fun apply() {
                values.putAll(pending)
            }
        }
    }

    @Test
    fun wrongShapeHealsToTheStoresShape() {
        val prefs = FakePrefs(commitSucceeds = true)
        prefs.values["watch_stats_v1"] = "[]"
        JsonPrefsBackup.preserveCorrupt(
            prefs, "watch_stats_v1", "[]", RuntimeException("shape"),
            emptyValue = "{}", report = { _, _ -> }
        )
        assertEquals("{}", prefs.getString("watch_stats_v1", null))
        assertEquals(
            "[]",
            prefs.getString(JsonPrefsBackup.backupKey("watch_stats_v1"), null)
        )
    }

    @Test
    fun failedCommitKeepsTheDamagedValueForRetry() {
        val prefs = FakePrefs(commitSucceeds = false)
        val corrupt = "[{\"id\":"
        prefs.values["continue_watching_v1"] = corrupt
        JsonPrefsBackup.preserveCorrupt(
            prefs, "continue_watching_v1", corrupt, RuntimeException("disk"),
            emptyValue = "[]", report = { _, _ -> }
        )
        assertEquals(corrupt, prefs.getString("continue_watching_v1", null))
    }
}
