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

import kotlin.math.abs

/**
 * The settings' page motion, frame by frame (docs/SETTINGS.md, "Motion"): every number and curve
 * the pages are drawn with comes from here, so the whole timeline is plain Kotlin and the JVM tests
 * (SettingsFramesTest) can step through it a millisecond at a time and check what is on screen.
 * The same file, apart from its package, in Enhanced Glance and Enhanced Feed.
 *
 * Every page has the same opaque background colour as the floor under all pages, so what moves
 * and fades is, to the eye, only a page's content. Two pages' content is never visible at the same
 * time: page changes are Material's shared axis X with its fade-through timing (the page being
 * left fades out over the first 35% while it slides 30 dp away; only then does the arriving page
 * fade in, sliding in from 30 dp), and predictive back mirrors it (the open page shrinks away and
 * fades out first, then the page back returns to fades in). Each timeline is driven by one value,
 * the milliseconds since it started ([elapsedMs], from the frame clock), so the slide, the fade and
 * the shrink can never drift apart, whatever the frame rate or dropped frames.
 */
internal object SettingsFrames {
    /** Shared axis X between pages: the content slides [SLIDE_DP] over this, fast-out-slow-in. */
    const val SHARED_AXIS_MS = 300

    /**
     * The page being left fades out over the first 35% of [SHARED_AXIS_MS], linearly; the arriving
     * page fades in over the rest, linearly. Never both at once.
     */
    const val FADE_OUT_MS = 105
    const val SLIDE_DP = 30f

    /** Setup <-> settings: the arriving screen, opaque, fades in over the other in this time. */
    const val SCREEN_FADE_MS = 90

    const val GESTURE_SCALE = 0.9f
    const val GESTURE_CORNER_DP = 28f
    const val GESTURE_SHIFT_DP = 24f

    /** Predictive back's commit (and the back key): the shared axis mirrored, as long. */
    const val COMMIT_MS = SHARED_AXIS_MS

    /** When the system's progress never moves, the finger's travel over this (at most half the window) is the progress. */
    const val TOUCH_RANGE_DP = 240f

    /** The finger's travel that doesn't count yet (touch slop), so a resting finger shows nothing. */
    const val TOUCH_SLOP_DP = 8f

    /** Material's standard curve, for every slide and the shrink. */
    val FAST_OUT_SLOW_IN = CubicBezier(0.4f, 0f, 0.2f, 1f)

    /**
     * One page in one frame. [backgroundX], [scale] and [cornerDp] place the page (its opaque,
     * full-size background, clipped to the rounded corners); [contentX] is where its content is
     * drawn ([backgroundX] plus the shared-axis slide). [alpha] applies to background and content
     * together, as one layer: 0 draws nothing.
     */
    data class PageFrame(
        val backgroundX: Float,
        val contentX: Float,
        val scale: Float,
        val alpha: Float,
        val cornerDp: Float,
    ) {
        /** Where the content sits on its own background. */
        val slideX: Float get() = contentX - backgroundX
    }

    val STILL = PageFrame(0f, 0f, 1f, 1f, 0f)

    // ---- Clock -----------------------------------------------------------------------------------

    /**
     * Milliseconds into a timeline of [totalMs] that started at frame time [startNanos], at frame
     * time [frameNanos], with the system's animator duration scale [durationScale] (Developer
     * options / One UI's animation speed; 0 = animations off, which ends the timeline at once).
     */
    fun elapsedMs(startNanos: Long, frameNanos: Long, durationScale: Float, totalMs: Int): Float {
        if (durationScale <= 0f) return totalMs.toFloat()
        val ms = (frameNanos - startNanos) / 1_000_000f / durationScale
        return ms.coerceIn(0f, totalMs.toFloat())
    }

    // ---- Shared axis X ---------------------------------------------------------------------------

    /** The slide's fraction [ms] into a shared-axis switch (or a commit): 0 to 1, fast-out-slow-in. */
    fun slideFraction(ms: Float): Float = FAST_OUT_SLOW_IN.transform((ms / SHARED_AXIS_MS).coerceIn(0f, 1f))

    /** The page being left: 1 to 0 over [FADE_OUT_MS], linear. */
    fun outgoingAlpha(ms: Float): Float = 1f - (ms / FADE_OUT_MS).coerceIn(0f, 1f)

    /** The arriving page: 0 until [FADE_OUT_MS], then up to 1 at [SHARED_AXIS_MS], linear. */
    fun incomingAlpha(ms: Float): Float =
        ((ms - FADE_OUT_MS) / (SHARED_AXIS_MS - FADE_OUT_MS)).coerceIn(0f, 1f)

    /** The page being left is drawn until its alpha reaches 0 (and not after: it would draw nothing). */
    fun outgoingDrawn(ms: Float): Boolean = ms < FADE_OUT_MS

    /**
     * The page being left, [ms] into the switch: full size, its content moving [slidePx] away
     * against [sign] (+1 forward in left-to-right, -1 back or RTL) while it fades out. [startAlpha]
     * is how opaque it was when the switch began (below 1 only when a page change interrupts one).
     */
    fun outgoing(ms: Float, sign: Float, slidePx: Float, startAlpha: Float = 1f): PageFrame =
        PageFrame(0f, -sign * slidePx * slideFraction(ms) + 0f, 1f, startAlpha.coerceIn(0f, 1f) * outgoingAlpha(ms), 0f)

    /**
     * The open page: arriving in the shared-axis switch ([ms], [sign], [slidePx]; [ms] at or past
     * [SHARED_AXIS_MS] once it has arrived) and following the predictive back gesture ([progress]
     * 0..1, [toward] +1 when the swipe started at the left edge, [shiftPx] = 24 dp): the gesture
     * moves, shrinks and rounds the whole page; the switch slides only its content.
     */
    fun current(
        ms: Float,
        sign: Float,
        slidePx: Float,
        progress: Float = 0f,
        toward: Float = 1f,
        shiftPx: Float = 0f,
    ): PageFrame {
        val p = progress.coerceIn(0f, 1f)
        // (+ 0f: a still page is at 0, not -0, so frames compare equal.)
        val gestureX = toward * shiftPx * p + 0f
        return PageFrame(
            backgroundX = gestureX,
            contentX = gestureX + sign * slidePx * (1f - slideFraction(ms)) + 0f,
            scale = scale(p),
            alpha = incomingAlpha(ms),
            cornerDp = cornerDp(p),
        )
    }

    /** The open page's scale with the gesture: 1 down to 90%. */
    fun scale(progress: Float): Float = 1f - (1f - GESTURE_SCALE) * progress.coerceIn(0f, 1f)

    /** The open page's corner radius in dp with the gesture: 0 to 28. */
    fun cornerDp(progress: Float): Float = GESTURE_CORNER_DP * progress.coerceIn(0f, 1f)

    // ---- Predictive back: commit (also the back key, and a gesture without progress) -------------

    /** The gesture's progress [ms] into the commit, from [from] (where the finger left it) to 1 over [FADE_OUT_MS]. */
    fun commitProgress(ms: Float, from: Float): Float {
        val start = from.coerceIn(0f, 1f)
        val f = FAST_OUT_SLOW_IN.transform((ms / FADE_OUT_MS).coerceIn(0f, 1f))
        return start + (1f - start) * f
    }

    /**
     * The open page [ms] into the commit, released at progress [from]: it carries on shrinking to
     * 90% (corners to 28 dp, 24 dp toward the swipe edge) while it fades out over [FADE_OUT_MS], and
     * slides on [slidePx] in the same direction over [COMMIT_MS] like a page left in the shared
     * axis. With [from] = 0 (the back key, or a gesture whose progress never reached the app) this
     * is the whole played shrink, one continuous motion from the still page.
     */
    fun committing(ms: Float, from: Float, toward: Float, shiftPx: Float, slidePx: Float, startAlpha: Float = 1f): PageFrame {
        val p = commitProgress(ms, from)
        val x = toward * (shiftPx * p + slidePx * slideFraction(ms)) + 0f
        return PageFrame(x, x, scale(p), startAlpha.coerceIn(0f, 1f) * outgoingAlpha(ms), cornerDp(p))
    }

    /** The open page is drawn in the commit until it has faded out. */
    fun committingDrawn(ms: Float): Boolean = ms < FADE_OUT_MS

    /**
     * The page back returns to. While the gesture runs ([commitMs] null) it is composed, still and
     * full size, but not drawn (alpha 0): around the shrinking page there is only the page colour,
     * never a second page's text. [commitMs] into the commit it arrives as in the shared axis going
     * back: once the open page has faded out it fades in, its content sliding in from [slidePx]
     * on the side away from [toward]. At the end it is the still page, so the pop changes nothing.
     */
    fun behind(commitMs: Float?, toward: Float, slidePx: Float): PageFrame {
        if (commitMs == null) return HIDDEN
        return PageFrame(0f, -toward * slidePx * (1f - slideFraction(commitMs)) + 0f, 1f, incomingAlpha(commitMs), 0f)
    }

    /** A page that is composed but draws nothing. */
    val HIDDEN = PageFrame(0f, 0f, 1f, 0f, 0f)

    /** A CSS-style cubic Bézier easing from (0, 0) to (1, 1), the same curves as Compose's. */
    class CubicBezier(private val x1: Float, private val y1: Float, private val x2: Float, private val y2: Float) {
        private fun coord(a: Float, b: Float, t: Float): Float {
            val u = 1f - t
            return 3f * u * u * t * a + 3f * u * t * t * b + t * t * t
        }

        fun transform(fraction: Float): Float {
            if (fraction <= 0f) return 0f
            if (fraction >= 1f) return 1f
            var lo = 0f
            var hi = 1f
            var t = fraction
            repeat(40) {
                val x = coord(x1, x2, t)
                if (abs(x - fraction) < 1e-6f) return coord(y1, y2, t)
                if (x < fraction) lo = t else hi = t
                t = (lo + hi) / 2f
            }
            return coord(y1, y2, t)
        }
    }
}
