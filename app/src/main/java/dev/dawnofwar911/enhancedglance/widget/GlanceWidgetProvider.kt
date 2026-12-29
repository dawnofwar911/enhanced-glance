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
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import dev.dawnofwar911.enhancedglance.launcher.LauncherFeed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The home-screen widget. Every update (system update, resize, alarm, time/locale change, a
 * posted card) redraws from caches inside the broadcast; network refreshes run as jobs.
 */
class GlanceWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        // Anything but our own redraw sends the Stack swipe widget a fresh render (GlanceRenderer.stackKey).
        if (intent.action != ACTION_REDRAW && intent.action != ACTION_SCROLL) GlanceUpdater.forgetStack()
        when (intent.action) {
            AppWidgetManager.ACTION_APPWIDGET_UPDATE,
            AppWidgetManager.ACTION_APPWIDGET_OPTIONS_CHANGED,
            ACTION_REDRAW,
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_LOCALE_CHANGED,
            "android.app.action.NEXT_ALARM_CLOCK_CHANGED",
            -> redraw(context, network = false)
            AppWidgetManager.ACTION_APPWIDGET_ENABLED -> {
                GlanceScheduler.fetchNow(context)
                redraw(context, network = false)
            }
            // The last widget went; launcher mode may still want the cards kept fresh.
            AppWidgetManager.ACTION_APPWIDGET_DISABLED -> stopIfUnused(context)
            ACTION_SCROLL -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return
                val scroll = if (intent.hasExtra(EXTRA_PAGE)) {
                    GlanceRenderer.Scroll(id, page = intent.getIntExtra(EXTRA_PAGE, 0))
                } else {
                    GlanceRenderer.Scroll(id, delta = intent.getIntExtra(EXTRA_DELTA, 0))
                }
                redraw(context, network = false, scroll)
            }
            else -> super.onReceive(context, intent)
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        GlancePager.forget(context, appWidgetIds)
        GlanceUpdater.forgetStack(appWidgetIds)
    }

    private fun redraw(context: Context, network: Boolean, scroll: GlanceRenderer.Scroll? = null) {
        val pending = goAsync()
        scope.launch {
            try {
                withTimeoutOrNull(BROADCAST_BUDGET_MS) { GlanceUpdater.update(context, network, scroll) }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_REDRAW = "dev.dawnofwar911.enhancedglance.action.REDRAW"

        /** Move one widget's cards: to [EXTRA_PAGE] (a dot), or by [EXTRA_DELTA] (the left / right third). */
        const val ACTION_SCROLL = "dev.dawnofwar911.enhancedglance.action.SCROLL"
        const val EXTRA_PAGE = "page"
        const val EXTRA_DELTA = "delta"
        private const val BROADCAST_BUDGET_MS = 8_000L
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /** The last widget of either kind went: launcher mode may still want the cards kept fresh. */
        fun stopIfUnused(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val widgets = manager.getAppWidgetIds(android.content.ComponentName(context, GlanceWidgetProvider::class.java)).size +
                manager.getAppWidgetIds(android.content.ComponentName(context, GlanceSwipeWidgetProvider::class.java)).size
            if (widgets == 0 && !LauncherFeed.isActive(context)) GlanceScheduler.cancelAll(context)
        }

        /** Redraw every widget from what is cached now. */
        fun requestUpdate(context: Context) {
            context.sendBroadcast(Intent(context, GlanceWidgetProvider::class.java).setAction(ACTION_REDRAW))
        }

        /** Redraw now and refresh network sources as soon as there is a network. */
        fun requestRefresh(context: Context) {
            requestUpdate(context)
            GlanceScheduler.fetchNow(context)
        }
    }
}

