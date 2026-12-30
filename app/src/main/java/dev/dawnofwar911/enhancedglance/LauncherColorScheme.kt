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

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import dev.dawnofwar911.core.protocol.LauncherColors
import dev.dawnofwar911.core.protocol.Packages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/**
 * Origami's published colours (origami-core LauncherColors) and whether Origami is the default home
 * app. Re-checked whenever an activity of this app resumes and when Origami broadcasts
 * COLORS_CHANGED ([install] from the Application), via [ticks].
 */
internal object LauncherColorsReader {
    private val _ticks = MutableStateFlow(0)

    /** Bumped on every resume and colour-change broadcast; the theme re-checks on each. */
    val ticks: StateFlow<Int> get() = _ticks

    @Volatile var lastHome = false
        private set

    @Volatile var lastScheme: LauncherScheme? = null
        private set

    fun poke() {
        _ticks.value++
    }

    /** Call once from Application.onCreate. */
    fun install(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) = poke()
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        runCatching {
            ContextCompat.registerReceiver(
                app,
                object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) = poke()
                },
                IntentFilter(LauncherColors.ACTION_COLORS_CHANGED),
                ContextCompat.RECEIVER_EXPORTED,
            )
        }
    }

    /** Whether Origami is the default home app right now. */
    fun origamiIsHome(context: Context): Boolean {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val pkg = runCatching {
            context.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        }.getOrNull()
        return (pkg == Packages.ORIGAMI).also { lastHome = it }
    }

    /** Origami's scheme, or null when it doesn't publish one (older Origami) or answers with another version. */
    fun read(context: Context): LauncherScheme? {
        val scheme = try {
            val bundle = context.contentResolver.call(
                Uri.parse("content://${LauncherColors.AUTHORITY}"),
                LauncherColors.METHOD_GET_SCHEME,
                null,
                null,
            )
            @Suppress("DEPRECATION")
            bundle?.let { b -> decodeLauncherScheme { key -> b.get(key) } }
        } catch (e: Exception) {
            null
        }
        lastScheme = scheme
        return scheme
    }
}

/** The colour decision and the launcher's scheme behind it. */
internal data class ColourState(val choice: ColourChoice, val scheme: LauncherScheme?)

/**
 * The colour decision for the stored [pref], re-checked on every resume / colour broadcast. Starts
 * from the last check so a screen opening again doesn't flash System first.
 */
@Composable
internal fun rememberColourState(pref: String): ColourState {
    val app = LocalContext.current.applicationContext
    val tick by LauncherColorsReader.ticks.collectAsState()
    var state by remember {
        val scheme = LauncherColorsReader.lastScheme
        mutableStateOf(ColourState(colourChoice(pref, LauncherColorsReader.lastHome, scheme), scheme))
    }
    LaunchedEffect(pref, tick) {
        state = withContext(Dispatchers.IO) {
            val home = LauncherColorsReader.origamiIsHome(app)
            val scheme = if (home && pref == ColourSource.LAUNCHER) LauncherColorsReader.read(app) else null
            ColourState(colourChoice(pref, home, scheme), scheme)
        }
    }
    return state
}

/**
 * The scheme this app draws with: the launcher's when "Use launcher's colours" is on, Origami is home
 * and publishes one, otherwise System ([rememberSystemColorScheme], the default).
 */
@Composable
internal fun rememberAppColorScheme(dark: Boolean, pref: String): ColorScheme {
    val system = rememberSystemColorScheme(dark)
    val state = rememberColourState(pref)
    val scheme = state.scheme
    return if (state.choice == ColourChoice.LAUNCHER && scheme != null) {
        remember(scheme, dark) { scheme.roles(dark).toColorScheme(dark) }
    } else {
        system
    }
}

/** The published roles over Material 3's baseline (roles the launcher leaves out keep the baseline). */
internal fun Map<String, Int>.toColorScheme(dark: Boolean): ColorScheme {
    val base = if (dark) darkColorScheme() else lightColorScheme()
    fun c(role: String, fallback: Color) = this[role]?.let { Color(it) } ?: fallback
    return base.copy(
        primary = c("primary", base.primary),
        onPrimary = c("onPrimary", base.onPrimary),
        primaryContainer = c("primaryContainer", base.primaryContainer),
        onPrimaryContainer = c("onPrimaryContainer", base.onPrimaryContainer),
        inversePrimary = c("inversePrimary", base.inversePrimary),
        secondary = c("secondary", base.secondary),
        onSecondary = c("onSecondary", base.onSecondary),
        secondaryContainer = c("secondaryContainer", base.secondaryContainer),
        onSecondaryContainer = c("onSecondaryContainer", base.onSecondaryContainer),
        tertiary = c("tertiary", base.tertiary),
        onTertiary = c("onTertiary", base.onTertiary),
        tertiaryContainer = c("tertiaryContainer", base.tertiaryContainer),
        onTertiaryContainer = c("onTertiaryContainer", base.onTertiaryContainer),
        background = c("background", base.background),
        onBackground = c("onBackground", base.onBackground),
        surface = c("surface", base.surface),
        onSurface = c("onSurface", base.onSurface),
        surfaceVariant = c("surfaceVariant", base.surfaceVariant),
        onSurfaceVariant = c("onSurfaceVariant", base.onSurfaceVariant),
        surfaceTint = c("surfaceTint", base.surfaceTint),
        inverseSurface = c("inverseSurface", base.inverseSurface),
        inverseOnSurface = c("inverseOnSurface", base.inverseOnSurface),
        outline = c("outline", base.outline),
        outlineVariant = c("outlineVariant", base.outlineVariant),
        scrim = c("scrim", base.scrim),
        surfaceBright = c("surfaceBright", base.surfaceBright),
        surfaceDim = c("surfaceDim", base.surfaceDim),
        surfaceContainer = c("surfaceContainer", base.surfaceContainer),
        surfaceContainerHigh = c("surfaceContainerHigh", base.surfaceContainerHigh),
        surfaceContainerHighest = c("surfaceContainerHighest", base.surfaceContainerHighest),
        surfaceContainerLow = c("surfaceContainerLow", base.surfaceContainerLow),
        surfaceContainerLowest = c("surfaceContainerLowest", base.surfaceContainerLowest),
    )
}
