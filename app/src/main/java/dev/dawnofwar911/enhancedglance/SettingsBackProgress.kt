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
 * "Motion"). Pure, so it is unit tested (SettingsBackProgressTest); the same in both apps.
 *
 * - The first event (the gesture's start) never moves the page: whatever progress or position it
 *   carries, the page is still. A Fold8 Ultra on One UI (build 140 recording) sent a first event
 *   with a small non-zero progress and 0 after it: the page jumped for one frame, and because that
 *   one value counted as "the system sends progress", the finger was never followed and the release
 *   committed without any shrink.
 * - The system's progress is followed once two events after the start carry it. If it then stays
 *   at 0 for [ZERO_STREAK] events in a row, the finger is followed again.
 * - Otherwise the finger's travel from where the gesture started, less [slopPx], over [rangePx].
 * - What is shown moves at most [MAX_STEP] per event, so a stray value can't jump the page.
 *
 * When nothing moves (or no events arrive: the back key), [tracked] stays false and the release
 * plays the whole shrink from the still page.
 */
internal class SettingsBackProgress(private val rangePx: Float, private val slopPx: Float = 0f) {
    private var events = 0
    private var systemEvents = 0
    private var zeroStreak = 0
    private var originX = Float.NaN
    private var furthest = 0f

    /** The system's progress is the one followed (else the finger's). */
    var followingSystem = false
        private set

    /** The progress to show, 0..1. */
    var value = 0f
        private set

    /** The gesture moved the page: a release commits from there. */
    val tracked: Boolean get() = furthest >= TRACKED_MIN

    /** One event of the gesture; returns the progress to show. */
    fun onEvent(progress: Float, touchX: Float): Float {
        events++
        if (originX.isNaN() && !touchX.isNaN()) originX = touchX
        if (events == 1) return value
        val p = if (progress.isNaN()) 0f else progress
        if (p > SYSTEM_MIN) {
            systemEvents++
            zeroStreak = 0
            if (systemEvents >= SYSTEM_EVENTS) followingSystem = true
        } else {
            zeroStreak++
            if (zeroStreak >= ZERO_STREAK) {
                followingSystem = false
                systemEvents = 0
            }
        }
        val target = when {
            followingSystem -> p.coerceIn(0f, 1f)
            originX.isNaN() || touchX.isNaN() || rangePx <= 0f -> 0f
            else -> ((abs(touchX - originX) - slopPx).coerceAtLeast(0f) / rangePx).coerceIn(0f, 1f)
        }
        value += (target - value).coerceIn(-MAX_STEP, MAX_STEP)
        if (value > furthest) furthest = value
        return value
    }

    companion object {
        /** Progress above this counts as the system's own. */
        const val SYSTEM_MIN = 0.001f

        /** Events after the start that must carry progress before it is followed. */
        const val SYSTEM_EVENTS = 2

        /** Events in a row at 0 after which the system's progress is no longer followed. */
        const val ZERO_STREAK = 3

        /** Below this the page hardly moved: treated as a gesture without progress. */
        const val TRACKED_MIN = 0.02f

        /** The most the shown progress moves per event. */
        const val MAX_STEP = 0.1f
    }
}
