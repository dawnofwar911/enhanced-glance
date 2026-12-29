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
import dev.dawnofwar911.enhancedglance.smartspace.provider.NowPlayingProvider
import dev.dawnofwar911.enhancedglance.smartspace.provider.SmartspaceProvider
import dev.dawnofwar911.enhancedglance.smartspace.provider.TorchProvider

/**
 * Enhanced Glance: taps that run code rather than open something. Origami gives such cards an
 * onClick Runnable (turn the torch off, play/pause the phone's media); a widget can only fire a
 * PendingIntent, so those cards carry [pending] and the code runs here.
 */
class GlanceActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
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

    companion object {
        private const val TAG = "GlanceAction"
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
