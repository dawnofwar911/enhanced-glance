package dev.dawnofwar911.enhancedglance.smartspace.glance

import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceSubtitle.HIGH
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceSubtitle.LOW
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceSubtitle.MEDIUM
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceSubtitle.Part
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlanceSubtitleTest {

    /** Every character 1 wide: a width is a number of characters. */
    private val measure: (String) -> Float = { it.length.toFloat() }

    private val commute = listOf(
        Part("1 h 6 min to work", short = "1 h 6 min", priority = HIGH),
        Part("dark till 8:05", priority = LOW),
    )

    @Test
    fun everythingFitsUnchanged() {
        assertEquals("1 h 6 min to work · dark till 8:05", GlanceSubtitle.fit(commute, 100f, measure))
    }

    @Test
    fun lowPartDroppedWholeBeforeHighIsShortened() {
        // 34 characters in full; "1 h 6 min to work" alone is 17
        assertEquals("1 h 6 min to work", GlanceSubtitle.fit(commute, 30f, measure))
    }

    @Test
    fun highPartIsNotShortenedJustToKeepALowOne() {
        // "1 h 6 min · dark till 8:05" (26) would fit, but the drive keeps its full text instead
        assertEquals("1 h 6 min to work", GlanceSubtitle.fit(commute, 26f, measure))
    }

    @Test
    fun droppedPartComesBackWhenItFitsAgain() {
        val parts = listOf(
            Part("aaaaaaaaaa", priority = HIGH),
            Part("bbbbbbbbbbbbbbbbbbbb", priority = LOW),
            Part("ccc", priority = LOW),
        )
        // All three: 39; the later low part goes first, then the long one; the short one fits again
        assertEquals("aaaaaaaaaa · ccc", GlanceSubtitle.fit(parts, 20f, measure))
    }

    @Test
    fun lastPartShortenedWhenTooNarrow() {
        assertEquals("1 h 6 min", GlanceSubtitle.fit(commute, 12f, measure))
    }

    @Test
    fun lastPartNeverDroppedEvenIfItCannotFit() {
        assertEquals("1 h 6 min", GlanceSubtitle.fit(commute, 3f, measure))
    }

    @Test
    fun neverCutsMidWordOrAddsEllipsis() {
        val parts = listOf(
            Part("Snow from Fri 3 am", priority = HIGH),
            Part("Sample Region and Coast", priority = LOW),
            Part("+1 more", priority = MEDIUM),
        )
        for (width in 1..80) {
            val out = GlanceSubtitle.fit(parts, width.toFloat(), measure)
            assertTrue(out, !out.contains('…'))
            // Every piece of the result is one of the parts, whole
            out.split(GlanceSubtitle.SEPARATOR).forEach { piece ->
                assertTrue("$width: $piece", parts.any { it.text == piece || it.short == piece })
            }
        }
    }

    @Test
    fun lowerPriorityGoesFirstAndOrderIsKept() {
        val parts = listOf(
            Part("Snow from Fri 3 am", priority = HIGH),
            Part("Sample Region and Coast", priority = LOW),
            Part("+1 more", priority = MEDIUM),
        )
        assertEquals("Snow from Fri 3 am · +1 more", GlanceSubtitle.fit(parts, 30f, measure))
        assertEquals("Snow from Fri 3 am", GlanceSubtitle.fit(parts, 20f, measure))
    }

    @Test
    fun equalPriorityDropsTheLaterPartFirst() {
        val parts = listOf(Part("aaaa", priority = MEDIUM), Part("bbbb", priority = MEDIUM))
        assertEquals("aaaa", GlanceSubtitle.fit(parts, 6f, measure))
    }

    @Test
    fun leadIsAlwaysKeptAndPartsCanAllGo() {
        val out = GlanceSubtitle.fit(listOf(Part("Sample Region", priority = LOW)), 20f, measure, lead = "Snow from Fri 3 am")
        assertEquals("Snow from Fri 3 am", out)
        assertEquals(
            "Snow from Fri 3 am · Sample Region",
            GlanceSubtitle.fit(listOf(Part("Sample Region", priority = LOW)), 40f, measure, lead = "Snow from Fri 3 am"),
        )
    }

    @Test
    fun fitAfterMeasuresTheLeadButLeavesItOut() {
        val parts = listOf(Part("Sample Region", priority = LOW), Part("+1 more", priority = MEDIUM))
        // "Snow from Fri 3 am · +1 more" is 28; with the region it is 44
        assertEquals("+1 more", GlanceSubtitle.fitAfter(parts, 30f, measure, lead = "Snow from Fri 3 am"))
        assertEquals("Sample Region · +1 more", GlanceSubtitle.fitAfter(parts, 50f, measure, lead = "Snow from Fri 3 am"))
        assertEquals("Sample Region · +1 more", GlanceSubtitle.fitAfter(parts, 50f, measure, lead = null))
        // Nothing fits after the lead: nothing (the lead alone is what the launcher shows)
        assertEquals("", GlanceSubtitle.fitAfter(parts, 18f, measure, lead = "Snow from Fri 3 am"))
    }

    @Test
    fun separatorWidthIsCounted() {
        val parts = listOf(Part("ab", priority = HIGH), Part("cd", priority = LOW))
        // "ab · cd" is 7
        assertEquals("ab", GlanceSubtitle.fit(parts, 6f, measure))
        assertEquals("ab · cd", GlanceSubtitle.fit(parts, 7f, measure))
    }

    @Test
    fun emptyParts() {
        assertEquals("", GlanceSubtitle.fit(emptyList(), 10f, measure))
        assertEquals("lead", GlanceSubtitle.fit(emptyList(), 10f, measure, lead = "lead"))
    }

    @Test
    fun partHelperDropsBlankAndUselessShortForms() {
        assertNull(GlanceSubtitle.part(" "))
        assertNull(GlanceSubtitle.part("abc", short = "abcd")!!.short)
        assertNull(GlanceSubtitle.part("abc", short = "abc")!!.short)
        assertEquals("ab", GlanceSubtitle.part("abc", short = "ab")!!.short)
    }

    @Test
    fun partsForChecksTheyStillDescribeTheText() {
        val text = GlanceSubtitle.join(commute)
        assertEquals(commute, GlanceSubtitle.partsFor(text, commute))
        assertNull(GlanceSubtitle.partsFor("Sample · $text", commute))
        assertNull(GlanceSubtitle.partsFor(text, emptyList()))
        assertNull(GlanceSubtitle.partsFor(null, commute))
    }

    @Test
    fun shownLeavesOutLowParts() {
        assertEquals("1 h 6 min to work", GlanceSubtitle.shown(commute))
    }

    @Test
    fun compactTimeDropsZeroMinutesIn12HourOnly() {
        assertEquals("3 am", GlanceSubtitle.compactTime("3:00 am", 0, h24 = false))
        assertEquals("3 PM", GlanceSubtitle.compactTime("3:00\u202FPM", 0, h24 = false).replace('\u202F', ' '))
        assertEquals("3:05 am", GlanceSubtitle.compactTime("3:05 am", 5, h24 = false))
        assertEquals("03:00", GlanceSubtitle.compactTime("03:00", 0, h24 = true))
        assertEquals("3", GlanceSubtitle.compactTime("3:00", 0, h24 = false))
    }

    @Test
    fun withoutMarkerDropsAmPm() {
        val markers = listOf("am", "pm")
        assertEquals("8:05", GlanceSubtitle.withoutMarker("8:05 am", markers))
        assertEquals("8:05", GlanceSubtitle.withoutMarker("8:05\u202Fam", markers))
        assertEquals("08:05", GlanceSubtitle.withoutMarker("08:05", markers))
        assertEquals("8:05", GlanceSubtitle.withoutMarker("8:05 AM", listOf("AM", "PM")))
    }
}
