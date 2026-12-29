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

import android.app.Activity
import android.app.ActivityOptions
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.core.content.IntentCompat

/**
 * Enhanced Glance: taps on the swipeable widget's cards. Items of a widget's list can't carry
 * their own PendingIntents, only fill-ins for one template, so every tap in the list lands here
 * (no UI) and is passed on: the card's own action, the calendar, or a jump to a page (a pip).
 * An activity rather than a broadcast, so the card's action can still open an app.
 */
class GlanceClickActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            handle(intent)
        } catch (e: Exception) {
            Log.w(TAG, "Glance tap failed", e)
        }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    private fun handle(intent: Intent) {
        val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (intent.hasExtra(GlanceWidgetProvider.EXTRA_PAGE)) {
            sendBroadcast(
                Intent(this, GlanceWidgetProvider::class.java)
                    .setAction(GlanceWidgetProvider.ACTION_SCROLL)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                    .putExtra(GlanceWidgetProvider.EXTRA_PAGE, intent.getIntExtra(GlanceWidgetProvider.EXTRA_PAGE, 0)),
            )
            return
        }
        // A card's button: pressed (or confirmed first) by GlanceButtonActivity
        intent.getStringExtra(GlanceButtonActivity.EXTRA_TARGET)?.let { targetId ->
            startActivity(GlanceButtonActivity.intent(this, targetId, intent.getIntExtra(GlanceButtonActivity.EXTRA_INDEX, -1)))
            return
        }
        val pending = IntentCompat.getParcelableExtra(intent, EXTRA_PENDING, PendingIntent::class.java)
        if (pending != null) {
            pending.send(this, 0, null, null, null, null, launchOptions())
            return
        }
        IntentCompat.getParcelableExtra(intent, EXTRA_INTENT, Intent::class.java)?.let { target ->
            startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** We are in front while this runs; let the card's PendingIntent open its activity. */
    private fun launchOptions(): Bundle? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
        @Suppress("DEPRECATION") // still honoured; ALLOW_ALWAYS only exists from API 36
        val mode = ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
        return ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(mode).toBundle()
    }

    companion object {
        private const val TAG = "GlanceClick"
        const val EXTRA_PENDING = "glance_pending"
        const val EXTRA_INTENT = "glance_intent"

        /** The template every list item fills in; one per widget. */
        fun template(context: Context, widgetId: Int): PendingIntent = PendingIntent.getActivity(
            context,
            widgetId,
            Intent(context, GlanceClickActivity::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
