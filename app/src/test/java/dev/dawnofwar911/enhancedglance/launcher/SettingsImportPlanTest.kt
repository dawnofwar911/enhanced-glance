package dev.dawnofwar911.enhancedglance.launcher

import dev.dawnofwar911.enhancedglance.launcher.SettingsImportPlan.Field
import dev.dawnofwar911.enhancedglance.launcher.SettingsImportPlan.Outcome
import dev.dawnofwar911.enhancedglance.launcher.SettingsImportPlan.Type
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsImportPlanTest {
    private val schema = listOf(
        Field("enable_smartspace_f1", Type.BOOLEAN, false),
        Field("enable_smartspace_rain", Type.BOOLEAN, true),
        Field("smartspace_football_teams", Type.STRING, ""),
        Field("smartspace_leave_by_buffer_minutes", Type.INT, 10),
        Field("smartspace_octopus_cheap_pence", Type.FLOAT, 10f),
        Field("smartspace_house_ignored", Type.STRING_SET, emptySet<String>()),
    ).associateBy { it.name }

    private val origami = mapOf(
        "enable_smartspace_f1" to true,
        "enable_smartspace_rain" to false,
        "smartspace_football_teams" to "[{\"id\":367}]",
        "smartspace_leave_by_buffer_minutes" to 15,
        "smartspace_octopus_cheap_pence" to 12.5,
        "smartspace_house_ignored" to listOf("media_player.yoto"),
    )

    @Test fun freshInstallTakesEverything() {
        val report = SettingsImportPlan.planSettings(origami, schema, current = emptyMap(), overwrite = false)
        assertEquals(origami.keys.toList(), report.names(Outcome.APPLIED))
        assertEquals(12.5f, report.applied["smartspace_octopus_cheap_pence"])
        assertEquals(setOf("media_player.yoto"), report.applied["smartspace_house_ignored"])
        assertEquals(15, report.applied["smartspace_leave_by_buffer_minutes"])
    }

    @Test fun userChangesInEnhancedGlanceAreKept() {
        // The user already turned F1 on and set a 20-minute buffer in Enhanced Glance; rain was
        // written back to its default (true), which still counts as "at the default".
        val current = mapOf(
            "enable_smartspace_f1" to true,
            "smartspace_leave_by_buffer_minutes" to 20,
            "enable_smartspace_rain" to true,
        )
        val report = SettingsImportPlan.planSettings(origami, schema, current, overwrite = false)
        assertEquals(listOf("enable_smartspace_f1"), report.names(Outcome.UNCHANGED))
        assertEquals(listOf("smartspace_leave_by_buffer_minutes"), report.names(Outcome.KEPT))
        assertFalse("smartspace_leave_by_buffer_minutes" in report.applied)
        assertEquals(false, report.applied["enable_smartspace_rain"])
    }

    @Test fun overwriteReplacesUserValues() {
        val current = mapOf("smartspace_leave_by_buffer_minutes" to 20)
        val report = SettingsImportPlan.planSettings(origami, schema, current, overwrite = true)
        assertEquals(15, report.applied["smartspace_leave_by_buffer_minutes"])
        assertTrue(report.names(Outcome.KEPT).isEmpty())
    }

    @Test fun importIsIdempotent() {
        val first = SettingsImportPlan.planSettings(origami, schema, emptyMap(), overwrite = false)
        val second = SettingsImportPlan.planSettings(origami, schema, first.applied, overwrite = false)
        assertTrue(second.applied.isEmpty())
        assertEquals(origami.keys.toList(), second.names(Outcome.UNCHANGED))
        val again = SettingsImportPlan.planSettings(origami, schema, first.applied, overwrite = true)
        assertTrue(again.applied.isEmpty())
    }

    @Test fun valueAtDefaultIsNotWritten() {
        // Writing a default would make it look user-set to a later import
        val report = SettingsImportPlan.planSettings(mapOf("enable_smartspace_rain" to true), schema, emptyMap(), overwrite = false)
        assertTrue(report.applied.isEmpty())
        assertEquals(listOf("enable_smartspace_rain"), report.names(Outcome.UNCHANGED))
    }

    @Test fun unknownAndInvalidAreReported() {
        val report = SettingsImportPlan.planSettings(
            mapOf(
                "glance_text_color" to "dark",
                "enable_smartspace_f1" to "yes",
                "smartspace_leave_by_buffer_minutes" to 1.5,
                "smartspace_house_ignored" to listOf("a", 2),
            ),
            schema,
            emptyMap(),
            overwrite = false,
        )
        assertEquals(listOf("glance_text_color"), report.names(Outcome.UNKNOWN))
        assertEquals(
            listOf("enable_smartspace_f1", "smartspace_leave_by_buffer_minutes", "smartspace_house_ignored"),
            report.names(Outcome.INVALID),
        )
        assertTrue(report.applied.isEmpty())
    }

    @Test fun numbersCoerceWithoutLoss() {
        assertEquals(15, SettingsImportPlan.coerce(15L, Type.INT))
        assertEquals(15, SettingsImportPlan.coerce(15.0, Type.INT))
        assertNull(SettingsImportPlan.coerce(Long.MAX_VALUE, Type.INT))
        assertEquals(30f, SettingsImportPlan.coerce(30, Type.FLOAT))
        assertEquals(7L, SettingsImportPlan.coerce(7, Type.LONG))
        assertEquals(setOf("a", "b"), SettingsImportPlan.coerce(arrayOf("a", "b"), Type.STRING_SET))
        assertNull(SettingsImportPlan.coerce(null, Type.STRING))
    }

    @Test fun credentialsFillOnlyEmptyParts() {
        val report = SettingsImportPlan.Report()
        assertEquals("sk_live", SettingsImportPlan.planCredential("octopus.api_key", null, "sk_live", false, report))
        assertNull(SettingsImportPlan.planCredential("octopus.account", "A-1234", "A-9999", false, report))
        assertNull(SettingsImportPlan.planCredential("home_assistant.url", "https://ha", "https://ha", false, report))
        assertNull(SettingsImportPlan.planCredential("home_assistant.token", "tok", "  ", false, report))
        assertEquals("A-9999", SettingsImportPlan.planCredential("octopus.account2", "A-1234", "A-9999", true, report))
        assertEquals(Outcome.APPLIED, report.outcomes["octopus.api_key"])
        assertEquals(Outcome.KEPT, report.outcomes["octopus.account"])
        assertEquals(Outcome.UNCHANGED, report.outcomes["home_assistant.url"])
        assertFalse("home_assistant.token" in report.outcomes)
    }

    @Test fun importableKeysAreOrigamisOnly() {
        val names = GlancePrefs.importable.map { it.key.name }
        assertEquals(names.size, names.toSet().size)
        // Enhanced Glance's own settings and state are never imported
        assertTrue(names.none { it.startsWith("glance_") })
        assertFalse("enable_smartspace_weather" in names)
        assertTrue("smartspace_football_teams" in names)
        assertTrue("pref_foldGlanceBoldPlate" in names)
        GlancePrefs.importable.forEach { SettingsImportPlan.typeOf(it.default!!) }
    }
}
