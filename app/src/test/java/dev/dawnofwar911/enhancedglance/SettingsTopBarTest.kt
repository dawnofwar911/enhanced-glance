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

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

/** The settings top bar keeps the page's colour when content scrolls under it. */
class SettingsTopBarTest {

    @Test
    fun scrolledBarKeepsThePageColour() {
        // Each row: a scheme whose container roles differ from its background.
        // 2 Jan 2027 screenshot (unfolded Fold, Cards scrolled): the right pane's bar went
        // surfaceContainerHigh while the left pane's stayed the background.
        val schemes = listOf(
            darkColorScheme(),
            lightColorScheme(),
            darkColorScheme(
                background = Color(0xFF17120C),
                surface = Color(0xFF17120C),
                surfaceContainer = Color(0xFF231E1B),
                surfaceContainerHigh = Color(0xFF2E2925),
                surfaceContainerHighest = Color(0xFF393430),
            ),
        )
        for (scheme in schemes) {
            assertEquals(scheme.background, SettingsTopBar.color(scheme, scrolled = false))
            assertEquals(scheme.background, SettingsTopBar.color(scheme, scrolled = true))
        }
    }
}
