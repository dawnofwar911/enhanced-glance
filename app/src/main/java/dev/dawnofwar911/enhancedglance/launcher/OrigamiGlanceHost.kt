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

package dev.dawnofwar911.enhancedglance.launcher

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import dev.dawnofwar911.core.protocol.GlanceHost
import dev.dawnofwar911.core.protocol.Packages
import dev.dawnofwar911.enhancedglance.LauncherColorsReader
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.Executors

/**
 * "Hosted by Origami" (glance-wide v1, section 3): reads Origami's getHost
 * (content://dev.dawnofwar911.foldlauncher.glancehost) on every resume of this app's screens and on
 * Origami's GLANCE_HOST_CHANGED broadcast (also sent on Origami size / look changes since
 * glance-settings v1), and keeps the answer in [state]. The settings hide the
 * widget-only options while hosted ([GlanceHostRule]); stored preferences never change.
 */
object OrigamiGlanceHost {

    /**
     * [hostSettings] and [inner]: Origami's size and look and its last measured inner Glance
     * (glance-settings v1), only while hosted and only from an Origami that speaks it (null on an
     * older Origami: the settings keep glance-wide v1 behaviour). [origamiInstalled]: Origami is on
     * the phone, home or not (the one-line hint while not hosted).
     */
    data class State(
        val hosted: Boolean = false,
        val wideAllowed: Boolean = false,
        val hostSettings: GlanceSettingsRules.HostSettings? = null,
        val inner: GlanceSettingsRules.Measured? = null,
        val origamiInstalled: Boolean = false,
    )

    private val _state = MutableStateFlow(State())

    /** The last answer; starts not hosted until the first read. */
    val state: StateFlow<State> get() = _state

    @Volatile private var logged = false

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "OrigamiGlanceHost").apply { isDaemon = true } }

    /** Call once from Application.onCreate. */
    fun install(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) = refreshAsync(app)
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        runCatching {
            // Origami sends it to this package only (setPackage); it only makes us read getHost again.
            ContextCompat.registerReceiver(
                app,
                object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) = refreshAsync(context)
                },
                IntentFilter(GlanceHost.ACTION_HOST_CHANGED),
                ContextCompat.RECEIVER_EXPORTED,
            )
        }
        refreshAsync(app)
    }

    fun refreshAsync(context: Context) {
        val app = context.applicationContext
        worker.execute { refresh(app) }
    }

    /** Reads it now (not on the main thread: a provider call into Origami). */
    fun refresh(context: Context): State {
        val home = LauncherColorsReader.origamiIsHome(context)
        val reply = if (home) read(context) else null
        val hosted = GlanceHostRule.hosted(home, reply)
        val state = State(
            hosted = hosted,
            wideAllowed = GlanceHostRule.wideAllowed(home, reply),
            hostSettings = if (hosted) GlanceSettingsRules.hostSettings(reply) else null,
            inner = if (hosted) GlanceSettingsRules.measuredInner(reply) else null,
            origamiInstalled = home || installed(context),
        )
        val previous = _state.value
        _state.value = state
        if (!logged || previous.hosted != state.hosted || previous.wideAllowed != state.wideAllowed ||
            previous.hostSettings != state.hostSettings
        ) {
            logged = true
            val hs = state.hostSettings
            GlanceSettingsLog.hosted(
                hosted = state.hosted,
                plate = hs?.plate,
                plateFrosted = hs?.plateFrosted,
                backing = GlanceHostRule.backing(state.hosted, hs?.plate),
                detail = "home=$home wideAllowed=${state.wideAllowed} settingsV1=${hs != null}" +
                    (hs?.let { " rows=${it.rows} width=${it.width} placement=${it.placement}" } ?: ""),
            )
        }
        return state
    }

    private fun installed(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(Packages.ORIGAMI, 0)
        true
    }.getOrDefault(false)

    /** Origami's getHost reply as a map, or null when it doesn't answer (older Origami, not installed). */
    private fun read(context: Context): Map<String, Any?>? = try {
        context.contentResolver.call(Uri.parse("content://${GlanceHost.AUTHORITY}"), GlanceHost.METHOD_GET_HOST, null, null)
            ?.let { GlanceWideBundles.toMap(it) }
    } catch (e: Exception) {
        null
    }
}
