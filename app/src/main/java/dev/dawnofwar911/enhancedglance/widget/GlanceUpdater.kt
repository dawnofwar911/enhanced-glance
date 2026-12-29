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

package dev.dawnofwar911.enhancedglance.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.util.Log
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.smartspace.provider.SmartspaceProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Enhanced Glance: one widget update: collect, rank, draw, and book the next redraw and refresh. */
object GlanceUpdater {
    private const val TAG = "GlanceUpdater"
    private val mutex = Mutex()

    suspend fun update(context: Context, network: Boolean) = mutex.withLock {
        val app = context.applicationContext
        val manager = AppWidgetManager.getInstance(app)
        val ids = manager.getAppWidgetIds(ComponentName(app, GlanceWidgetProvider::class.java))
        if (ids.isEmpty()) return@withLock
        try {
            val result = SmartspaceProvider(app).collect(network)
            val prefs = GlancePrefs.get(app).snapshot()
            manager.updateAppWidget(ids, GlanceRenderer.build(app, result.targets, prefs))
            GlanceScheduler.scheduleRedraw(app, result.redrawAt)
            GlanceScheduler.scheduleFetch(app, result.fetchAt)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Widget update failed", e)
        } finally {
            GlanceScheduler.ensureJobs(app)
        }
    }
}
