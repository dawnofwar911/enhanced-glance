/*
 * Copyright (c) 2026 dawnofwar911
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

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SystemColorSchemeTest {
    /** A distinct, slightly tinted colour per palette and shade, darker as the shade rises. */
    private fun shade(palette: Int, shade: Int): Int {
        val v = 255 - shade * 255 / 1000
        val r = (v + palette).coerceIn(0, 255)
        val b = (v - palette * 2).coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (v shl 8) or b
    }

    private val palettes = SystemPalettes.from { name, s -> shade(SystemPalettes.NAMES.indexOf(name), s) }!!

    private fun lStar(c: Color) = c.convert(ColorSpaces.CieLab).component1()

    @Test
    fun tonesMapToOrigamisShades() {
        assertEquals(200, SystemPalettes.shadeForTone(80))
        assertEquals(600, SystemPalettes.shadeForTone(40))
        assertEquals(50, SystemPalettes.shadeForTone(95))
        assertEquals(0, SystemPalettes.shadeForTone(100))
        assertEquals(1000, SystemPalettes.shadeForTone(0))
        assertEquals("system_accent1_200", SystemPalettes.resourceName("accent1", 200))
    }

    @Test
    fun missingShadeMeansNoPalettes() {
        assertNull(SystemPalettes.from { name, s -> if (name == "neutral2" && s == 500) null else 0 })
        assertNotNull(SystemPalettes.from { _, _ -> 0 })
    }

    @Test
    fun darkSchemeUsesOrigamisTones() {
        val cs = palettes.toColorScheme(isDark = true)
        assertEquals(Color(palettes.accent1.getValue(200)), cs.primary)
        assertEquals(Color(palettes.accent1.getValue(800)), cs.onPrimary)
        assertEquals(Color(palettes.accent2.getValue(700)), cs.secondaryContainer)
        assertEquals(Color(palettes.neutral1.getValue(100)), cs.onSurface)
        assertEquals(Color(palettes.neutral2.getValue(900)), cs.surfaceContainerLow)
        assertEquals(6f, lStar(cs.surface), 1f)
        assertEquals(12f, lStar(cs.surfaceContainer), 1f)
        assertEquals(24f, lStar(cs.surfaceBright), 1f)
    }

    @Test
    fun lightSchemeUsesOrigamisTones() {
        val cs = palettes.toColorScheme(isDark = false)
        assertEquals(Color(palettes.accent1.getValue(600)), cs.primary)
        assertEquals(Color(palettes.accent3.getValue(100)), cs.tertiaryContainer)
        assertEquals(Color(palettes.neutral1.getValue(0)), cs.surfaceContainerLowest)
        assertEquals(94f, lStar(cs.surface), 1f)
        // Origami's preference groups are surfaceBright in light; its mapping makes that surfaceContainer too.
        assertEquals(cs.surfaceBright, cs.surfaceContainer)
    }

    @Test
    fun setLuminanceHitsItsTargetAndClampsTheExtremes() {
        val tinted = Color(0xFF7A7066.toInt())
        listOf(12f, 17f, 50f, 87f, 96f).forEach { assertEquals(it, lStar(tinted.setLuminance(it)), 1f) }
        assertEquals(Color.White, tinted.setLuminance(100f))
        assertEquals(Color.Black, tinted.setLuminance(0f))
    }
}
