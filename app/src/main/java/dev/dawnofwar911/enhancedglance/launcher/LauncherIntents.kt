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

package dev.dawnofwar911.enhancedglance.launcher

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget

/**
 * Launcher mode: a card's tap as something another app can fire. A launcher (or Smartspacer) can't
 * start this app's own Intents, so each one is wrapped in an immutable PendingIntent of ours.
 */
object LauncherIntents {
    private const val TAG = "LauncherIntents"

    fun pendingFor(context: Context, target: SmartspaceTarget, action: SmartspaceAction?): PendingIntent? {
        if (action == null) return null
        action.pendingIntent?.let { return it }
        val intent = action.intent ?: return null
        return PendingIntent.getActivity(
            context,
            (target.id + "/" + action.id).hashCode(),
            Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    /** Runs [action] from this app (the native API's performAction). */
    fun run(context: Context, target: SmartspaceTarget, action: SmartspaceAction): Boolean = try {
        val pending = pendingFor(context, target, action)
        when {
            pending != null -> {
                pending.send(context, 0, null, null, null, null, launchOptions())
                true
            }
            action.onClick != null -> {
                action.onClick.run()
                true
            }
            else -> false
        }
    } catch (e: Exception) {
        Log.w(TAG, "Action ${action.id} of ${target.id} failed", e)
        false
    }

    private fun launchOptions() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        @Suppress("DEPRECATION") // still honoured; ALLOW_ALWAYS only exists from API 36
        val mode = ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
        ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(mode).toBundle()
    } else {
        null
    }
}
