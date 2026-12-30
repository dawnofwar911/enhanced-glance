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

package dev.dawnofwar911.enhancedglance

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import kotlin.math.pow
import kotlin.math.roundToInt

/*
 * Origami's colours, exactly: its default accent ("System") with its default style (Tonal spot)
 * reads the system's Monet tonal palettes, the android:color/system_{accent1,accent2,accent3,
 * neutral1,neutral2}_{0..1000} resources (lawnchair/theme/color/SystemColorScheme.kt), and maps
 * them onto Material roles itself (lawnchair/theme/ComposeColorScheme.kt toComposeColorScheme).
 *
 * androidx's dynamicDark/LightColorScheme does NOT do that on API 34+: it reads the newer role
 * resources (android:color/system_primary_dark, system_surface_container_dark, ...), which One UI
 * can fill from a different source than the palettes (on a Fold with different cover and inner
 * wallpapers they come out grey while the palettes follow the cover wallpaper). Reading the
 * palettes and mapping them like Origami gives the same scheme as Origami's settings and feed.
 *
 * The palettes are read through the Context the UI is drawn in (an Activity's or the overlay
 * window's), and read again whenever its Configuration changes (fold/unfold, display move,
 * theme or wallpaper change), so the scheme follows the screen the app is on.
 */

/** The five system tonal palettes, each shade (0, 10, 50, 100 ... 1000) to an ARGB colour. */
internal data class SystemPalettes(
    val accent1: Map<Int, Int>,
    val accent2: Map<Int, Int>,
    val accent3: Map<Int, Int>,
    val neutral1: Map<Int, Int>,
    val neutral2: Map<Int, Int>,
) {
    companion object {
        /** The palette names, as in android:color/system_<name>_<shade>. */
        val NAMES = listOf("accent1", "accent2", "accent3", "neutral1", "neutral2")

        /** The shades each system palette defines. */
        val SHADES = listOf(0, 10, 50, 100, 200, 300, 400, 500, 600, 700, 800, 900, 1000)

        /** The resource name of one shade of one palette. */
        fun resourceName(palette: String, shade: Int) = "system_${palette}_$shade"

        /** Origami's tone to shade: tone 80 is shade 200, tone 40 is shade 600. */
        fun shadeForTone(tone: Int) = 1000 - 10 * tone

        /** Builds the palettes from a lookup; null when any shade is missing. */
        fun from(lookup: (palette: String, shade: Int) -> Int?): SystemPalettes? {
            val maps = NAMES.map { name ->
                SHADES.associateWith { shade -> lookup(name, shade) ?: return null }
            }
            return SystemPalettes(maps[0], maps[1], maps[2], maps[3], maps[4])
        }
    }
}

private fun Map<Int, Int>.tone(tone: Int): Color =
    Color(getValue(SystemPalettes.shadeForTone(tone)))

/**
 * Origami's toComposeColorScheme: the same tone for every role, the surfaces from neutral tone 40
 * re-lit to their L*. Pure, so the JVM tests check it.
 */
internal fun SystemPalettes.toColorScheme(isDark: Boolean): ColorScheme {
    fun primary(t: Int) = accent1.tone(t)
    fun secondary(t: Int) = accent2.tone(t)
    fun tertiary(t: Int) = accent3.tone(t)
    fun neutral(t: Int) = neutral1.tone(t)
    fun neutralVariant(t: Int) = neutral2.tone(t)

    val n40 = neutral(40)
    val neutral4 = n40.setLuminance(4f)
    val neutral6 = n40.setLuminance(6f)
    val neutral12 = n40.setLuminance(12f)
    val neutral17 = n40.setLuminance(17f)
    val neutral22 = n40.setLuminance(22f)
    val neutral24 = n40.setLuminance(24f)
    val neutral87 = n40.setLuminance(87f)
    val neutral92 = n40.setLuminance(92f)
    val neutral94 = n40.setLuminance(94f)
    val neutral96 = n40.setLuminance(96f)
    val neutral98 = n40.setLuminance(98f)

    return if (isDark) {
        darkColorScheme(
            primary = primary(80),
            onPrimary = primary(20),
            primaryContainer = primary(30),
            onPrimaryContainer = primary(90),
            inversePrimary = primary(40),
            secondary = secondary(80),
            onSecondary = secondary(20),
            secondaryContainer = secondary(30),
            onSecondaryContainer = secondary(90),
            tertiary = tertiary(80),
            onTertiary = tertiary(20),
            background = neutral6,
            onBackground = neutral(90),
            surface = neutral6,
            onSurface = neutral(90),
            surfaceVariant = neutralVariant(30),
            onSurfaceVariant = neutralVariant(80),
            inverseSurface = neutral(90),
            inverseOnSurface = neutral(20),
            outline = neutralVariant(60),
            outlineVariant = neutralVariant(30),
            scrim = neutral(0),
            surfaceBright = neutral24,
            surfaceDim = neutral6,
            surfaceContainerHighest = neutral22,
            surfaceContainerHigh = neutral17,
            surfaceContainer = neutral12,
            surfaceContainerLow = neutralVariant(10),
            surfaceContainerLowest = neutral4,
            surfaceTint = primary(80),
        )
    } else {
        lightColorScheme(
            primary = primary(40),
            onPrimary = primary(100),
            primaryContainer = primary(90),
            onPrimaryContainer = primary(10),
            inversePrimary = primary(80),
            secondary = secondary(40),
            onSecondary = secondary(100),
            secondaryContainer = secondary(90),
            onSecondaryContainer = secondary(10),
            tertiary = tertiary(40),
            onTertiary = tertiary(100),
            tertiaryContainer = tertiary(90),
            onTertiaryContainer = tertiary(10),
            background = neutral94,
            onBackground = neutralVariant(10),
            surface = neutral94,
            onSurface = neutralVariant(10),
            surfaceVariant = neutralVariant(90),
            onSurfaceVariant = neutralVariant(30),
            inverseSurface = neutral(20),
            inverseOnSurface = neutral(95),
            outline = neutralVariant(50),
            outlineVariant = neutralVariant(80),
            scrim = neutral(0),
            surfaceBright = neutral98,
            surfaceDim = neutral87,
            surfaceContainerHighest = neutral(90),
            surfaceContainerHigh = neutral92,
            surfaceContainer = neutral98,
            surfaceContainerLow = neutral96,
            surfaceContainerLowest = neutral(100),
            surfaceTint = primary(40),
        )
    }
}

/**
 * Origami's setLuminance (ComposeColorScheme.kt): this colour at L* [newLuminance] in CIELAB,
 * keeping a and b (chroma may drop); pure grey at the extremes.
 */
internal fun Color.setLuminance(newLuminance: Float): Color {
    if ((newLuminance < 0.0001) or (newLuminance > 99.9999)) {
        val y = 100 * labInvf((newLuminance + 16) / 116)
        val component = delinearized(y)
        return Color(component, component, component)
    }
    val lab = convert(ColorSpaces.CieLab)
    return Color(newLuminance, lab.component2(), lab.component3(), colorSpace = ColorSpaces.CieLab)
        .convert(ColorSpaces.Srgb)
}

private fun labInvf(ft: Float): Float {
    val e = 216f / 24389f
    val kappa = 24389f / 27f
    val ft3 = ft * ft * ft
    return if (ft3 > e) ft3 else (116 * ft - 16) / kappa
}

private fun delinearized(rgbComponent: Float): Int {
    val normalized = rgbComponent / 100
    val delinearized = if (normalized <= 0.0031308) {
        normalized * 12.92
    } else {
        1.055 * normalized.toDouble().pow(1.0 / 2.4) - 0.055
    }
    return (delinearized * 255.0).roundToInt().coerceIn(0, 255)
}

/** The system tonal palettes as [context]'s resources give them, or null when unavailable. */
@SuppressLint("DiscouragedApi")
internal fun readSystemPalettes(context: Context): SystemPalettes? = try {
    val res = context.resources
    SystemPalettes.from { palette, shade ->
        val id = res.getIdentifier(SystemPalettes.resourceName(palette, shade), "color", "android")
        if (id == 0) null else res.getColor(id, null)
    }
} catch (e: Exception) {
    Log.w("SystemColorScheme", "system palettes unavailable, using dynamic colours", e)
    null
}

/**
 * The colour scheme Origami would use here: the system palettes mapped like Origami, read from
 * the Context this composition draws in and recomputed when its Configuration changes. Falls back
 * to androidx's dynamic scheme when the palettes can't be read.
 */
@Composable
internal fun rememberSystemColorScheme(dark: Boolean): ColorScheme {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(context, configuration, dark) {
        readSystemPalettes(context)?.toColorScheme(dark)
            ?: if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    }
}
