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

import dev.dawnofwar911.enhancedglance.smartspace.model.fittableSubtitle
import android.content.Context
import androidx.datastore.preferences.core.Preferences
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget

/**
 * Fold Launcher: "Preview cards" in At a Glance settings. While on, At a Glance shows every
 * source's sample() card instead of the real ones, a new one in front every [FRAME_MS], each
 * marked "Sample" and untappable. Turns itself off after [DURATION_MS].
 *
 * A new source joins the preview by overriding SmartspaceDataSource.sample().
 *
 * Enhanced Glance: when the preview ends is a setting (so a widget redraw in any process sees it),
 * and the widget redraws at each frame instead of a Flow emitting them.
 */
object GlancePreview {
    const val FRAME_MS = 4_000L
    const val DURATION_MS = 2 * 60_000L

    /** Above everything real, onboarding (1000) included, so the preview always wins. */
    private const val FRONT_SCORE = 5_000f

    /** Epoch millis the preview ends at, or null when off. */
    fun endsAt(prefs: Preferences, now: Long): Long? = prefs[GlancePrefs.previewUntil].takeIf { it > now }

    suspend fun start(context: Context) {
        GlancePrefs.get(context).set(GlancePrefs.previewUntil, System.currentTimeMillis() + DURATION_MS)
    }

    suspend fun stop(context: Context) {
        GlancePrefs.get(context).set(GlancePrefs.previewUntil, 0L)
    }

    /** Frame n of the preview puts sample n in front, as Origami's frames() does. */
    fun frame(samples: List<SmartspaceTarget>, sampleLabel: String, endsAt: Long, now: Long): List<SmartspaceTarget> {
        val marked = samples.map { mark(it, sampleLabel) }
        if (marked.isEmpty()) return emptyList()
        val frame = ((now - (endsAt - DURATION_MS)) / FRAME_MS).toInt().coerceAtLeast(0)
        val front = frame % marked.size
        return marked.indices.map { i ->
            // Front first, then the rest in their usual order after it.
            val rank = (i - front + marked.size) % marked.size
            marked[i].copy(score = FRONT_SCORE - rank)
        }.sortedByDescending { it.score }
    }

    /**
     * The preview's cards for a launcher that draws them itself (Origami, Smartspacer): every
     * sample, marked as in [frame], in the samples' own fixed order whatever frame the widget is
     * on. A launcher pages the cards with its own pager (Origami doesn't rotate them), so
     * re-ordering them every [FRAME_MS] only made it rebuild every card and cross-fade, with an
     * empty Glance between two samples; now its cards change when the preview starts and ends
     * (and a sample's text in place, e.g. a clock).
     */
    fun forLauncher(samples: List<SmartspaceTarget>, sampleLabel: String): List<SmartspaceTarget> =
        samples.mapIndexed { i, t -> mark(t, sampleLabel).copy(score = FRONT_SCORE - i) }

    /** When the next frame starts. */
    fun nextFrameAt(endsAt: Long, now: Long): Long {
        val start = endsAt - DURATION_MS
        val next = start + ((now - start) / FRAME_MS + 1) * FRAME_MS
        return minOf(next, endsAt)
    }

    /** "Sample" goes in front of the subtitle; ids are kept apart from real cards; taps (buttons too) do nothing. */
    private fun mark(target: SmartspaceTarget, sampleLabel: String): SmartspaceTarget {
        val header = target.headerAction ?: return target.copy(id = "sample-${target.id}", bold = (target.bold ?: GlanceBold.Info()).copy(sample = sampleLabel))
        val subtitle = header.subtitle?.takeIf { it.isNotBlank() }?.let { "$sampleLabel · $it" } ?: sampleLabel
        return target.copy(
            id = "sample-${target.id}",
            headerAction = header.copy(
                id = "sample-${header.id}",
                subtitle = subtitle,
                // Enhanced Glance: "Sample" is a part too, never dropped, so the rest still fits.
                subtitleParts = header.fittableSubtitle?.let { listOf(GlanceSubtitle.Part(sampleLabel, priority = GlanceSubtitle.LEAD)) + it },
                intent = null,
                pendingIntent = null,
                onClick = null,
            ),
            baseAction = null,
            // Buttons still show, so a sample looks like the real card, but send nothing.
            glanceButtons = target.glanceButtons.map { it.copy(url = null, homeAssistant = null, cast = null, media = null, timer = null) },
            // Fold: the 2-row Glance shows "Sample" after the eyebrow instead of in the subtitle.
            bold = (target.bold ?: GlanceBold.Info()).copy(sample = sampleLabel),
        )
    }
}
