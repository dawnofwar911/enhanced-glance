package dev.dawnofwar911.enhancedglance.debug

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlanceDebugReportTest {
    @Test fun settingsAreSortedAndLocationHidden() {
        val lines = GlanceDebugReport.settingsLines(
            mapOf(
                "glance_last_location" to "51.80,-0.81",
                "enable_smartspace_f1" to true,
                "smartspace_house_ignored" to setOf("b", "a"),
            ),
        )
        assertEquals(
            listOf(
                "enable_smartspace_f1 = true",
                "glance_last_location = (set, hidden)",
                "smartspace_house_ignored = [a, b]",
            ),
            lines,
        )
    }

    @Test fun shortHeaderIsSentWhole() {
        assertEquals("status\n", GlanceDebugReport.summary("status\n"))
    }

    @Test fun longHeaderIsCappedForTheIntent() {
        val s = GlanceDebugReport.summary("x".repeat(50_000), maxChars = 1_000)
        assertTrue(s.length < 1_100)
        assertTrue(s.endsWith("(full report in the attached file)\n"))
    }
}
