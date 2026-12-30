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
 * A page is drawn as two parts ([PageFrame]): its opaque background, full screen (or full pane),
 * which moves only with the predictive back gesture, and its content, which also takes the
 * shared-axis slide. So a sliding page never uncovers anything: the strip its content leaves is
 * still its own background (the bug this replaced: page and background slid together, and the
 * 30 dp strip beside the arriving page showed the page being left, text and all, until the slide
 * ended).
 */
internal object SettingsFrames {
    /** Shared axis X between pages: the content slides [SLIDE_DP] over this. */
    const val SHARED_AXIS_MS = 300

    /**
     * The arriving page (background and content as one layer) fades in over the leaving one in
     * this time, linearly; after it the leaving page is not drawn at all.
     */
    const val FADE_IN_MS = 90
    const val SLIDE_DP = 30f

    const val GESTURE_SCALE = 0.9f
    const val GESTURE_CORNER_DP = 28f
    const val GESTURE_SHIFT_DP = 24f
    const val COMMIT_SHIFT_DP = 48f
    const val COMMIT_MS = 200

    /** A back with no gesture progress (the back key, or a gesture whose progress never moves). */
    const val FALLBACK_SHRINK_MS = 100

    /** When the system's progress stays at 0, the finger's travel over this (at most half the window) is the progress. */
    const val TOUCH_RANGE_DP = 240f

    /** Material's standard curve, for the slide and the played shrink. */
    val FAST_OUT_SLOW_IN = CubicBezier(0.4f, 0f, 0.2f, 1f)

    /** Material's emphasized-accelerate curve, for the commit exit. */
    val EMPHASIZED_ACCELERATE = CubicBezier(0.3f, 0f, 0.8f, 0.15f)

    /**
     * One page in one frame. [backgroundX] and [scale] place the page's opaque, full-size
     * background (and clip, with [cornerDp]); [contentX] is where its content is drawn (it equals
     * [backgroundX] plus the shared-axis slide). [alpha] applies to background and content
     * together, as one layer.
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

    /** The arriving page's alpha [ms] into the shared-axis switch: 0 to 1 over [FADE_IN_MS], linear. */
    fun incomingAlpha(ms: Float): Float = (ms / FADE_IN_MS).coerceIn(0f, 1f)

    /** The page being left is drawn only until the arriving page is opaque over it. */
    fun outgoingDrawn(ms: Float): Boolean = incomingAlpha(ms) < 1f

    private fun slideFraction(ms: Float): Float = FAST_OUT_SLOW_IN.transform((ms / SHARED_AXIS_MS).coerceIn(0f, 1f))

    /**
     * The page being left, [ms] into the switch: still on its full-screen background, opaque, its
     * content moving [slidePx] away against [sign] (+1 forward in left-to-right, -1 back or RTL).
     */
    fun outgoing(ms: Float, sign: Float, slidePx: Float): PageFrame =
        PageFrame(0f, -sign * slidePx * slideFraction(ms) + 0f, 1f, 1f, 0f)

    /**
     * The open page: arriving in the shared-axis switch ([ms], [sign], [slidePx]; [ms] at or past
     * [SHARED_AXIS_MS] once it has arrived) and following predictive back ([progress] 0..1 of the
     * gesture, [exit] 0..1 of the commit, [toward] +1 when the swipe started at the left edge,
     * [shiftPx] = 24 dp, [exitShiftPx] = 48 dp). Its background stays full size and in place except
     * for the gesture, which moves, shrinks and rounds the whole page.
     */
    fun current(
        ms: Float,
        sign: Float,
        slidePx: Float,
        progress: Float = 0f,
        exit: Float = 0f,
        toward: Float = 1f,
        shiftPx: Float = 0f,
        exitShiftPx: Float = 0f,
    ): PageFrame {
        val p = progress.coerceIn(0f, 1f)
        val e = exit.coerceIn(0f, 1f)
        // (+ 0f: a still page is at 0, not -0, so frames compare equal.)
        val gestureX = toward * (shiftPx * p + exitShiftPx * e) + 0f
        return PageFrame(
            backgroundX = gestureX,
            contentX = gestureX + sign * slidePx * (1f - slideFraction(ms)) + 0f,
            scale = scale(p),
            alpha = incomingAlpha(ms) * (1f - e),
            cornerDp = cornerDp(p),
        )
    }

    /** The page back returns to, drawn behind the open page while the gesture runs: still, full size, opaque. */
    fun behind(): PageFrame = STILL

    /** The open page's scale with the gesture: 1 down to 90%, kept through the commit. */
    fun scale(progress: Float): Float = 1f - (1f - GESTURE_SCALE) * progress.coerceIn(0f, 1f)

    /** The open page's corner radius in dp with the gesture: 0 to 28, kept through the commit. */
    fun cornerDp(progress: Float): Float = GESTURE_CORNER_DP * progress.coerceIn(0f, 1f)

    /** The commit's exit [ms] into it: 0 to 1 over [COMMIT_MS], emphasized-accelerate. */
    fun commitExit(ms: Float): Float = EMPHASIZED_ACCELERATE.transform((ms / COMMIT_MS).coerceIn(0f, 1f))

    /** A back without progress, played by the app: total length of [played]. */
    const val PLAYED_BACK_MS = FALLBACK_SHRINK_MS + COMMIT_MS

    /**
     * A back without progress, [ms] into it, starting from the gesture's [from] progress (usually
     * 0): the shrink to full progress over [FALLBACK_SHRINK_MS], then the commit. Returns
     * (progress, exit).
     */
    fun played(ms: Float, from: Float = 0f): Pair<Float, Float> {
        val start = from.coerceIn(0f, 1f)
        return if (ms < FALLBACK_SHRINK_MS) {
            val f = FAST_OUT_SLOW_IN.transform((ms / FALLBACK_SHRINK_MS).coerceIn(0f, 1f))
            (start + (1f - start) * f) to 0f
        } else {
            1f to commitExit(ms - FALLBACK_SHRINK_MS)
        }
    }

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
