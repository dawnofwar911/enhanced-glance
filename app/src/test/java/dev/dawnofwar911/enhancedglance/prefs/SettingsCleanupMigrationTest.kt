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

package dev.dawnofwar911.enhancedglance.prefs

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The settings redesign drops the removed settings' stored values once and keeps everything else. */
class SettingsCleanupMigrationTest {

    private val singleLine = booleanPreferencesKey("smartspace_single_line")
    private val leaveByMode = stringPreferencesKey("smartspace_leave_by_mode")

    @Test
    fun removedKeys_dropped_othersKept() = runBlocking {
        val before = mutablePreferencesOf(
            singleLine to false,
            leaveByMode to "driving",
            GlancePrefs.weather.key to false,
            GlancePrefs.leaveByBufferMinutes.key to 20,
        )
        assertTrue(SettingsCleanupMigration.shouldMigrate(before))
        val after = SettingsCleanupMigration.migrate(before)
        assertNull(after[singleLine])
        assertNull(after[leaveByMode])
        assertEquals(false, after[GlancePrefs.weather.key])
        assertEquals(20, after[GlancePrefs.leaveByBufferMinutes.key])
        assertFalse(SettingsCleanupMigration.shouldMigrate(after))
    }

    @Test
    fun nothingStored_nothingToDo() = runBlocking {
        assertFalse(SettingsCleanupMigration.shouldMigrate(mutablePreferencesOf(GlancePrefs.f1.key to true)))
    }
}
