/*
 * Copyright (c) 2024, Lawnchair
 * Copyright (c) 2026 dawnofwar911 (Origami / Enhanced Glance changes)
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
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import dev.dawnofwar911.enhancedglance.launcher.GlanceBundles
import dev.dawnofwar911.enhancedglance.launcher.LauncherFeed
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceButton
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceButtons
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import dev.dawnofwar911.enhancedglance.smartspace.provider.NowPlayingProvider
import dev.dawnofwar911.enhancedglance.smartspace.provider.SmartspaceProvider
import dev.dawnofwar911.enhancedglance.smartspace.provider.TorchProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Enhanced Glance: taps that run code rather than open something. Origami gives such cards an
 * onClick Runnable (turn the torch off, play/pause the phone's media); a widget can only fire a
 * PendingIntent, so those cards carry [pending] and the code runs here. Card buttons that need
 * no confirmation (media Play/Pause/Next among them) are pressed here too ([buttonPending]).
 */
class GlanceActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        if (intent.getStringExtra(EXTRA_CODE) == CODE_BUTTON) {
            // Finding the button may need a cold render (up to 4 s) when the process was gone:
            // never on the main thread. goAsync keeps the broadcast alive while it runs.
            val pending = goAsync()
            scope.launch {
                try {
                    withTimeoutOrNull(ASYNC_TIMEOUT_MS) {
                        val button = findButton(app, intent) ?: return@withTimeoutOrNull
                        // GlanceButtons.press runs on the main thread.
                        withContext(Dispatchers.Main) { GlanceButtons.press(app, button) }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Glance button failed", e)
                } finally {
                    GlanceWidgetProvider.requestUpdate(app)
                    pending.finish()
                }
            }
            return
        }
        val provider = SmartspaceProvider.get(app)
        try {
            when (intent.getStringExtra(EXTRA_CODE)) {
                CODE_TORCH_OFF -> provider.source<TorchProvider>()?.turnOff()
                CODE_MEDIA_TOGGLE -> provider.source<NowPlayingProvider>()?.toggle()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Glance action failed", e)
        }
        GlanceWidgetProvider.requestUpdate(app)
    }

    /**
     * Enhanced Glance: a card button that asks for no confirmation (Play/Pause/Next on a Now Playing
     * card, Cast or Home Assistant or the phone's own session; a posted card's button). It is
     * pressed here, so no activity opens over the home screen. Found by the card's id and the
     * button's stable id (GlanceBundles.buttonIds), so a re-rank can't press another card's button.
     * A button that asks first never gets here (see [buttonPending]); never press one unasked.
     */
    private suspend fun findButton(context: Context, intent: Intent): GlanceButton? {
        val targetId = intent.getStringExtra(EXTRA_TARGET) ?: return null
        val buttonId = intent.getStringExtra(EXTRA_BUTTON) ?: return null
        val target = LauncherFeed.targetsAsync(context).firstOrNull { it.id == targetId } ?: return null
        return GlanceBundles.findButton(target, buttonId)?.takeUnless { it.confirm }
    }

    companion object {
        private const val TAG = "GlanceAction"
        /** Under the 10 s a foreground broadcast may take. */
        private const val ASYNC_TIMEOUT_MS = 8_000L
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        private const val EXTRA_TARGET = "target"
        private const val EXTRA_BUTTON = "button"
        const val CODE_BUTTON = "button"

        /**
         * The tap on button [index] of [target] in the widget (or Smartspacer): a broadcast here
         * when it needs no confirmation, else GlanceButtonActivity, which shows Origami's dialog.
         */
        fun buttonPending(context: Context, target: SmartspaceTarget, index: Int): PendingIntent {
            val button = target.glanceButtons.getOrNull(index)
            val buttonId = GlanceBundles.buttonIds(target.glanceButtons).getOrNull(index)
            // A timer action that opens one of the clock app's screens needs an activity to start it from.
            if (button == null || buttonId == null || button.confirm || button.timer?.opensActivity == true) {
                return GlanceButtonActivity.pending(context, target.id, buttonId.orEmpty())
            }
            return PendingIntent.getBroadcast(
                context,
                ("${target.id}/$buttonId".hashCode()) and 0x7fffffff,
                Intent(context, GlanceActionReceiver::class.java)
                    .setAction(ACTION)
                    .setData(Uri.parse("enhancedglance://run/$CODE_BUTTON/${Uri.encode(target.id)}/${Uri.encode(buttonId)}"))
                    .putExtra(EXTRA_CODE, CODE_BUTTON)
                    .putExtra(EXTRA_TARGET, target.id)
                    .putExtra(EXTRA_BUTTON, buttonId),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
        private const val ACTION = "dev.dawnofwar911.enhancedglance.action.RUN"
        private const val EXTRA_CODE = "code"

        const val CODE_TORCH_OFF = "torch_off"
        const val CODE_MEDIA_TOGGLE = "media_toggle"

        /** A tap that runs [code] in the app. */
        fun pending(context: Context, code: String): PendingIntent = PendingIntent.getBroadcast(
            context,
            code.hashCode(),
            Intent(context, GlanceActionReceiver::class.java)
                .setAction(ACTION)
                .setData(Uri.parse("enhancedglance://run/$code"))
                .putExtra(EXTRA_CODE, code),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
