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

import org.junit.Assert.assertEquals
import org.junit.Test

/** The predictive back progress math of the shared motion spec. */
class SettingsMotionTest {

    @Test
    fun gesture_shrinksToNinetyPercentWithRoundedCorners() {
        assertEquals(1f, SettingsMotion.scale(0f, 0f), 1e-4f)
        assertEquals(0.95f, SettingsMotion.scale(0.5f, 0f), 1e-4f)
        assertEquals(0.9f, SettingsMotion.scale(1f, 0f), 1e-4f)
        assertEquals(0f, SettingsMotion.cornerDp(0f, 0f), 1e-4f)
        assertEquals(14f, SettingsMotion.cornerDp(0.5f, 0f), 1e-4f)
        assertEquals(28f, SettingsMotion.cornerDp(1f, 0f), 1e-4f)
    }

    @Test
    fun commitExit_continuesFromWhereTheFingerLeftIt() {
        // Released at 40%: scale 0.96, then on to 0.9 as the exit runs
        assertEquals(0.96f, SettingsMotion.scale(0.4f, 0f), 1e-4f)
        assertEquals(0.93f, SettingsMotion.scale(0.4f, 0.5f), 1e-4f)
        assertEquals(0.9f, SettingsMotion.scale(0.4f, 1f), 1e-4f)
        assertEquals(28f, SettingsMotion.cornerDp(0.4f, 1f), 1e-4f)
    }

    @Test
    fun outOfRangeProgress_isClamped() {
        assertEquals(0.9f, SettingsMotion.scale(1.5f, 0f), 1e-4f)
        assertEquals(1f, SettingsMotion.scale(-1f, 0f), 1e-4f)
    }
}
