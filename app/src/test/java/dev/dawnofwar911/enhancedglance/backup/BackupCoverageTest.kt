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

package dev.dawnofwar911.enhancedglance.backup

import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every setting is in GlancePrefs.ALL, so a backup carries it; and none of them is a secret. */
class BackupCoverageTest {
    @Test
    fun `every setting is backed up`() {
        val reflected = GlancePrefs.Companion::class.java.methods
            .filter { it.parameterCount == 0 && it.returnType == GlancePrefs.Pref::class.java }
            .map { (it.invoke(GlancePrefs.Companion) as GlancePrefs.Pref<*>).key.name }
            .toSet()
        val all = GlancePrefs.ALL.map { it.key.name }.toSet()
        assertEquals("GlancePrefs.ALL is missing settings", emptySet<String>(), reflected - all)
        assertTrue("no setting has an unknown kind", GlancePrefs.ALL.all { GlanceBackup.Kind.of(it.default) != null })
    }

    @Test
    fun `secrets never live in the settings`() {
        val secretLooking = GlancePrefs.ALL.map { it.key.name }.filterNot { GlanceBackup.isBackedUp(it) } - GlanceBackup.NOT_SETTINGS
        assertTrue("settings that look like secrets: $secretLooking", secretLooking.isEmpty())
    }
}
