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

package dev.dawnofwar911.enhancedglance

import dev.dawnofwar911.enhancedglance.SettingsFrames.PageFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * The settings' page motion stepped through a millisecond at a time and composited on a model
 * screen (docs/SETTINGS.md, "Motion"). Each page is its opaque background (placed by backgroundX,
 * scale and corners) with its content on it; the floor under all pages is the same colour. At every
 * sample point of every frame the test works out how much of each page shows, and checks:
 *  - no empty frame: the bare floor never shows (some page covers every point);
 *  - no strip: the page being left shows only through the arriving page's fade, the same amount
 *    at every point, never as a band beside a sliding page;
 *  - opaque quickly: the arriving page is fully opaque by 90 ms and the old one is gone after;
 *  - no content outside its own page: content is offset on its background only where the
 *    background covers the whole screen (or the page is clipped);
 *  - no jumps: what is on screen changes by a small step from one millisecond to the next, the
 *    first frame of each motion matches the frame before it, and a commit hands over to the page
 *    that was drawn behind without any change on screen.
 */
class SettingsFramesTest {
    private val w = 1080f
    private val h = 2400f
    private val density = 2.625f
    private val slide = SettingsFrames.SLIDE_DP * density
    private val shift = SettingsFrames.GESTURE_SHIFT_DP * density
    private val exitShift = SettingsFrames.COMMIT_SHIFT_DP * density

    private data class Drawn(val page: String, val frame: PageFrame)

    /** Sample points: every 4 px across, at a few heights (top, middle, bottom edges included). */
    private val points = buildList {
        var x = 0.5f
        while (x < w) {
            for (y in listOf(0.5f, 40f, h / 2, h - 40f, h - 0.5f)) add(x to y)
            x += 4f
        }
    }

    private fun covers(f: PageFrame, x: Float, y: Float): Boolean {
        val pw = w * f.scale
        val ph = h * f.scale
        val left = f.backgroundX + (w - pw) / 2f
        val top = (h - ph) / 2f
        if (x < left || x > left + pw || y < top || y > top + ph) return false
        // Rounded corners: outside the quarter circle in each corner.
        val r = f.cornerDp * density * f.scale
        if (r <= 0f) return true
        val cx = x.coerceIn(left + r, left + pw - r)
        val cy = y.coerceIn(top + r, top + ph - r)
        return (x - cx) * (x - cx) + (y - cy) * (y - cy) <= r * r
    }

    /** How much of each page shows at each point, "" being the bare floor. */
    private fun composite(layers: List<Drawn>): List<Map<String, Float>> = points.map { (x, y) ->
        var shown = mutableMapOf("" to 1f)
        for (l in layers) {
            if (l.frame.alpha <= 0f || !covers(l.frame, x, y)) continue
            val a = l.frame.alpha
            val next = shown.mapValues { it.value * (1f - a) }.toMutableMap()
            next[l.page] = (next[l.page] ?: 0f) + a
            shown = next
        }
        shown
    }

    private fun assertNoEmptyPoint(c: List<Map<String, Float>>, what: String) {
        c.forEachIndexed { i, m -> assertEquals("$what: floor shows at ${points[i]}", 0f, m[""] ?: 0f, 1e-4f) }
    }

    private fun assertContentStaysOnItsPage(f: PageFrame, what: String) {
        if (abs(f.slideX) > 1e-3f) {
            val fullScreen = f.scale == 1f && f.backgroundX == 0f
            assertTrue("$what: content slid ${f.slideX} px on a background that doesn't cover the screen", fullScreen || f.cornerDp > 0f)
        }
    }

    /** One millisecond to the next: the page moves, shrinks and fades by small steps only. */
    private fun assertSmooth(prev: PageFrame, now: PageFrame, what: String) {
        assertTrue("$what: moved ${now.backgroundX - prev.backgroundX} px", abs(now.backgroundX - prev.backgroundX) <= 4f)
        assertTrue("$what: content moved ${now.contentX - prev.contentX} px", abs(now.contentX - prev.contentX) <= 4f)
        assertTrue("$what: scale jumped", abs(now.scale - prev.scale) <= 0.005f)
        assertTrue("$what: alpha jumped", abs(now.alpha - prev.alpha) <= 0.05f)
        assertTrue("$what: corners jumped", abs(now.cornerDp - prev.cornerDp) <= 1f)
    }

    private fun maxDelta(a: List<Map<String, Float>>, b: List<Map<String, Float>>): Float {
        var d = 0f
        for (i in a.indices) for (k in a[i].keys + b[i].keys) d = maxOf(d, abs((a[i][k] ?: 0f) - (b[i][k] ?: 0f)))
        return d
    }

    // ---- Shared axis X: forward, back with the header arrow, and both in RTL ----------------------

    private fun sharedAxisLayers(ms: Float, sign: Float): List<Drawn> {
        val outgoing = if (SettingsFrames.outgoingDrawn(ms)) "old" else null
        return SettingsPageLayers.layers("new", behind = null, outgoing = outgoing).map {
            when (it.role) {
                SettingsPageLayers.Role.OUTGOING -> Drawn(it.page, SettingsFrames.outgoing(ms, sign, slide))
                else -> Drawn(it.page, SettingsFrames.current(ms, sign, slide))
            }
        }
    }

    @Test
    fun sharedAxis_everyFrame_noStripNoEmptyFrameOpaqueBy90ms() {
        for (sign in listOf(1f, -1f)) {
            for (step in 0..SettingsFrames.SHARED_AXIS_MS) {
                val ms = step.toFloat()
                val layers = sharedAxisLayers(ms, sign)
                layers.forEach { assertContentStaysOnItsPage(it.frame, "shared axis $sign at $ms ms") }
                val c = composite(layers)
                assertNoEmptyPoint(c, "shared axis $sign at $ms ms")
                val a = SettingsFrames.incomingAlpha(ms)
                c.forEachIndexed { i, m ->
                    // The old page shows exactly as much as the new one hasn't faded in yet,
                    // the same at every point: no band of it beside the arriving page.
                    assertEquals("old page at ${points[i]}, $ms ms, sign $sign", 1f - a, m["old"] ?: 0f, 1e-4f)
                    assertEquals("new page at ${points[i]}, $ms ms, sign $sign", a, m["new"] ?: 0f, 1e-4f)
                }
                if (ms >= SettingsFrames.FADE_IN_MS) {
                    assertEquals(1f, a, 0f)
                    assertTrue("old page still drawn at $ms ms", layers.none { it.page == "old" })
                }
            }
        }
        assertTrue(SettingsFrames.FADE_IN_MS <= 100)
    }

    @Test
    fun sharedAxis_firstFrameIsTheFrameBefore_lastFrameIsStill_smoothInBetween() {
        for (sign in listOf(1f, -1f)) {
            val before = composite(listOf(Drawn("old", SettingsFrames.STILL)))
            assertEquals(0f, maxDelta(before, composite(sharedAxisLayers(0f, sign))), 1e-4f)
            assertEquals(SettingsFrames.STILL, SettingsFrames.current(SettingsFrames.SHARED_AXIS_MS.toFloat(), sign, slide))
            // The arriving content moves in from 30 dp, never jumping: at most 1/60 of the slide per ms.
            var lastX = SettingsFrames.current(0f, sign, slide).contentX
            assertEquals(sign * slide, lastX, 1e-3f)
            for (step in 1..SettingsFrames.SHARED_AXIS_MS) {
                val x = SettingsFrames.current(step.toFloat(), sign, slide).contentX
                assertTrue("content jumped ${x - lastX} px at $step ms", abs(x - lastX) <= slide / 60f)
                assertTrue("content moved back at $step ms", sign * (lastX - x) >= -1e-4f)
                lastX = x
            }
            // The arriving page's background never moves: nothing is ever uncovered beside it.
            for (step in 0..SettingsFrames.SHARED_AXIS_MS) {
                val f = SettingsFrames.current(step.toFloat(), sign, slide)
                assertEquals(0f, f.backgroundX, 0f)
                assertEquals(1f, f.scale, 0f)
            }
        }
    }

    // ---- Predictive back: during the gesture, commit, cancel, and the played fallback -------------

    private fun backLayers(progress: Float, exit: Float, toward: Float): List<Drawn> =
        SettingsPageLayers.layers("open", behind = "previous", outgoing = null).map {
            when (it.role) {
                SettingsPageLayers.Role.BEHIND -> Drawn(it.page, SettingsFrames.behind())
                else -> Drawn(
                    it.page,
                    SettingsFrames.current(
                        SettingsFrames.SHARED_AXIS_MS.toFloat(), 1f, slide, progress, exit, toward, shift, exitShift,
                    ),
                )
            }
        }

    private fun assertBackFrame(progress: Float, exit: Float, toward: Float, what: String) {
        val layers = backLayers(progress, exit, toward)
        layers.forEach { assertContentStaysOnItsPage(it.frame, what) }
        val open = layers.last().frame
        val c = composite(layers)
        assertNoEmptyPoint(c, what)
        c.forEachIndexed { i, m ->
            val (x, y) = points[i]
            // Around the shrinking page only the page back returns to shows, full size and still;
            // on it, the open page at its alpha. Never a third page or the floor.
            assertTrue("$what: a third page at ${points[i]}", m.keys.all { it == "open" || it == "previous" || (it == "" && m[it]!! < 1e-4f) })
            if (!covers(open, x, y)) assertEquals("$what: previous page at ${points[i]}", 1f, m["previous"] ?: 0f, 1e-4f)
            else assertEquals("$what: open page at ${points[i]}", open.alpha, m["open"] ?: 0f, 1e-4f)
        }
    }

    @Test
    fun gesture_everyProgress_previousPageBehindFillsAroundTheShrinkingPage() {
        for (toward in listOf(1f, -1f)) {
            for (i in 0..50) assertBackFrame(i / 50f, 0f, toward, "gesture ${i / 50f} toward $toward")
            // A gesture that starts shows nothing new: progress 0 is the still page.
            assertEquals(SettingsFrames.STILL, backLayers(0f, 0f, toward).last().frame)
        }
    }

    @Test
    fun commit_fromWhereTheFingerLeftIt_thenThePopChangesNothingOnScreen() {
        for (toward in listOf(1f, -1f)) {
            for (released in listOf(0.02f, 0.4f, 1f)) {
                var last = backLayers(released, 0f, toward).last().frame
                for (step in 0..SettingsFrames.COMMIT_MS) {
                    val e = SettingsFrames.commitExit(step.toFloat())
                    assertBackFrame(released, e, toward, "commit from $released at $step ms")
                    val now = backLayers(released, e, toward).last().frame
                    assertSmooth(last, now, "commit from $released at $step ms")
                    last = now
                }
                // The open page is gone at the end of the commit...
                assertEquals(0f, backLayers(released, 1f, toward).last().frame.alpha, 1e-5f)
                // ...and the pop shows the page that was behind, the same page in the same place.
                val popped = SettingsPageLayers.layers("previous", behind = null, outgoing = null).map {
                    Drawn(it.page, SettingsFrames.current(SettingsFrames.SHARED_AXIS_MS.toFloat(), -1f, slide))
                }
                assertEquals(0f, maxDelta(composite(backLayers(released, 1f, toward)), composite(popped)), 1e-4f)
            }
        }
    }

    @Test
    fun playedBack_backKeyOrNoProgress_startsStill_shrinksThenCommits_noJumps() {
        for (from in listOf(0f, 0.01f)) {
            val (p0, e0) = SettingsFrames.played(0f, from)
            assertEquals(from, p0, 1e-5f)
            assertEquals(0f, e0, 0f)
            if (from == 0f) assertEquals(SettingsFrames.STILL, backLayers(p0, e0, 1f).last().frame)
            var last = backLayers(p0, e0, 1f).last().frame
            var lastP = p0
            for (step in 0..SettingsFrames.PLAYED_BACK_MS) {
                val (p, e) = SettingsFrames.played(step.toFloat(), from)
                assertTrue("progress went back at $step ms", p >= lastP - 1e-5f)
                lastP = p
                assertBackFrame(p, e, 1f, "played back at $step ms")
                val now = backLayers(p, e, 1f).last().frame
                assertSmooth(last, now, "played back at $step ms")
                last = now
            }
            val (pEnd, eEnd) = SettingsFrames.played(SettingsFrames.PLAYED_BACK_MS.toFloat(), from)
            assertEquals(1f, pEnd, 0f)
            assertEquals(1f, eEnd, 1e-5f)
        }
    }

    @Test
    fun cancel_springsBackToTheStillPage() {
        // The spring ends at progress 0 with no exit: exactly the page as it was before the gesture.
        assertEquals(SettingsFrames.STILL, SettingsFrames.current(SettingsFrames.SHARED_AXIS_MS.toFloat(), 1f, slide, 0f, 0f, 1f, shift, exitShift))
    }

    @Test
    fun shrinkAndCorners_keptThroughTheCommit() {
        assertEquals(0.96f, SettingsFrames.scale(0.4f), 1e-4f)
        assertEquals(11.2f, SettingsFrames.cornerDp(0.4f), 1e-4f)
        val f = SettingsFrames.current(300f, 1f, slide, 0.4f, 0.7f, 1f, shift, exitShift)
        assertEquals(0.96f, f.scale, 1e-4f)
        assertEquals(11.2f, f.cornerDp, 1e-4f)
        assertEquals(shift * 0.4f + exitShift * 0.7f, f.backgroundX, 1e-3f)
        assertEquals(0.3f, f.alpha, 1e-4f)
        assertFalse(SettingsFrames.outgoingDrawn(300f))
    }

    @Test
    fun curves_matchMaterial() {
        val e = SettingsFrames.FAST_OUT_SLOW_IN
        assertEquals(0f, e.transform(0f), 0f)
        assertEquals(1f, e.transform(1f), 0f)
        // Compose's FastOutSlowInEasing at 0.5 is about 0.774.
        assertEquals(0.774f, e.transform(0.5f), 0.005f)
        val a = SettingsFrames.EMPHASIZED_ACCELERATE
        assertTrue(a.transform(0.5f) < 0.2f)
        assertEquals(1f, a.transform(1f), 0f)
    }
}
