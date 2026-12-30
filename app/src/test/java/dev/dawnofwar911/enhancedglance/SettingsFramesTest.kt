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
 * screen (docs/SETTINGS.md, "Motion"). Each page is drawn as one layer: its opaque background
 * (placed by backgroundX, scale and corners, the same colour as the floor) with its content on
 * it, everywhere on it (the worst case for overlap). At every sample point of every millisecond the
 * test works out how much of each page's content shows, and checks:
 *  - no overlap: two pages' content never shows at the same time, anywhere;
 *  - no gap: the stretch where no page's content shows is at most two frames at 120 Hz;
 *  - nothing removed while visible: a layer leaves the screen only once its alpha is ~0, and a
 *    commit hands over to the popped page with nothing changing on screen;
 *  - no jumps: every value moves by no more than its curve's top speed allows from one
 *    millisecond to the next, and the first frame of each motion is the frame before it;
 *  - one background: the background colour at every point stays the page colour throughout.
 */
class SettingsFramesTest {
    private val w = 1080f
    private val h = 2400f
    private val density = 2.625f
    private val slide = SettingsFrames.SLIDE_DP * density
    private val shift = SettingsFrames.GESTURE_SHIFT_DP * density

    private data class Drawn(val page: String, val frame: PageFrame)

    /** Sample points: every 8 px across, at a few heights (top, middle, bottom edges included). */
    private val points = buildList {
        var x = 0.5f
        while (x < w) {
            for (y in listOf(0.5f, 40f, h / 2, h - 40f, h - 0.5f)) add(x to y)
            x += 8f
        }
    }

    private fun covers(f: PageFrame, x: Float, y: Float): Boolean {
        val pw = w * f.scale
        val ph = h * f.scale
        val left = f.backgroundX + (w - pw) / 2f
        val top = (h - ph) / 2f
        if (x < left || x > left + pw || y < top || y > top + ph) return false
        val r = f.cornerDp * density * f.scale
        if (r <= 0f) return true
        val cx = x.coerceIn(left + r, left + pw - r)
        val cy = y.coerceIn(top + r, top + ph - r)
        return (x - cx) * (x - cx) + (y - cy) * (y - cy) <= r * r
    }

    /**
     * How much of each page's content shows at each point (back to front, each layer over the
     * ones under it). Also the background: the page colour and the floor colour are both 1, so
     * the background at every point must stay 1 (a scrim or a differently coloured page would
     * not).
     */
    private fun composite(layers: List<Drawn>): List<Pair<Map<String, Float>, Float>> = points.map { (x, y) ->
        var shown = mutableMapOf<String, Float>()
        var background = FLOOR
        for (l in layers) {
            val a = l.frame.alpha
            if (a <= 0f || !covers(l.frame, x, y)) continue
            shown = shown.mapValues { it.value * (1f - a) }.toMutableMap()
            shown[l.page] = (shown[l.page] ?: 0f) + a
            background = background * (1f - a) + PAGE * a
        }
        shown to background
    }

    private fun assertFrame(layers: List<Drawn>, what: String): Float {
        var maxShown = 0f
        composite(layers).forEachIndexed { i, (shown, background) ->
            val visible = shown.filterValues { it > VISIBLE }
            assertTrue("$what: pages overlap at ${points[i]}: $shown", visible.size <= 1)
            assertEquals("$what: background tone at ${points[i]}", PAGE, background, 1e-5f)
            maxShown = maxOf(maxShown, shown.values.maxOrNull() ?: 0f)
        }
        return maxShown
    }

    /** The fastest a fast-out-slow-in value moves per unit of its own time. */
    private val curveTopSpeed: Float = (0 until 1000).maxOf { i ->
        val e = SettingsFrames.FAST_OUT_SLOW_IN
        (e.transform((i + 1) / 1000f) - e.transform(i / 1000f)) * 1000f
    }

    /** One millisecond to the next, each value within [maxX] px, [maxScale], [maxAlpha]. */
    private fun assertStep(prev: PageFrame, now: PageFrame, maxX: Float, maxScale: Float, maxAlpha: Float, what: String) {
        assertTrue("$what: moved ${now.backgroundX - prev.backgroundX} px (max $maxX)", abs(now.backgroundX - prev.backgroundX) <= maxX + 1e-3f)
        assertTrue("$what: content moved ${now.contentX - prev.contentX} px (max $maxX)", abs(now.contentX - prev.contentX) <= maxX + 1e-3f)
        assertTrue("$what: scale jumped ${now.scale - prev.scale}", abs(now.scale - prev.scale) <= maxScale + 1e-5f)
        assertTrue("$what: alpha jumped ${now.alpha - prev.alpha}", abs(now.alpha - prev.alpha) <= maxAlpha + 1e-5f)
        assertTrue("$what: corners jumped", abs(now.cornerDp - prev.cornerDp) <= SettingsFrames.GESTURE_CORNER_DP * maxScale / (1f - SettingsFrames.GESTURE_SCALE) + 1e-3f)
    }

    /** Layers leaving between two frames must already be invisible. */
    private fun assertNothingRemovedVisible(prev: List<Drawn>, now: List<Drawn>, what: String) {
        val kept = now.map { it.page }.toSet()
        prev.filter { it.page !in kept }.forEach {
            assertTrue("$what: ${it.page} removed at alpha ${it.frame.alpha}", it.frame.alpha <= VISIBLE)
        }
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
    fun sharedAxis_neverTwoPagesAtOnce_gapAtMostTwoFrames_nothingRemovedVisible() {
        for (sign in listOf(1f, -1f)) {
            var gapMs = 0
            var prev = listOf(Drawn("old", SettingsFrames.STILL))
            for (step in 0..SettingsFrames.SHARED_AXIS_MS) {
                val ms = step.toFloat()
                val layers = sharedAxisLayers(ms, sign)
                val shown = assertFrame(layers, "shared axis $sign at $ms ms")
                if (shown < GAP) gapMs++
                assertNothingRemovedVisible(prev, layers, "shared axis $sign at $ms ms")
                prev = layers
            }
            assertTrue("no page shows for $gapMs ms", gapMs <= TWO_FRAMES_MS)
            // The old page has faded out by 35%, and the new one only starts then.
            assertEquals(0f, SettingsFrames.outgoingAlpha(SettingsFrames.FADE_OUT_MS.toFloat()), 0f)
            assertEquals(0f, SettingsFrames.incomingAlpha(SettingsFrames.FADE_OUT_MS.toFloat()), 0f)
            assertTrue(abs(SettingsFrames.FADE_OUT_MS - 0.35f * SettingsFrames.SHARED_AXIS_MS) <= 1f)
        }
    }

    @Test
    fun sharedAxis_firstFrameIsTheFrameBefore_lastFrameIsStill_noStepFasterThanTheCurve() {
        for (sign in listOf(1f, -1f)) {
            // The first frame looks exactly like the page before it: the old page still in place.
            val first = sharedAxisLayers(0f, sign)
            assertEquals(listOf("old", "new"), first.map { it.page })
            assertEquals(SettingsFrames.STILL, first[0].frame)
            assertEquals(0f, first[1].frame.alpha, 0f)
            assertEquals(SettingsFrames.STILL, SettingsFrames.current(SettingsFrames.SHARED_AXIS_MS.toFloat(), sign, slide))
            val maxX = slide * curveTopSpeed / SettingsFrames.SHARED_AXIS_MS
            var lastOld = SettingsFrames.outgoing(0f, sign, slide)
            var lastNew = SettingsFrames.current(0f, sign, slide)
            assertEquals(sign * slide, lastNew.contentX, 1e-3f)
            for (step in 1..SettingsFrames.SHARED_AXIS_MS) {
                val ms = step.toFloat()
                val old = SettingsFrames.outgoing(ms, sign, slide)
                val new = SettingsFrames.current(ms, sign, slide)
                assertStep(lastOld, old, maxX, 0f, 1f / SettingsFrames.FADE_OUT_MS, "old at $ms ms")
                assertStep(lastNew, new, maxX, 0f, 1f / (SettingsFrames.SHARED_AXIS_MS - SettingsFrames.FADE_OUT_MS), "new at $ms ms")
                // Each keeps going one way: the old page away, the new one in.
                assertTrue(sign * (old.contentX - lastOld.contentX) <= 1e-4f)
                assertTrue(sign * (new.contentX - lastNew.contentX) <= 1e-4f)
                // Backgrounds never move or shrink in a switch.
                assertEquals(0f, new.backgroundX, 0f)
                assertEquals(1f, new.scale, 0f)
                lastOld = old
                lastNew = new
            }
        }
    }

    @Test
    fun sharedAxis_interrupted_theLeavingPageStartsFromHowOpaqueItWas() {
        // A second page change 150 ms into the first: the page that was arriving (alpha 0.23) leaves from 0.23, not 1.
        val was = SettingsFrames.incomingAlpha(150f)
        assertEquals(was, SettingsFrames.outgoing(0f, 1f, slide, startAlpha = was).alpha, 1e-6f)
        assertEquals(0f, SettingsFrames.outgoing(SettingsFrames.FADE_OUT_MS.toFloat(), 1f, slide, startAlpha = was).alpha, 0f)
    }

    // ---- Predictive back ---------------------------------------------------------------------------

    private val arrived = SettingsFrames.SHARED_AXIS_MS.toFloat()

    private fun gestureLayers(progress: Float, toward: Float): List<Drawn> =
        SettingsPageLayers.layers("open", behind = "previous", outgoing = null).map {
            when (it.role) {
                SettingsPageLayers.Role.BEHIND -> Drawn(it.page, SettingsFrames.behind(null, toward, slide))
                else -> Drawn(it.page, SettingsFrames.current(arrived, 1f, slide, progress, toward, shift))
            }
        }

    private fun commitLayers(ms: Float, from: Float, toward: Float): List<Drawn> {
        val open = if (SettingsFrames.committingDrawn(ms)) "open" else null
        return buildList {
            add(Drawn("previous", SettingsFrames.behind(ms, toward, slide)))
            if (open != null) add(Drawn(open, SettingsFrames.committing(ms, from, toward, shift, slide)))
        }
    }

    @Test
    fun gesture_everyProgress_onlyTheOpenPageShows_onTheSameBackground() {
        for (toward in listOf(1f, -1f)) {
            for (i in 0..50) {
                val layers = gestureLayers(i / 50f, toward)
                assertFrame(layers, "gesture ${i / 50f} toward $toward")
                composite(layers).forEach { (shown, _) -> assertEquals(0f, shown["previous"] ?: 0f, 0f) }
            }
            // A gesture that starts shows nothing new: progress 0 is the still page.
            assertEquals(SettingsFrames.STILL, gestureLayers(0f, toward).last().frame)
        }
    }

    @Test
    fun commit_fromAnyProgress_shrinksAwayThenThePreviousPageArrives_noOverlapNoJumpNoPop() {
        val maxScaleStep = (1f - SettingsFrames.GESTURE_SCALE) * curveTopSpeed / SettingsFrames.FADE_OUT_MS
        val maxX = shift * curveTopSpeed / SettingsFrames.FADE_OUT_MS + slide * curveTopSpeed / SettingsFrames.COMMIT_MS
        for (toward in listOf(1f, -1f)) {
            // 0: the back key, or a gesture whose progress never reached the app (the played shrink).
            for (from in listOf(0f, 0.015f, 0.4f, 1f)) {
                val what = "commit from $from toward $toward"
                // The commit's first frame is the gesture's last.
                assertEquals(gestureLayers(from, toward).last().frame, commitLayers(0f, from, toward).last().frame)
                var prev = gestureLayers(from, toward)
                var prevOpen = prev.last().frame
                var prevBehind = SettingsFrames.behind(0f, toward, slide)
                var gapMs = 0
                for (step in 0..SettingsFrames.COMMIT_MS) {
                    val ms = step.toFloat()
                    val layers = commitLayers(ms, from, toward)
                    val shown = assertFrame(layers, "$what at $ms ms")
                    if (shown < GAP) gapMs++
                    assertNothingRemovedVisible(prev, layers, "$what at $ms ms")
                    layers.firstOrNull { it.page == "open" }?.let {
                        assertStep(prevOpen, it.frame, maxX, maxScaleStep, 1f / SettingsFrames.FADE_OUT_MS, "$what at $ms ms")
                        // It keeps shrinking and keeps going the same way.
                        assertTrue("$what: grew at $ms ms", it.frame.scale <= prevOpen.scale + 1e-6f)
                        assertTrue("$what: turned back at $ms ms", toward * (it.frame.backgroundX - prevOpen.backgroundX) >= -1e-4f)
                        prevOpen = it.frame
                    }
                    val behind = layers.first().frame
                    assertStep(prevBehind, behind, slide * curveTopSpeed / SettingsFrames.COMMIT_MS, 0f, 1f / (SettingsFrames.COMMIT_MS - SettingsFrames.FADE_OUT_MS), "$what (previous) at $ms ms")
                    prevBehind = behind
                    prev = layers
                }
                assertTrue("$what: no page shows for $gapMs ms", gapMs <= TWO_FRAMES_MS)
                // Played from the still page, the shrink reaches 90% while it fades: one motion.
                assertEquals(1f, SettingsFrames.commitProgress(SettingsFrames.FADE_OUT_MS.toFloat(), from), 1e-6f)
                // The pop shows the page that was behind, the same page in the same place.
                val end = commitLayers(SettingsFrames.COMMIT_MS.toFloat(), from, toward)
                assertEquals(listOf(Drawn("previous", SettingsFrames.STILL)), end)
                val popped = SettingsPageLayers.layers("previous", behind = null, outgoing = null).map {
                    Drawn(it.page, SettingsFrames.current(arrived, -1f, slide))
                }
                assertEquals(end, popped)
            }
        }
    }

    @Test
    fun cancel_springsBackToTheStillPage() {
        assertEquals(SettingsFrames.STILL, SettingsFrames.current(arrived, 1f, slide, 0f, 1f, shift))
    }

    @Test
    fun gestureStart_fold8Recording_firstEventWithProgressDoesNotJump_fingerIsFollowed() {
        // Build 140 on a Fold8 Ultra: the first event carried ~0.07 progress, every later one 0.
        val touch = SettingsBackProgress(rangePx = 240f * density, slopPx = SettingsFrames.TOUCH_SLOP_DP * density)
        var last = SettingsFrames.STILL
        val xs = listOf(4f, 4f, 6f, 20f, 40f, 70f, 110f, 160f, 220f, 300f)
        xs.forEachIndexed { i, x ->
            val p = touch.onEvent(if (i == 0) 0.07f else 0f, x)
            val f = SettingsFrames.current(arrived, 1f, slide, p, 1f, shift)
            if (i == 0) assertEquals("the start event moved the page", SettingsFrames.STILL, f)
            // Never more than the per-event cap.
            assertTrue(abs(f.scale - last.scale) <= (1f - SettingsFrames.GESTURE_SCALE) * SettingsBackProgress.MAX_STEP + 1e-5f)
            last = f
        }
        assertFalse(touch.followingSystem)
        assertTrue(touch.tracked)
        assertTrue(last.scale < 1f)
        // And with the finger still too: nothing moves, the release plays the shrink.
        val still = SettingsBackProgress(rangePx = 240f * density, slopPx = SettingsFrames.TOUCH_SLOP_DP * density)
        still.onEvent(0.07f, 4f)
        repeat(20) { assertEquals(0f, still.onEvent(0f, 4f), 0f) }
        assertFalse(still.tracked)
    }

    // ---- Clock and curves --------------------------------------------------------------------------

    @Test
    fun clock_oneValueForEverything_durationScaleHonoured_dropsSkipAhead() {
        val start = 1_000_000_000L
        assertEquals(0f, SettingsFrames.elapsedMs(start, start, 1f, 300), 0f)
        assertEquals(100f, SettingsFrames.elapsedMs(start, start + 100_000_000L, 1f, 300), 1e-3f)
        // One UI's 0.5x animation speed: twice as fast. Animations off: straight to the end.
        assertEquals(200f, SettingsFrames.elapsedMs(start, start + 100_000_000L, 0.5f, 300), 1e-3f)
        assertEquals(300f, SettingsFrames.elapsedMs(start, start, 0f, 300), 0f)
        assertEquals(300f, SettingsFrames.elapsedMs(start, start + 900_000_000L, 1f, 300), 0f)
        // A dropped frame (33 ms gap) lands where it would have anyway: slide and fade agree.
        val ms = SettingsFrames.elapsedMs(start, start + 133_000_000L, 1f, 300)
        val f = SettingsFrames.current(ms, 1f, slide)
        assertEquals(SettingsFrames.incomingAlpha(133f), f.alpha, 1e-4f)
        assertEquals(slide * (1f - SettingsFrames.slideFraction(133f)), f.contentX, 1e-3f)
    }

    @Test
    fun curves_matchMaterial() {
        val e = SettingsFrames.FAST_OUT_SLOW_IN
        assertEquals(0f, e.transform(0f), 0f)
        assertEquals(1f, e.transform(1f), 0f)
        // Compose's FastOutSlowInEasing at 0.5 is about 0.774.
        assertEquals(0.774f, e.transform(0.5f), 0.005f)
        assertEquals(0.9f, SettingsFrames.scale(1f), 1e-6f)
        assertEquals(28f, SettingsFrames.cornerDp(1f), 1e-6f)
    }

    private companion object {
        const val FLOOR = 1f
        const val PAGE = 1f
        const val VISIBLE = 0.01f
        const val GAP = 0.05f

        /** Two frames at 120 Hz. */
        const val TWO_FRAMES_MS = 17
    }
}
