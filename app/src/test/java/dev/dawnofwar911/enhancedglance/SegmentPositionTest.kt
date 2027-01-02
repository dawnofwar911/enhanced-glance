/*
 * Copyright (C) 2027 dawnofwar911
 *
 * The leading / middle / trailing mapping follows Origami's OrigamiSegmentedRow
 * (github.com/dawnofwar911/origami, OrigamiChoiceRows.kt, Apache License 2.0).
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

import dev.dawnofwar911.enhancedglance.SegmentPosition.LEADING
import dev.dawnofwar911.enhancedglance.SegmentPosition.MIDDLE
import dev.dawnofwar911.enhancedglance.SegmentPosition.TRAILING
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which connected-button shape each segment of a SegmentedPreference row takes (D1). */
class SegmentPositionTest {

    private fun row(count: Int) = (0 until count).map { segmentPosition(it, count) }

    @Test
    fun twoChoicesAreLeadingThenTrailing() {
        assertEquals(listOf(LEADING, TRAILING), row(2))
    }

    @Test
    fun threeChoicesHaveAMiddle() {
        assertEquals(listOf(LEADING, MIDDLE, TRAILING), row(3))
    }

    @Test
    fun aLoneChoiceIsLeading() {
        assertEquals(listOf(LEADING), row(1))
    }

    // 411 dp wide at 2.625x (a Fold's cover screen): 1079 px row, 16 dp padding each side.
    private fun fits(vararg labels: Int) = segmentsFit(labels.toList(), rowWidth = 1000, rowPadding = 84, gap = 5, buttonPadding = 105, check = 63)

    @Test
    fun shortLabelsFitOnTheirButtons() {
        // (1000 - 84 - 5) / 2 = 455 per button, 287 px for the label.
        assertEquals(true, fits(200, 287))
    }

    @Test
    fun anyLabelTooWideMakesItAListChoice() {
        assertEquals(false, fits(120, 288))
        assertEquals(false, fits(100, 100, 300))
    }

    @Test
    fun noLabelsFit() {
        assertEquals(true, segmentsFit(emptyList(), 0, 0, 0, 0, 0))
    }
}
