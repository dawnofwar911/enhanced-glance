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

import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceScores
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget

/**
 * Fold Launcher: orders At a Glance Pixel-style. The card that matters most sits in front,
 * and everything else stays one swipe away.
 *
 * Hysteresis keeps the current front card unless a challenger beats it by [margin],
 * so the front doesn't flicker between two similar-scoring cards.
 */
class GlanceRanker(
    private val margin: Float = 0.75f,
    // Enhanced Glance: the widget's process doesn't live between updates, so the front card's id
    // is handed in (and read back through [frontId]) to keep the hysteresis across renders.
    private var currentId: String? = null,
) {
    /** The card in front after the last [pick]. */
    val frontId: String? get() = currentId

    fun pick(targets: List<SmartspaceTarget>): List<SmartspaceTarget> {
        val best = targets.maxByOrNull { it.score }
        if (best == null) {
            currentId = null
            return emptyList()
        }
        val current = currentId?.let { id -> targets.firstOrNull { it.id == id } }
        // A timer, low battery or the torch takes over straight away; everything else waits out the margin.
        val urgent = best.featureType == SmartspaceTarget.FeatureType.FEATURE_TIMER ||
            best.score >= SmartspaceScores.SCORE_LOW_BATTERY
        val needed = if (urgent) 0f else margin
        val winner = if (current != null && best.score <= current.score + needed) current else best
        currentId = winner.id
        // BcSmartspaceView sorts by score, so lift the front card just above the rest.
        val front = if (winner.id == best.id) winner else winner.copy(score = best.score + FRONT_LIFT)
        return listOf(front) + targets.filter { it.id != winner.id }.sortedByDescending { it.score }
    }

    private companion object {
        const val FRONT_LIFT = 0.01f
    }
}
