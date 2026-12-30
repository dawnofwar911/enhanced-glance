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

import dev.dawnofwar911.core.protocol.LauncherColors

/*
 * The colour setting (docs/SETTINGS.md "Colours"): System (the default, the system tonal palettes
 * mapped like Origami, SystemColorScheme.kt) or "Use launcher's colours" (opt-in), which reads the
 * scheme Origami publishes (origami-core LauncherColors) and is offered only while Origami is the
 * default home app. Pure, so the JVM tests check it.
 */

/** Values of the colour source preference. */
internal object ColourSource {
    const val SYSTEM = "system"
    const val LAUNCHER = "launcher"
}

/** The launcher's published scheme: each role it sets to ARGB, per theme. */
internal data class LauncherScheme(
    val light: Map<String, Int>,
    val dark: Map<String, Int>,
    val updatedAt: Long,
    val source: String,
) {
    fun roles(dark: Boolean): Map<String, Int> = if (dark) this.dark else light
}

/**
 * Reads a [LauncherColors] payload through [get] (a Bundle's get); null when it is another contract
 * version or carries no colours, so the app stays on System.
 */
internal fun decodeLauncherScheme(get: (String) -> Any?): LauncherScheme? {
    if ((get(LauncherColors.KEY_VERSION) as? Number)?.toInt() != LauncherColors.VERSION) return null
    fun side(key: (String) -> String) = LauncherColors.ROLES.mapNotNull { role ->
        (get(key(role)) as? Int)?.let { role to it }
    }.toMap()
    val light = side(LauncherColors::lightKey)
    val dark = side(LauncherColors::darkKey)
    if (light.isEmpty() || dark.isEmpty()) return null
    return LauncherScheme(
        light = light,
        dark = dark,
        updatedAt = (get(LauncherColors.KEY_UPDATED_AT) as? Number)?.toLong() ?: 0L,
        source = get(LauncherColors.KEY_SOURCE) as? String ?: "",
    )
}

/** What the colour setting can show and what it resolves to right now. */
internal enum class ColourChoice {
    /** System colours; the setting is hidden (Origami isn't the home app). */
    SYSTEM_HIDDEN,

    /** System colours; the setting is shown (Origami is home) with System selected. */
    SYSTEM,

    /** Launcher's colours chosen and Origami is home, but it hasn't published a scheme (needs an update). */
    LAUNCHER_UNAVAILABLE,

    /** Launcher's colours in use. */
    LAUNCHER,
}

/**
 * The colour decision. The stored [pref] is kept as it is when Origami stops being home, so the
 * launcher's colours come back by themselves if it becomes home again.
 */
internal fun colourChoice(pref: String, origamiIsHome: Boolean, scheme: LauncherScheme?): ColourChoice = when {
    !origamiIsHome -> ColourChoice.SYSTEM_HIDDEN
    pref != ColourSource.LAUNCHER -> ColourChoice.SYSTEM
    scheme == null -> ColourChoice.LAUNCHER_UNAVAILABLE
    else -> ColourChoice.LAUNCHER
}
