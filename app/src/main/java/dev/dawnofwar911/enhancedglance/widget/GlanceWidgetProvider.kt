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

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.SizeF
import android.widget.RemoteViews
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.SettingsActivity
import dev.dawnofwar911.enhancedglance.engine.GlanceEngine

/**
 * The home-screen widget. Renders with responsive RemoteViews (Android 12+), so the launcher picks
 * the 1-row or the bold 2-row layout itself as the widget is resized; no options round-trip needed.
 */
class GlanceWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == "android.app.action.NEXT_ALARM_CLOCK_CHANGED") updateAll(context)
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { manager.updateAppWidget(it, build(context)) }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        manager.updateAppWidget(id, build(context))
    }

    companion object {
        /** Height (dp) from which the 2-row layout is used; matches the launcher's "Glance height". */
        private const val TWO_ROW_MIN_HEIGHT_DP = 90f

        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, GlanceWidgetProvider::class.java))
            if (ids.isNotEmpty()) ids.forEach { manager.updateAppWidget(it, build(context)) }
        }

        private fun build(context: Context): RemoteViews {
            val top = GlanceEngine(context).ranked().firstOrNull()
            val openSettings = PendingIntent.getActivity(
                context, 0, Intent(context, SettingsActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            fun layout(res: Int) = RemoteViews(context.packageName, res).apply {
                setTextViewText(R.id.glance_card, top?.title ?: "")
                setOnClickPendingIntent(R.id.glance_root, openSettings)
                top?.tapAction?.let { setOnClickPendingIntent(R.id.glance_card, it) }
            }
            return RemoteViews(
                mapOf(
                    SizeF(180f, 40f) to layout(R.layout.glance_one_row),
                    SizeF(180f, TWO_ROW_MIN_HEIGHT_DP) to layout(R.layout.glance_two_row),
                ),
            )
        }
    }
}
