/*
 * Copyright (C) 2027 dawnofwar911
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

package dev.dawnofwar911.enhancedglance.smartspace.glance

import android.app.ActivityOptions
import android.app.Notification
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.notify.GlanceNotifications
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider

/**
 * Enhanced Glance: fires a phone timer's button ([GlanceButton.TimerCall]): the clock app's own
 * notification action PendingIntent, exactly as tapping it in the notification shade would. The
 * notification is looked up again by its key and the action re-resolved ([TimerActions.resolve]),
 * so a timer that was stopped, paused or resumed meanwhile never gets the wrong action; a press on
 * one that is gone says so and redraws the card.
 */
object PhoneTimerActions {
    const val TAG = "PhoneTimerActions"
    private const val DEBOUNCE_MS = 800L

    private var lastKey: String? = null
    private var lastAt = 0L

    /** The notification's actions, for [TimerActions]. */
    fun actionsOf(n: Notification): List<TimerActions.Action> = n.actions.orEmpty().mapIndexed { i, a ->
        TimerActions.Action(
            index = i,
            title = a.title?.toString().orEmpty(),
            semantic = a.semanticAction,
            needsInput = !a.remoteInputs.isNullOrEmpty(),
            opensActivity = runCatching { a.actionIntent?.isActivity == true }.getOrDefault(false),
        )
    }

    /** A press on [call]. Main thread. */
    fun press(context: Context, call: GlanceButton.TimerCall) {
        val app = context.applicationContext
        val now = SystemClock.elapsedRealtime()
        val key = "${call.notificationKey}\u0000${call.role}"
        if (key == lastKey && now - lastAt < DEBOUNCE_MS) return
        lastKey = key
        lastAt = now
        val n = GlanceNotifications.current().firstOrNull { it.key == call.notificationKey }?.notification
        val action = n?.let { TimerActions.resolve(actionsOf(it), call.role, call.actionIndex, call.actionTitle) }
        val pending = action?.let { n?.actions?.getOrNull(it.index)?.actionIntent }
        if (pending == null) {
            Log.i(TAG, "Timer ${call.role} not sent: the clock app no longer offers it")
            Toast.makeText(app, R.string.timer_action_gone, Toast.LENGTH_SHORT).show()
        } else {
            try {
                pending.send(context, 0, null, null, null, null, options())
                Log.i(TAG, "Sent the clock app's ${call.role} (action ${action?.index})")
            } catch (e: Exception) {
                // PendingIntent.CanceledException: the clock app withdrew it (the timer moved on).
                Log.w(TAG, "Timer ${call.role} failed: ${e.javaClass.simpleName}")
                Toast.makeText(app, R.string.timer_action_gone, Toast.LENGTH_SHORT).show()
            }
        }
        GlanceWidgetProvider.requestUpdate(app)
    }

    /** An action that opens one of the clock app's screens may start it from here (Android 14+ opt-in). */
    private fun options(): Bundle? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        @Suppress("DEPRECATION") // still honoured; ALLOW_ALWAYS only exists from API 36
        val mode = ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
        ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(mode).toBundle()
    } else {
        null
    }
}
