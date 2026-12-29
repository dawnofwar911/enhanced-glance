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

package dev.dawnofwar911.enhancedglance.f1

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider
import kotlinx.coroutines.runBlocking

/**
 * Wakes the live service when a shown session's live window opens (five minutes before it).
 * An exact alarm (USE_EXACT_ALARM, as live football uses), which Android counts as a reason to
 * start a foreground service from the background. Should exact alarms ever be unavailable, an
 * inexact one, and the start may be refused (the refresh job then keeps the card current).
 */
object F1LiveAlarm {
    fun canExact(context: Context): Boolean = context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true

    fun schedule(context: Context, at: Long?) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, F1LiveReceiver::class.java).setAction(ACTION_WINDOW),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (at == null || at <= System.currentTimeMillis()) {
            alarms.cancel(intent)
            return
        }
        try {
            if (canExact(context)) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
            } else {
                alarms.setWindow(AlarmManager.RTC_WAKEUP, at, 2 * 60_000L, intent)
            }
        } catch (e: SecurityException) {
            alarms.setWindow(AlarmManager.RTC_WAKEUP, at, 2 * 60_000L, intent)
        }
    }

    const val ACTION_WINDOW = "dev.dawnofwar911.enhancedglance.action.F1_LIVE_WINDOW"
}

/** The live window opened: start following (and redraw, so the countdown turns live). */
class F1LiveReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != F1LiveAlarm.ACTION_WINDOW) return
        // Only while the F1 source is on (the alarm may predate turning it off). Started right
        // here, inside the alarm's broadcast: that is what lets Android allow the start.
        val enabled = runBlocking { runCatching { F1Config.enabled(context) }.getOrDefault(false) }
        if (enabled) F1LiveService.tryStart(context)
        GlanceWidgetProvider.requestRefresh(context)
    }
}
