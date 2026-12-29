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

/**
 * Enhanced Glance (swipe test): a second widget that draws the cards as a Remote Compose document
 * with host-side swipe paging ([GlanceSwipeRenderer]) where the device can play one, and as the
 * normal widget where it can't. Every redraw goes through [GlanceUpdater], which draws both kinds of
 * widget, so this provider only passes its own system broadcasts on.
 */
class GlanceSwipeWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            AppWidgetManager.ACTION_APPWIDGET_UPDATE,
            AppWidgetManager.ACTION_APPWIDGET_OPTIONS_CHANGED,
            -> GlanceWidgetProvider.requestUpdate(context)
            AppWidgetManager.ACTION_APPWIDGET_ENABLED -> GlanceWidgetProvider.requestRefresh(context)
            AppWidgetManager.ACTION_APPWIDGET_DISABLED -> GlanceWidgetProvider.stopIfUnused(context)
            else -> super.onReceive(context, intent)
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        GlancePager.forget(context, appWidgetIds)
    }
}
