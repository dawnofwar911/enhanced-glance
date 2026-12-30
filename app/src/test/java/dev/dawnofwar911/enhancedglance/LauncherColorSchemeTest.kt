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
import androidx.compose.ui.graphics.toArgb
import dev.dawnofwar911.core.protocol.LauncherColors
import org.junit.Assert.assertEquals
import org.junit.Test

/** The published roles land on the matching ColorScheme fields; unset roles keep the baseline. */
class LauncherColorSchemeTest {

    @Test fun everyPublishedRoleIsApplied() {
        val roles = LauncherColors.ROLES.withIndex().associate { (i, r) -> r to (0xFF000000L + i * 1000 + 1).toInt() }
        val cs = roles.toColorScheme(dark = true)
        assertEquals(roles["primary"], cs.primary.toArgb())
        assertEquals(roles["background"], cs.background.toArgb())
        assertEquals(roles["surface"], cs.surface.toArgb())
        assertEquals(roles["surfaceContainer"], cs.surfaceContainer.toArgb())
        assertEquals(roles["surfaceContainerHigh"], cs.surfaceContainerHigh.toArgb())
        assertEquals(roles["surfaceContainerHighest"], cs.surfaceContainerHighest.toArgb())
        assertEquals(roles["surfaceContainerLow"], cs.surfaceContainerLow.toArgb())
        assertEquals(roles["surfaceContainerLowest"], cs.surfaceContainerLowest.toArgb())
        assertEquals(roles["surfaceBright"], cs.surfaceBright.toArgb())
        assertEquals(roles["surfaceDim"], cs.surfaceDim.toArgb())
        assertEquals(roles["onSurfaceVariant"], cs.onSurfaceVariant.toArgb())
        assertEquals(roles["outlineVariant"], cs.outlineVariant.toArgb())
        assertEquals(roles["tertiaryContainer"], cs.tertiaryContainer.toArgb())
        assertEquals(roles["scrim"], cs.scrim.toArgb())
    }

    @Test fun unsetRolesKeepMaterialBaseline() {
        val cs = mapOf("primary" to Color(0xFFB7C4F9).toArgb()).toColorScheme(dark = false)
        assertEquals(0xFFB7C4F9.toInt(), cs.primary.toArgb())
        assertEquals(lightColorScheme().surface, cs.surface)
        val dark = emptyMap<String, Int>().toColorScheme(dark = true)
        assertEquals(darkColorScheme().surfaceContainer, dark.surfaceContainer)
    }
}
