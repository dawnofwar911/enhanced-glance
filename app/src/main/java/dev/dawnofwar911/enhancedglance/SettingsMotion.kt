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

import androidx.compose.animation.core.Easing
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The settings' motion spec in Compose units, shared with Enhanced Feed (docs/SETTINGS.md,
 * "Motion"). The numbers and curves themselves, and how each page is drawn in every frame, are
 * [SettingsFrames] (pure, stepped through frame by frame in SettingsFramesTest); this only turns
 * them into Dp, Compose easings and animation specs.
 */
internal object SettingsMotion {
    const val DURATION_MS = SettingsFrames.SHARED_AXIS_MS
    const val FADE_IN_MS = SettingsFrames.FADE_IN_MS
    val SLIDE: Dp = SettingsFrames.SLIDE_DP.dp

    const val GESTURE_SCALE = SettingsFrames.GESTURE_SCALE
    const val GESTURE_CORNER_DP = SettingsFrames.GESTURE_CORNER_DP
    val GESTURE_SHIFT: Dp = SettingsFrames.GESTURE_SHIFT_DP.dp

    const val COMMIT_MS = SettingsFrames.COMMIT_MS
    const val FALLBACK_SHRINK_MS = SettingsFrames.FALLBACK_SHRINK_MS

    /** When the system's progress stays at 0, the finger's travel over this distance (at most half the window) is the progress. */
    val TOUCH_RANGE: Dp = SettingsFrames.TOUCH_RANGE_DP.dp
    val COMMIT_SHIFT: Dp = SettingsFrames.COMMIT_SHIFT_DP.dp

    /** Material's emphasized-accelerate curve, for the commit exit (the same curve as [SettingsFrames]). */
    val EMPHASIZED_ACCELERATE: Easing = Easing { SettingsFrames.EMPHASIZED_ACCELERATE.transform(it) }

    /** The open page's scale: 1 down to 90% with the gesture's [progress], kept through the commit [exit]. */
    @Suppress("UNUSED_PARAMETER")
    fun scale(progress: Float, exit: Float): Float = SettingsFrames.scale(progress)

    /** The open page's corner radius in dp: 0 to 28 with the gesture, kept through the exit. */
    @Suppress("UNUSED_PARAMETER")
    fun cornerDp(progress: Float, exit: Float): Float = SettingsFrames.cornerDp(progress)

    fun corner(progress: Float, exit: Float): Dp = cornerDp(progress, exit).dp
}
