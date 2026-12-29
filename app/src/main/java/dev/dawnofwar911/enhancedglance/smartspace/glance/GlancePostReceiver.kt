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

package dev.dawnofwar911.enhancedglance.smartspace.glance

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider
import java.security.MessageDigest

/**
 * Fold Launcher: takes GLANCE_POST / GLANCE_REMOVE broadcasts from apps holding the launcher's
 * POST_GLANCE permission. The manifest makes the system enforce the permission, so anything
 * that arrives here is allowed.
 */
open class GlancePostReceiver : BroadcastReceiver() {

    /** Whether this broadcast may change the cards. */
    protected open fun isAllowed(context: Context, intent: Intent): Boolean = true

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (!GlanceApi.isPost(action) && !GlanceApi.isRemove(action)) return
        if (!isAllowed(context, intent)) return
        val store = GlanceCardStore.get(context)
        when {
            GlanceApi.isPost(action) -> GlanceApi.cardFrom(intent.extras, System.currentTimeMillis())?.let { store.post(it) }
            else -> intent.getStringExtra(GlanceApi.EXTRA_ID)?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { store.remove(it) }
        }
        // Enhanced Glance: redraw the widget straight away.
        GlanceWidgetProvider.requestUpdate(context)
    }
}

/**
 * Fold Launcher: the open door, for apps that can't hold another app's permission (Tasker,
 * Home Assistant). Off unless the user turns on "Allow apps to post to At a Glance"; then a
 * broadcast must carry the user's key (this app's own, or the launcher's handed over with
 * set_host_key), or on Android 14+ come from a trusted app that shared its identity with
 * BroadcastOptions.setShareIdentityEnabled(true).
 */
class GlanceOpenPostReceiver : GlancePostReceiver() {

    override fun isAllowed(context: Context, intent: Intent): Boolean {
        val store = GlanceCardStore.get(context)
        if (!store.allowOpen.value) {
            Log.d(GlanceApi.TAG, "Ignored a broadcast: \"Allow apps to post\" is off")
            return false
        }
        val key = intent.getStringExtra(GlanceApi.EXTRA_KEY)?.trim()
        // This app's key, or the launcher's (set_host_key) while "Use the launcher's key" is on.
        if (key != null && store.acceptedKeys().any { sameKey(key, it) }) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val sender = sentFromPackage
            if (sender != null && sender in store.trustedSet()) return true
        }
        Log.d(GlanceApi.TAG, "Ignored a broadcast without the right key")
        return false
    }

    private fun sameKey(a: String, b: String) =
        MessageDigest.isEqual(a.lowercase().toByteArray(), b.lowercase().toByteArray())
}
