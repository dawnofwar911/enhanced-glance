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
 * The progress the settings' predictive back follows during one gesture (docs/SETTINGS.md,
 * "Motion spec"). Normally the system's own progress. Some One UI builds send the gesture's events
 * with progress stuck at 0 (and draw the system's back chevron), so the page never shrank; then the
 * finger's travel from where the gesture started, over [rangePx], is the progress instead. When
 * neither moves (or no events arrive at all), [tracked] stays false and the settings play the
 * shrink themselves on release. Pure, so it is unit tested (SettingsBackProgressTest); the same in
 * Enhanced Feed.
 */
internal class SettingsBackProgress(private val rangePx: Float) {
    private var systemProgress = false
    private var originX = Float.NaN
    private var furthest = 0f

    /** The progress to show, 0..1. */
    var value = 0f
        private set

    /** The gesture moved the page (system or finger progress): a release commits from there. */
    val tracked: Boolean get() = furthest >= TRACKED_MIN

    /** One progress event of the gesture; returns the progress to show. */
    fun onEvent(progress: Float, touchX: Float): Float {
        if (progress > SYSTEM_MIN) systemProgress = true
        if (originX.isNaN() && !touchX.isNaN()) originX = touchX
        value = when {
            systemProgress -> progress.coerceIn(0f, 1f)
            originX.isNaN() || touchX.isNaN() || rangePx <= 0f -> 0f
            else -> (abs(touchX - originX) / rangePx).coerceIn(0f, 1f)
        }
        if (value > furthest) furthest = value
        return value
    }

    companion object {
        /** Progress above this is the system's own (it starts at 0 on the first event). */
        const val SYSTEM_MIN = 0.001f

        /** Below this the page hardly moved: treated as a gesture without progress. */
        const val TRACKED_MIN = 0.02f
    }
}
