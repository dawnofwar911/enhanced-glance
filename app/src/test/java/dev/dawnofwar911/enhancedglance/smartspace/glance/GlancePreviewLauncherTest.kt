/*
 * Copyright (C) 2027 dawnofwar911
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

import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Preview cards for a launcher that draws the cards itself: one fixed order for the whole
 * preview, so the launcher never rebuilds every card (and shows an empty Glance) every frame.
 */
class GlancePreviewLauncherTest {

    private fun sample(id: String) = SmartspaceTarget(
        id = id,
        headerAction = SmartspaceAction(id = "$id-action", title = id),
        featureType = SmartspaceTarget.FeatureType.FEATURE_UNDEFINED,
    )

    private val samples = listOf(sample("a"), sample("b"), sample("c"))
    private val endsAt = 1_000_000L

    /** Frame n puts sample n in front, for the widget. */
    @Test fun widgetFramesRotate() {
        val start = endsAt - GlancePreview.DURATION_MS
        val first = GlancePreview.frame(samples, "Sample", endsAt, start).map { it.id }
        val second = GlancePreview.frame(samples, "Sample", endsAt, start + GlancePreview.FRAME_MS).map { it.id }
        assertEquals(listOf("sample-a", "sample-b", "sample-c"), first)
        assertEquals(listOf("sample-b", "sample-c", "sample-a"), second)
        assertNotEquals(first, second)
    }

    /** The launcher's cards are the same, in the same order by score, whatever the frame. */
    @Test fun launcherOrderIsFixed() {
        val cards = GlancePreview.forLauncher(samples, "Sample")
        assertEquals(listOf("sample-a", "sample-b", "sample-c"), cards.sortedByDescending { it.score }.map { it.id })
        assertEquals(cards.map { it.id }, GlancePreview.forLauncher(samples, "Sample").map { it.id })
        // Marked like the widget's: untappable, "Sample" in front of the subtitle.
        assertTrue(cards.all { it.headerAction?.subtitle.toString().startsWith("Sample") && it.baseAction == null })
    }
}
