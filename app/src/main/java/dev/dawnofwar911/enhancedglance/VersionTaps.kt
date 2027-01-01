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

/**
 * Taps on About & troubleshooting › Version, counted towards showing Developer options, the way
 * Android's build number works (and as in Enhanced Feed): [needed] taps, each within [gapMs] of the
 * one before (a slower tap starts the count again). Pure Kotlin, unit tested on the JVM (VersionTapsTest).
 */
internal class VersionTaps(private val needed: Int = DEFAULT_NEEDED, private val gapMs: Long = DEFAULT_GAP_MS) {
    private var count = 0
    private var lastAt = Long.MIN_VALUE

    /** Counts a tap at [now] (ms) and returns the taps still needed; 0 when this tap was the last. */
    fun tap(now: Long): Int {
        count = if (lastAt != Long.MIN_VALUE && now - lastAt in 0..gapMs) count + 1 else 1
        lastAt = now
        val left = (needed - count).coerceAtLeast(0)
        if (left == 0) count = 0
        return left
    }

    companion object {
        const val DEFAULT_NEEDED = 7
        const val DEFAULT_GAP_MS = 1_500L

        /** About how long a short Toast stays on screen. */
        const val MESSAGE_MS = 2_000L

        /** Whether [left] taps to go is worth a "n taps away" hint (the last few, as Android does). */
        fun hint(left: Int): Boolean = left in 1..3

        /**
         * Whether a tap after Developer options are shown says "already enabled": not while the last
         * message (shown at [lastMessageAt], or never: null) is still on screen, so fast taps after
         * unlocking don't stack messages behind it.
         */
        fun sayAlready(now: Long, lastMessageAt: Long?): Boolean =
            lastMessageAt == null || now - lastMessageAt !in 0..MESSAGE_MS
    }
}
