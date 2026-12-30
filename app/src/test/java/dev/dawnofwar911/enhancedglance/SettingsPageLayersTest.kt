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

import dev.dawnofwar911.enhancedglance.SettingsPageLayers.Layer
import dev.dawnofwar911.enhancedglance.SettingsPageLayers.Role
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which settings pages are drawn, and how, through predictive back and the shared-axis switch. */
class SettingsPageLayersTest {

    @Test
    fun noGesture_onlyTheOpenPage() {
        assertEquals(listOf(Layer("appearance", Role.CURRENT)), SettingsPageLayers.layers("appearance", null, null))
    }

    @Test
    fun gesture_drawsThePreviousPageUnderTheOpenOne() {
        assertEquals(
            listOf(Layer("home", Role.BEHIND), Layer("appearance", Role.CURRENT)),
            SettingsPageLayers.layers("appearance", behind = "home", outgoing = null),
        )
    }

    @Test
    fun commit_thePageBehindBecomesTheOpenPage_sameKeyNoFreshPage() {
        val during = SettingsPageLayers.layers("appearance", behind = "home", outgoing = null)
        // The committed pop: no shared-axis switch, nothing behind.
        val after = SettingsPageLayers.layers("home", behind = null, outgoing = null)
        assertEquals(listOf(Layer("home", Role.CURRENT)), after)
        // Every page on screen after the pop was already on screen (by key) before it, so none is
        // composed afresh and no frame shows an empty page.
        assertEquals(true, during.map { it.page }.containsAll(after.map { it.page }))
    }

    @Test
    fun sharedAxis_leavingPageUnderTheArrivingOne() {
        assertEquals(
            listOf(Layer("home", Role.OUTGOING), Layer("appearance", Role.CURRENT)),
            SettingsPageLayers.layers("appearance", behind = null, outgoing = "home"),
        )
    }

    @Test
    fun aPageIsNeverDrawnTwice() {
        assertEquals(listOf(Layer("home", Role.CURRENT)), SettingsPageLayers.layers("home", behind = "home", outgoing = "home"))
        assertEquals(
            listOf(Layer("home", Role.BEHIND), Layer("appearance", Role.CURRENT)),
            SettingsPageLayers.layers("appearance", behind = "home", outgoing = "home"),
        )
    }

    @Test
    fun sharedAxis_theLeavingPageStaysOpaqueUnderTheArrivingOne_noEmptyFrame() {
        // The old page is never faded out, the new one fades in over it in the first 150 ms: in
        // every frame at least one page is fully drawn (no dip to the bare background).
        for (ms in 0..300 step 10) {
            assertEquals(1f, SettingsPageLayers.outgoingAlpha(ms.toFloat()), 1e-4f)
        }
        assertEquals(0f, SettingsPageLayers.incomingFraction(0f, 150), 1e-4f)
        assertEquals(0.5f, SettingsPageLayers.incomingFraction(75f, 150), 1e-4f)
        assertEquals(1f, SettingsPageLayers.incomingFraction(150f, 150), 1e-4f)
        assertEquals(1f, SettingsPageLayers.incomingFraction(300f, 150), 1e-4f)
    }
}
