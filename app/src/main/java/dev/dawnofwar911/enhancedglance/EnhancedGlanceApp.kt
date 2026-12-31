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

import dev.dawnofwar911.enhancedglance.update.UpdateCheckJob
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import dev.dawnofwar911.enhancedglance.smartspace.provider.SmartspaceProvider
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.units.GlanceUnits
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * While the process is alive (a job, a redraw, the settings screen), redraw on the
 * changes a manifest receiver can't get: plugging in or out and the battery running low.
 */
class EnhancedGlanceApp : Application() {
    override fun onCreate() {
        super.onCreate()
        LauncherColorsReader.install(this)
        // glance-wide v1: whether Origami draws the cards (the settings hide widget-only options then).
        dev.dawnofwar911.enhancedglance.launcher.OrigamiGlanceHost.install(this)
        // glance-settings v1: the schema's revision and the change broadcast to Origami.
        dev.dawnofwar911.enhancedglance.launcher.GlanceSettingsSync.install(this)
        // The weather and location lines of the debug report, read back from the last process.
        dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceWeatherLogStore.install(this)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_BATTERY_LOW)
            addAction(Intent.ACTION_BATTERY_OKAY)
        }
        registerReceiver(
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = GlanceWidgetProvider.requestUpdate(context)
            },
            filter,
            Context.RECEIVER_NOT_EXPORTED,
        )
        // Torch, media sessions and earbuds redraw the widget as they change while the process
        // lives (the notification listener keeps it alive when notification access is on).
        runCatching { SmartspaceProvider.get(this).startLive() }
        // The daily update check (Settings › About › Updates), on unless turned off.
        UpdateCheckJob.sync(this)
        // Units & formats follow the stored settings while the process lives (renders also update them).
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            runCatching { GlancePrefs.get(this@EnhancedGlanceApp).data.collect { GlanceUnits.update(it) } }
        }
    }
}
