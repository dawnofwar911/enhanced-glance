/*
 * Copyright (c) 2024, Lawnchair
 * Copyright (c) 2026 dawnofwar911 (Origami / Enhanced Glance changes)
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

package dev.dawnofwar911.enhancedglance.smartspace.glance

/**
 * Fold Launcher: when the next alarm earns a place on At a Glance.
 *
 * Pure logic (no Android types) so it can be unit tested.
 */
object GlanceAlarm {
    private const val HOUR = 60 * 60_000L

    /** Above charging (1), below now playing (2): only in front when nothing else is going on. */
    const val SCORE = 1.5f

    /** Any alarm this close is shown. */
    const val WITHIN_MS = 12 * HOUR

    /** From this hour, the next morning's alarm is shown too ("the evening before"). */
    const val EVENING_HOUR = 20

    /** How far ahead "the next morning" reaches from the evening (20:00 + 16 h = noon). */
    const val EVENING_REACH_MS = 16 * HOUR

    fun shouldShow(triggerTime: Long, now: Long, hourNow: Int): Boolean {
        val until = triggerTime - now
        if (until <= 0) return false
        return until <= WITHIN_MS || (hourNow >= EVENING_HOUR && until <= EVENING_REACH_MS)
    }
}
