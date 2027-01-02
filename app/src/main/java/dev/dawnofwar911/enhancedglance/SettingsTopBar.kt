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

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * The settings top bar's colour: the page's own background, scrolled or not, single pane or either
 * of the two panes on an expanded screen, status bar area included (the bar draws behind it).
 * Material's default turns a scrolled bar `surfaceContainer*`, so on the unfolded Fold the right
 * pane's header went lighter while the left pane's (which doesn't scroll) stayed the page colour.
 * (SettingsTopBarTest, docs/SETTINGS.md "One header everywhere")
 */
internal object SettingsTopBar {
    /** The bar's colour at the top of the page and once content scrolls under it: the same. */
    @Suppress("UNUSED_PARAMETER") // both states named so the rule reads at the call site and in the test
    fun color(scheme: ColorScheme, scrolled: Boolean): Color = scheme.background

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun colors(): TopAppBarColors {
        val scheme = MaterialTheme.colorScheme
        return TopAppBarDefaults.topAppBarColors(
            containerColor = color(scheme, scrolled = false),
            scrolledContainerColor = color(scheme, scrolled = true),
        )
    }
}
