package dev.dawnofwar911.enhancedglance.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Stack swipe shows one card at a time: checked against AOSP StackView's own distances
 * (android17-release) for the layout in glance_stack_body.xml, at 1-row and 2-row heights (dp).
 */
class GlanceStackGeometryTest {

    private val pad = 4f // StackView.FRAME_PADDING, dp
    private val heights = listOf(40f, 64f, 80f, 100f, 140f, 180f, 260f)

    @Test fun frontCardIsExactlyTheWidget() {
        for (h in heights) {
            assertEquals("front top at $h", 0f, GlanceStackGeometry.cardTop(1, h, pad), 0.01f)
            assertEquals("front height at $h", h, GlanceStackGeometry.cardHeight(1, h), 0.01f)
        }
    }

    @Test fun cardsBehindAreAboveTheWidgetOutOfView() {
        for (h in heights) for (i in 2..4) {
            val bottom = GlanceStackGeometry.cardTop(i, h, pad) + GlanceStackGeometry.cardHeight(i, h)
            assertTrue("card $i bottom $bottom at $h", bottom < 0f)
        }
    }

    @Test fun swipeDownLetsGoOfTheCardOnlyOnceMostOfItIsBelowTheWidget() {
        for (h in heights) {
            val threshold = GlanceStackGeometry.swipeThreshold(h, pad)
            // StackView lets go after the finger dragged the card this far (1:1): at least 60% of it is gone.
            assertTrue("threshold $threshold at $h", threshold >= 0.6f * h)
            // The rest of the slide out is 1 - threshold / slide; the card leaves the widget after
            // (h - threshold) of the remaining (slide - threshold), a small part of the animation.
            val slide = GlanceStackGeometry.slideAmount(h, pad)
            val leftAfter = (h - threshold) / (slide - threshold)
            assertTrue("leaves after $leftAfter of the slide at $h", leftAfter < 0.15f)
        }
    }

    @Test fun swipeUpBringsThePreviousCardFromOutOfView() {
        for (h in heights) {
            val slide = GlanceStackGeometry.slideAmount(h, pad)
            val threshold = GlanceStackGeometry.swipeThreshold(h, pad)
            // The previous card waits slide below its place and follows the finger up; it stays
            // below the widget for the whole drag up to the threshold.
            assertTrue("previous card enters during the drag at $h", slide - threshold > h)
        }
    }

    @Test fun layoutWeightSumsMatchTheGeometry() {
        val xml = listOf("src/main/res/layout/glance_stack_body.xml", "app/src/main/res/layout/glance_stack_body.xml")
            .map(::File).first { it.exists() }.readText()
        val bleed = Regex("""android:id="@\+id/stack_bleed"[\s\S]*?android:weightSum="([0-9.]+)"""").find(xml)!!
        assertEquals(1f / GlanceStackGeometry.HEIGHT_FACTOR, bleed.groupValues[1].toFloat(), 0.0001f)
        val row = Regex("""android:orientation="horizontal"\s+android:weightSum="([0-9.]+)"""").find(xml)!!
        assertEquals(GlanceStackGeometry.WIDTH_FACTOR, row.groupValues[1].toFloat(), 0.0001f)
        // No fixed huge height on the item any more: its height is the widget's (GlanceRenderer.stack).
        val item = listOf("src/main/res/layout/glance_stack_item.xml", "app/src/main/res/layout/glance_stack_item.xml")
            .map(::File).first { it.exists() }.readText()
        assertTrue(!item.contains("android:minHeight"))
    }
}
