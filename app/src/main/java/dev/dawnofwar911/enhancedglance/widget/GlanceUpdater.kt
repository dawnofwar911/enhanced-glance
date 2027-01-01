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
import android.util.SizeF
import androidx.core.os.BundleCompat
import dev.dawnofwar911.enhancedglance.launcher.LauncherFeed
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.smartspace.provider.SmartspaceProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import dev.dawnofwar911.enhancedglance.launcher.GlanceWideBundles

/** Enhanced Glance: one widget update: collect, rank, draw, and book the next redraw and refresh. */
object GlanceUpdater {
    private const val TAG = "GlanceUpdater"
    private val mutex = Mutex()

    /** Stack swipe: the last render sent to each widget ([GlanceRenderer.stackKey]); kept in memory only. */
    private val lastStack = HashMap<Int, String>()

    /**
     * Forget the last Stack render of [ids] (null: every widget), so the next update sends one:
     * the system asked for an update (a widget added or restored), a widget was resized or deleted.
     */
    fun forgetStack(ids: IntArray? = null) = synchronized(lastStack) {
        if (ids == null) lastStack.clear() else ids.forEach { lastStack.remove(it) }
    }

    /**
     * Draws every widget, and hands the same ranked cards to launcher mode (Smartspacer and the
     * native API), which keeps rendering even with no widget placed. A [scroll] (a page tap: a
     * dot, or the left / right third) redraws only the widget it is for, moved one card.
     */
    suspend fun update(
        context: Context,
        network: Boolean,
        scroll: GlanceRenderer.Scroll? = null,
        liveNetwork: Boolean = false,
    ) = mutex.withLock {
        val app = context.applicationContext
        val manager = AppWidgetManager.getInstance(app)
        val all = manager.getAppWidgetIds(ComponentName(app, GlanceWidgetProvider::class.java))
        val ids = if (scroll != null) all.filter { it == scroll.widgetId }.toIntArray() else all
        val launcher = scroll == null && LauncherFeed.isActive(app)
        if (ids.isEmpty() && !launcher) return@withLock
        try {
            val result = SmartspaceProvider.get(app).collect(network, liveNetwork = liveNetwork && scroll == null)
            val prefs = GlancePrefs.get(app).snapshot()
            if (scroll == null) LauncherFeed.publish(app, result.launcherTargets ?: result.targets, GlanceWideBundles.settingsOf(prefs))
            ids.forEach { id ->
                val sizes = sizesOf(manager, id)
                // Stack swipe: an unchanged render is not sent (a new StackView would end a swipe
                // and go back to the first card; GlanceRenderer.stackKey).
                val stackKey = if (scroll == null) GlanceRenderer.stackKey(app, result.targets, prefs, sizes) else null
                if (stackKey != null && synchronized(lastStack) { lastStack[id] } == stackKey) return@forEach
                synchronized(lastStack) { lastStack.remove(id) }
                try {
                    manager.updateAppWidget(id, GlanceRenderer.build(app, result.targets, prefs, id, sizes, scroll))
                    if (stackKey != null) synchronized(lastStack) { lastStack[id] = stackKey }
                } catch (e: RuntimeException) {
                    // Most likely too big (every size repeats every card); draw one size only (Stack
                    // swipe sizes its cards from it), or the two basic sizes when none is known.
                    Log.w(TAG, "Widget $id update failed with ${sizes.size} sizes, retrying with fewer", e)
                    manager.updateAppWidget(id, GlanceRenderer.build(app, result.targets, prefs, id, sizes.take(1), scroll))
                }
            }
            if (scroll == null) {
                // A Persian or Lunar date is plain text, redrawn when it changes.
                val now = System.currentTimeMillis()
                val dateChange = GlanceRenderer.nextDateChange(prefs, now)
                GlanceScheduler.scheduleRedraw(app, listOfNotNull(result.redrawAt, dateChange.takeIf { ids.isNotEmpty() }).minOrNull())
                GlanceScheduler.scheduleFetch(app, result.fetchAt)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Widget update failed", e)
        } finally {
            GlanceScheduler.ensureJobs(app)
        }
    }

    /**
     * The sizes the launcher shows this widget at (one per screen / orientation; a Fold has its
     * cover and inner screens), or portrait and landscape from the min/max options before that.
     */
    internal fun sizesOf(manager: AppWidgetManager, id: Int): List<SizeF> {
        val options = manager.getAppWidgetOptions(id) ?: return emptyList()
        val sizes = BundleCompat.getParcelableArrayList(options, AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
        if (!sizes.isNullOrEmpty()) return sizes
        val minW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
        val maxW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH)
        val minH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
        val maxH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
        return listOf(SizeF(minW.toFloat(), maxH.toFloat()), SizeF(maxW.toFloat(), minH.toFloat()))
            .filter { it.width > 0f && it.height > 0f }
    }
}
