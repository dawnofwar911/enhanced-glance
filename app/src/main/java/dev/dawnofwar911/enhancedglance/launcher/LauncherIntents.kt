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
import android.os.Bundle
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

    /**
     * Runs [action] from this app (the native API's performAction). [launcherOptions] is the
     * launcher's own ActivityOptions bundle (animation, display), merged under our
     * background-activity-start opt-in. Starting an activity from here is allowed on Android 14+
     * only while the launcher that bound us is visible and bound with BIND_ALLOW_ACTIVITY_STARTS;
     * otherwise Android drops the start silently, which is why sending the PendingIntent from the
     * launcher is the recommended path (docs/LAUNCHER_API.md, section 5).
     */
    fun run(
        context: Context,
        target: SmartspaceTarget,
        action: SmartspaceAction,
        launcherOptions: Bundle? = null,
    ): Boolean = try {
        val options = launchOptions(launcherOptions)
        val pending = action.pendingIntent
        val intent = action.intent
        when {
            pending != null -> {
                pending.send(context, 0, null, null, null, null, options)
                true
            }
            intent != null -> {
                context.startActivity(Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), options)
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

    /** The launcher's options (if any) with our background-activity-start opt-in on top. */
    private fun launchOptions(launcherOptions: Bundle?): Bundle? {
        val ours = balOptions()
        if (launcherOptions == null) return ours
        return Bundle(launcherOptions).apply { ours?.let { putAll(it) } }
    }

    private fun balOptions(): Bundle? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        @Suppress("DEPRECATION") // still honoured; ALLOW_ALWAYS only exists from API 36
        val mode = ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
        ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(mode).toBundle()
    } else {
        null
    }
}
