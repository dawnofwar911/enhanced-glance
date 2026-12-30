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

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The settings' motion spec, shared with Enhanced Feed (docs/SETTINGS.md, "Motion spec"):
 * shared axis X between pages (300 ms, 30 dp, old page out in the first 90 ms), and predictive
 * back to the previous page drawn behind (the open page shrinks to 90%, corners to 28 dp, moves
 * 24 dp toward the swipe edge; a commit finishes over 300 ms with emphasized-accelerate easing).
 * The progress math is pure, so it is unit tested (SettingsMotionTest).
 */
internal object SettingsMotion {
    const val DURATION_MS = 300
    const val FADE_OUT_MS = 90
    val SLIDE: Dp = 30.dp

    const val GESTURE_SCALE = 0.9f
    const val GESTURE_CORNER_DP = 28f
    val GESTURE_SHIFT: Dp = 24.dp
    val GESTURE_ELEVATION: Dp = 6.dp

    /** Material's emphasized-accelerate curve, for the commit exit. */
    val EMPHASIZED_ACCELERATE = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    fun commitSpec(): AnimationSpec<Float> = tween(DURATION_MS, easing = EMPHASIZED_ACCELERATE)

    /**
     * The open page's scale: 1 down to 90% with the gesture's [progress], then from there to 90%
     * as the commit exit runs ([exit] 0 to 1).
     */
    fun scale(progress: Float, exit: Float): Float {
        val during = 1f - (1f - GESTURE_SCALE) * progress.coerceIn(0f, 1f)
        return lerp(during, GESTURE_SCALE, exit.coerceIn(0f, 1f))
    }

    /** The open page's corner radius in dp: 0 to 28 with the gesture, then to 28 as it exits. */
    fun cornerDp(progress: Float, exit: Float): Float =
        lerp(GESTURE_CORNER_DP * progress.coerceIn(0f, 1f), GESTURE_CORNER_DP, exit.coerceIn(0f, 1f))

    fun corner(progress: Float, exit: Float): Dp = cornerDp(progress, exit).dp

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
}
