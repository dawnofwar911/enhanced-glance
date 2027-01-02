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

import dev.dawnofwar911.enhancedglance.backup.GlanceBackup.Kind
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class GlanceBackupTest {
    private val known = mapOf(
        "enable_smartspace_f1" to Kind.BOOL,
        "enable_smartspace_football" to Kind.BOOL,
        "glance_plate_opacity" to Kind.INT,
        "glance_preview_until" to Kind.LONG,
        "energy_window_hours" to Kind.FLOAT,
        "energy_supplier" to Kind.STRING,
        "smartspace_football_teams" to Kind.STRING,
        "user_countdowns" to Kind.STRING,
        "f1_follow_drivers" to Kind.STRING_SET,
        "glance_last_location" to Kind.STRING,
    )

    private val values: Map<String, Any?> = mapOf(
        "enable_smartspace_f1" to true,
        "enable_smartspace_football" to false,
        "glance_plate_opacity" to 40,
        "energy_window_hours" to 2.5f,
        "energy_supplier" to "octopus",
        "smartspace_football_teams" to """[{"id":"1"},{"id":"2"}]""",
        "user_countdowns" to """[{"id":"a","name":"Holiday","date":"2027-01-11"}]""",
        "f1_follow_drivers" to setOf("NOR", "PIA"),
        "glance_last_location" to "51.80,-0.81",
        "glance_preview_until" to 123L,
        "octopus_api_key" to "do-not-export-this-value",
    )

    @Test fun roundTripKeepsTypesAndLeavesSecretsAndBookkeepingOut() {
        val json = GlanceBackup.encode(values, exportedAt = 1_000L, app = "1.0.1 (154)")
        assertFalse(json.contains("do-not-export-this-value"))
        assertFalse(json.contains("51.80"))
        val parsed = GlanceBackup.decode(json, known)
        assertEquals(1_000L, parsed.exportedAt)
        assertEquals("1.0.1 (154)", parsed.app)
        assertEquals(true, parsed.values["enable_smartspace_f1"])
        assertEquals(40, parsed.values["glance_plate_opacity"])
        assertEquals(2.5f, parsed.values["energy_window_hours"])
        assertEquals(setOf("NOR", "PIA"), parsed.values["f1_follow_drivers"])
        assertFalse("glance_last_location" in parsed.values)
        assertFalse("glance_preview_until" in parsed.values)
        assertTrue(parsed.skipped.isEmpty())
    }

    @Test fun unknownOrMistypedKeysAreSkipped() {
        val json = """{"format":"enhanced-glance-backup","schema":1,"settings":{
            "enable_smartspace_f1":{"t":"s","v":"yes"},
            "from_a_newer_version":{"t":"b","v":true},
            "glance_plate_opacity":{"t":"i","v":55}}}"""
        val parsed = GlanceBackup.decode(json, known)
        assertEquals(mapOf<String, Any>("glance_plate_opacity" to 55), parsed.values)
        assertEquals(listOf("enable_smartspace_f1", "from_a_newer_version"), parsed.skipped)
    }

    @Test fun wrongFilesAreRefused() {
        fun reason(json: String): GlanceBackup.Reason? = try {
            GlanceBackup.decode(json, known); null
        } catch (e: GlanceBackup.BackupException) {
            e.reason
        }
        assertEquals(GlanceBackup.Reason.UNREADABLE, reason("not json"))
        assertEquals(GlanceBackup.Reason.NOT_A_BACKUP, reason("""{"format":"something-else","schema":1,"settings":{}}"""))
        assertEquals(GlanceBackup.Reason.NEWER_VERSION, reason("""{"format":"enhanced-glance-backup","schema":99,"settings":{}}"""))
        try {
            GlanceBackup.decode("""{"format":"enhanced-glance-backup","schema":1,"settings":{}}""", known)
        } catch (e: Exception) {
            fail("an empty backup is still a backup")
        }
    }

    @Test fun previewCountsWhatMatters() {
        val p = GlanceBackup.preview(GlanceBackup.decode(GlanceBackup.encode(values, 0L, "x"), known))
        assertEquals(1, p.cardsOn)
        assertEquals(1, p.countdowns)
        assertEquals(2, p.footballTeams)
        assertEquals(2, p.f1Follows)
        assertEquals("octopus", p.energySupplier)
        assertEquals(8, p.settings)
    }

    @Test fun secretLookingKeysNeverBackedUp() {
        assertFalse(GlanceBackup.isBackedUp("ha_token"))
        assertFalse(GlanceBackup.isBackedUp("octopus_api_key"))
        assertFalse(GlanceBackup.isBackedUp("glance_last_location"))
        assertTrue(GlanceBackup.isBackedUp("commute_work_address"))
        assertEquals("enhanced-glance-backup-2026-12-30.json", GlanceBackup.fileName("2026-12-30"))
    }

    // Every setting is in GlancePrefs.ALL, so a backup carries it; and none of them is a secret.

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
