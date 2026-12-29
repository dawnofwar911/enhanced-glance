package dev.dawnofwar911.enhancedglance.smartspace.glance

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Origami's GlanceCrestContrast rule: a disc only for crests that barely show on the backdrop. */
class GlanceCrestContrastTest {

    // Relative luminance of a few colours (WCAG): navy #132257 (Spurs), white, Brighton blue #0057B8.
    private val navy = 0.0178
    private val white = 1.0
    private val brightonBlue = 0.0976

    private fun crest(vararg parts: Pair<Double, Int>) = parts.flatMap { (l, n) -> List(n) { 255 to l } }

    @Test fun navyCrestGetsADiscOnADarkBackdrop() {
        val shares = GlanceCrestContrast.shares(crest(navy to 80, white to 20))!!
        assertTrue(GlanceCrestContrast.needsBacking(shares, darkBackdrop = true))
        assertFalse(GlanceCrestContrast.needsBacking(shares, darkBackdrop = false))
    }

    @Test fun blueAndWhiteCrestIsLeftAlone() {
        // Brighton: about half white, half blue; the white alone clears 40% on a dark backdrop.
        val shares = GlanceCrestContrast.shares(crest(white to 55, brightonBlue to 45))!!
        assertFalse(GlanceCrestContrast.needsBacking(shares, darkBackdrop = true))
    }

    @Test fun transparentPixelsDontCount() {
        assertNull(GlanceCrestContrast.shares(List(10) { 0 to navy }))
        val shares = GlanceCrestContrast.shares(List(90) { 0 to navy } + List(10) { 255 to white })!!
        assertFalse(GlanceCrestContrast.needsBacking(shares, darkBackdrop = true))
    }

    @Test fun unreadableIconGetsNoDisc() {
        assertFalse(GlanceCrestContrast.needsBacking(FloatArray(0), darkBackdrop = true))
    }
}
