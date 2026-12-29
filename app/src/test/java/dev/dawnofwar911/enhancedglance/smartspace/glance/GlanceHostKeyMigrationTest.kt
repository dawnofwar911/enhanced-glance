/*
 * Copyright (C) 2026 dawnofwar911
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.dawnofwar911.enhancedglance.smartspace.glance

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The one-time clean-up of the removed launcher host key ([GlanceHostKeyMigration]). */
class GlanceHostKeyMigrationTest {

    @Test fun upgradeClearsTheHostKeyAndItsTrustOnce() {
        val prefs = FakePrefs(
            "key" to "own-key-1234",
            "allow_open" to true,
            "trusted_packages" to "net.dinglisch.android.taskerm",
            "cards" to "[]",
            "host_key" to "Origami-Key-5678",
            "host_name" to "Origami",
            "use_host_key" to true,
        )
        var trustCleared = 0

        assertTrue(GlanceHostKeyMigration.migrate(prefs) { trustCleared++ })

        GlanceHostKeyMigration.REMOVED_KEYS.forEach { assertFalse("$it kept", prefs.contains(it)) }
        assertNull(prefs.getString("host_key", null))
        assertEquals(1, trustCleared)
        assertEquals(GlanceHostKeyMigration.VERSION, prefs.getInt(GlanceHostKeyMigration.KEY_PREFS_VERSION, 0))
        // Everything else is untouched: this app's own key, the switch, trusted apps, cards.
        assertEquals("own-key-1234", prefs.getString("key", null))
        assertTrue(prefs.getBoolean("allow_open", false))
        assertEquals("net.dinglisch.android.taskerm", prefs.getString("trusted_packages", null))
        assertEquals("[]", prefs.getString("cards", null))

        // Second start: nothing runs, and a value written after the upgrade is left alone.
        prefs.edit().putString("host_key", "written-later").apply()
        assertFalse(GlanceHostKeyMigration.migrate(prefs) { trustCleared++ })
        assertEquals(1, trustCleared)
        assertEquals("written-later", prefs.getString("host_key", null))
    }

    @Test fun freshInstallJustRecordsTheVersion() {
        val prefs = FakePrefs()
        var trustCleared = 0
        assertTrue(GlanceHostKeyMigration.migrate(prefs) { trustCleared++ })
        assertEquals(1, trustCleared)
        assertEquals(mapOf(GlanceHostKeyMigration.KEY_PREFS_VERSION to GlanceHostKeyMigration.VERSION), prefs.all)
    }

    @Test fun aFailingTrustCleanUpStillMarksItDone() {
        val prefs = FakePrefs("host_key" to "k")
        assertTrue(GlanceHostKeyMigration.migrate(prefs) { error("disk") })
        assertFalse(prefs.contains("host_key"))
        assertFalse(GlanceHostKeyMigration.migrate(prefs) {})
    }

    @Test fun namesMatchTheOldStore() {
        assertEquals(listOf("host_key", "host_name", "use_host_key"), GlanceHostKeyMigration.REMOVED_KEYS)
        assertEquals("glance_host_trust", GlanceHostKeyMigration.TRUST_FILE)
        assertEquals("glance_api", GlanceCardStore.FILE)
    }

    /** An in-memory SharedPreferences: enough for the migration (no listeners). */
    private class FakePrefs(vararg initial: Pair<String, Any?>) : SharedPreferences {
        private val values = mutableMapOf<String, Any?>(*initial)

        override fun getAll(): Map<String, *> = values.toMap()
        override fun getString(key: String, defValue: String?): String? = values[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? = values[key] as? Set<String> ?: defValues
        override fun getInt(key: String, defValue: Int): Int = values[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long): Long = values[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float): Float = values[key] as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue
        override fun contains(key: String): Boolean = key in values
        override fun edit(): SharedPreferences.Editor = Editor()
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        private inner class Editor : SharedPreferences.Editor {
            private val puts = mutableMapOf<String, Any?>()
            private val removes = mutableSetOf<String>()
            private var clear = false

            private fun put(key: String, value: Any?): SharedPreferences.Editor {
                puts[key] = value
                return this
            }

            override fun putString(key: String, value: String?): SharedPreferences.Editor = put(key, value)
            override fun putStringSet(key: String, values: Set<String>?): SharedPreferences.Editor = put(key, values)
            override fun putInt(key: String, value: Int): SharedPreferences.Editor = put(key, value)
            override fun putLong(key: String, value: Long): SharedPreferences.Editor = put(key, value)
            override fun putFloat(key: String, value: Float): SharedPreferences.Editor = put(key, value)
            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = put(key, value)
            override fun remove(key: String): SharedPreferences.Editor {
                removes += key
                return this
            }
            override fun clear(): SharedPreferences.Editor {
                clear = true
                return this
            }
            override fun commit(): Boolean {
                if (clear) values.clear()
                removes.forEach { values.remove(it) }
                values.putAll(puts)
                return true
            }
            override fun apply() {
                commit()
            }
        }
    }
}
