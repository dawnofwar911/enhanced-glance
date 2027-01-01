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

import android.content.Context
import android.os.SystemClock
import android.widget.Toast
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Whether About & troubleshooting › Developer options is shown: hidden until the version is tapped
 * seven times ([VersionTaps]), then a row in Troubleshooting until its Show developer options switch
 * is turned off. Off by default, existing installs included (the page only holds testing tools).
 * Kept in its own small preferences file, on this phone only (not in backups), as in Enhanced Feed.
 */
internal object DeveloperOptions {
    private const val PREFS = "developer_options"
    private const val KEY_SHOWN = "shown"
    private var state: MutableStateFlow<Boolean>? = null

    fun shown(context: Context): StateFlow<Boolean> = synchronized(this) {
        state ?: MutableStateFlow(prefs(context).getBoolean(KEY_SHOWN, false)).also { state = it }
    }

    /**
     * Shows or hides the page. Hiding it resets the unlock (About's tap count starts again from
     * zero, any tap message goes) and turns the motion log off (its switch is on the page).
     */
    fun set(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOWN, on).apply()
        (shown(context) as MutableStateFlow).value = on
        if (!on) {
            SettingsMotionDebug.set(context, false)
            toast?.cancel()
            toast = null
            toastAt = null
        }
    }

    /**
     * The one message on screen for the version taps. Android queues every Toast and shows each for
     * its full time, so separate toasts for fast taps fall behind ("3 taps away" still showing after
     * the last tap). Each new message cancels the one before, so it always says the current count.
     */
    private var toast: Toast? = null
    private var toastAt: Long? = null

    /** A tap on the version: counts towards showing Developer options, with Android's hints. */
    fun versionTapped(context: Context, taps: VersionTaps) {
        val now = SystemClock.elapsedRealtime()
        if (shown(context).value) {
            if (VersionTaps.sayAlready(now, toastAt)) show(context, context.getString(R.string.settings_developer_already), now)
            return
        }
        val left = taps.tap(now)
        when {
            left == 0 -> {
                set(context, true)
                show(context, context.getString(R.string.settings_developer_enabled), now)
            }
            VersionTaps.hint(left) -> show(
                context,
                context.resources.getQuantityString(R.plurals.settings_developer_taps_left, left, left),
                now,
            )
        }
    }

    private fun show(context: Context, text: String, now: Long) {
        toast?.cancel()
        toast = Toast.makeText(context.applicationContext, text, Toast.LENGTH_SHORT).also { it.show() }
        toastAt = now
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
