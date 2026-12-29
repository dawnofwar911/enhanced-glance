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

/**
 * Fold Launcher: takes GLANCE_POST / GLANCE_REMOVE broadcasts from apps holding the launcher's
 * POST_GLANCE permission. The manifest makes the system enforce the permission, so anything
 * that arrives here is allowed.
 */
open class GlancePostReceiver : BroadcastReceiver() {

    /** The source a broadcast posts as ([GlancePostPolicy]), or null when it may not change the cards. */
    protected open fun accept(context: Context, intent: Intent): String? = GlancePostPolicy.SOURCE_PERMISSION

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (!GlanceApi.isPost(action) && !GlanceApi.isRemove(action)) return
        val source = accept(context, intent) ?: return
        val store = GlanceCardStore.get(context)
        when {
            GlanceApi.isPost(action) -> GlanceApi.cardFrom(intent.extras, System.currentTimeMillis())
                ?.let { store.post(it.copy(source = source)) }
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
 * Home Assistant). A broadcast carrying the launcher's key (handed over with set_host_key by a
 * trusted launcher, while "Use the launcher's key" is on) is taken even while "Allow apps to
 * post" is off: that is Origami relaying its Cards API. Anything else needs "Allow apps to post"
 * and this app's own key, or on Android 14+ a trusted app that shared its identity with
 * BroadcastOptions.setShareIdentityEnabled(true). See [GlancePostPolicy].
 */
class GlanceOpenPostReceiver : GlancePostReceiver() {

    override fun accept(context: Context, intent: Intent): String? {
        val store = GlanceCardStore.get(context)
        val sender = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) sentFromPackage else null
        val source = GlancePostPolicy.accept(
            allowOpen = store.allowOpen.value,
            key = intent.getStringExtra(GlanceApi.EXTRA_KEY),
            ownKey = store.key.value,
            hostKey = store.hostKey.value,
            useHostKey = store.useHostKey.value,
            sender = sender,
            trusted = store.trustedSet(),
        )
        if (source == null) {
            Log.d(
                GlanceApi.TAG,
                if (store.allowOpen.value) "Ignored a broadcast without the right key" else "Ignored a broadcast: \"Allow apps to post\" is off",
            )
        }
        return source
    }
}
