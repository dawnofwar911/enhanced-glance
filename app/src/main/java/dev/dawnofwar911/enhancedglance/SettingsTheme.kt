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

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalTextApi::class)

package dev.dawnofwar911.enhancedglance

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.platform.LocalContext
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import kotlinx.coroutines.runBlocking
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * The settings' look, Origami's (lawnchair/ui/theme: Theme.kt, Shape.kt, Type.kt and
 * GoogleSansFlex.kt): Material 3 Expressive with the expressive motion scheme, the wallpaper's
 * dynamic colours, Origami's corner radii and Google Sans Flex (variable, SIL OFL 1.1) at each
 * role's optical size. Colours: System by default (the system palettes mapped like Origami,
 * SystemColorScheme.kt, not androidx's), or Origami's published scheme when "Use launcher's colours"
 * is on and Origami is home (LauncherColorScheme.kt).
 */

/** Origami's Shapes (lawnchair/ui/theme/Shape.kt). */
private val SettingsShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    largeIncreased = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
    extraLargeIncreased = RoundedCornerShape(32.dp),
    extraExtraLarge = RoundedCornerShape(48.dp),
)

/** One Google Sans Flex instance: weight and optical size as Origami's GoogleSansFlex sets them. */
private fun flex(weight: FontWeight, opticalSize: TextUnit) = FontFamily(
    Font(
        R.font.googlesansflex_variable,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(weight.weight),
            FontVariation.width(100f),
            FontVariation.grade(0),
            FontVariation.opticalSizing(opticalSize),
        ),
    ),
)

private val base = Typography()

/** Origami's Typography (Type.kt): emphasised display / headline / title, normal body and label. */
private val SettingsTypography = Typography(
    displayLarge = base.displayLarge.copy(fontFamily = flex(FontWeight.Medium, 57.sp)),
    displayMedium = base.displayMedium.copy(fontFamily = flex(FontWeight.Medium, 45.sp)),
    displaySmall = base.displaySmall.copy(fontFamily = flex(FontWeight.Medium, 36.sp)),
    headlineLarge = base.headlineLarge.copy(fontFamily = flex(FontWeight.Medium, 32.sp)),
    headlineMedium = base.headlineMedium.copy(fontFamily = flex(FontWeight.Medium, 28.sp)),
    headlineSmall = base.headlineSmall.copy(fontFamily = flex(FontWeight.Medium, 24.sp)),
    titleLarge = base.titleLarge.copy(fontFamily = flex(FontWeight.Medium, 22.sp)),
    titleMedium = base.titleMedium.copy(fontFamily = flex(FontWeight.Medium, 16.sp)),
    titleSmall = base.titleSmall.copy(fontFamily = flex(FontWeight.Medium, 14.sp)),
    bodyLarge = base.bodyLarge.copy(fontFamily = flex(FontWeight.Normal, 16.sp), letterSpacing = 0.sp),
    bodyMedium = base.bodyMedium.copy(fontFamily = flex(FontWeight.Normal, 14.sp), letterSpacing = 0.1.sp),
    bodySmall = base.bodySmall.copy(fontFamily = flex(FontWeight.Normal, 12.sp)),
    labelLarge = base.labelLarge.copy(fontFamily = flex(FontWeight.Medium, 14.sp)),
    labelMedium = base.labelMedium.copy(fontFamily = flex(FontWeight.Medium, 12.sp)),
    labelSmall = base.labelSmall.copy(fontFamily = flex(FontWeight.Medium, 11.sp)),
)

/** Origami's theme for the settings: Origami's system-palette colours, expressive motion, its shapes and type. */
@Composable
internal fun SettingsTheme(content: @Composable () -> Unit) {
    val scheme = rememberGlanceColorScheme(isSystemInDarkTheme())
    MaterialExpressiveTheme(
        colorScheme = scheme,
        typography = SettingsTypography,
        shapes = SettingsShapes,
        motionScheme = MotionScheme.expressive(),
        content = content,
    )
}

/** The stored colour setting (GlancePrefs.colourSource), read before the first frame. */
@Composable
internal fun rememberColourPref(): String {
    val context = LocalContext.current
    val prefs = remember { GlancePrefs.get(context) }
    val initial = remember { runBlocking { prefs.get(GlancePrefs.colourSource) } }
    val value by remember { prefs.flow(GlancePrefs.colourSource) }.collectAsState(initial = initial)
    return value
}

/** The app's colours: System, or the launcher's when chosen and Origami is home. */
@Composable
internal fun rememberGlanceColorScheme(dark: Boolean): ColorScheme =
    rememberAppColorScheme(dark, rememberColourPref())
