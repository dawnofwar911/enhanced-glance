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
 * 24 dp toward the swipe edge; a commit carries on 48 dp further and fades out over 200 ms with
 * emphasized-accelerate easing).
 * The progress math is pure, so it is unit tested (SettingsMotionTest).
 */
internal object SettingsMotion {
    const val DURATION_MS = 300
    const val FADE_OUT_MS = 90
    val SLIDE: Dp = 30.dp

    const val GESTURE_SCALE = 0.9f
    const val GESTURE_CORNER_DP = 28f
    val GESTURE_SHIFT: Dp = 24.dp

    const val COMMIT_MS = 200
    val COMMIT_SHIFT: Dp = 48.dp

    /** Material's emphasized-accelerate curve, for the commit exit. */
    val EMPHASIZED_ACCELERATE = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    fun commitSpec(): AnimationSpec<Float> = tween(COMMIT_MS, easing = EMPHASIZED_ACCELERATE)

    /**
     * The open page's scale: 1 down to 90% with the gesture's [progress]. The commit exit keeps the
     * scale the finger left it at ([exit] only moves and fades the page).
     */
    @Suppress("UNUSED_PARAMETER")
    fun scale(progress: Float, exit: Float): Float = 1f - (1f - GESTURE_SCALE) * progress.coerceIn(0f, 1f)

    /** The open page's corner radius in dp: 0 to 28 with the gesture, kept through the exit. */
    @Suppress("UNUSED_PARAMETER")
    fun cornerDp(progress: Float, exit: Float): Float = GESTURE_CORNER_DP * progress.coerceIn(0f, 1f)

    fun corner(progress: Float, exit: Float): Dp = cornerDp(progress, exit).dp
}
