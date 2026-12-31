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

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceButton
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceButtons
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import dev.dawnofwar911.enhancedglance.widget.GlanceButtonActivity
import dev.dawnofwar911.enhancedglance.smartspace.glance.FootballLive
import dev.dawnofwar911.enhancedglance.smartspace.glance.LauncherVisibility
import dev.dawnofwar911.enhancedglance.smartspace.provider.SmartspaceProvider
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import dev.dawnofwar911.enhancedglance.api.IGlanceListener
import dev.dawnofwar911.enhancedglance.api.IGlanceProvider
import dev.dawnofwar911.enhancedglance.widget.GlanceScheduler
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider
import dev.dawnofwar911.core.protocol.LauncherApi

/**
 * Launcher mode, native API (docs/LAUNCHER_API.md): a bound service a launcher finds by
 * [ACTION_GLANCE_PROVIDER] and binds while its At a Glance is in view. Only callers holding
 * [readPermission] (a runtime permission the user grants the launcher) can bind or call.
 * Not a foreground service: it lives only while a launcher is bound.
 *
 * Binding is the only thing a launcher gets here: cards, actions and visibility. It cannot hand
 * over a key to post with (the old set_host_key action was removed); a launcher, Home Assistant or
 * Tasker posts with this app's own key, from a trusted package, or with POST_GLANCE.
 */
class GlanceProviderService : Service() {

    private val binder = object : IGlanceProvider.Stub() {
        override fun getVersion(): Int = GlanceBundles.API_VERSION

        override fun getTargets(): Bundle {
            enforce()
            val caller = Binder.getCallingUid()
            return withOurIdentity {
                LauncherFeed.markSeen(this@GlanceProviderService)
                val targets = LauncherFeed.targets(this@GlanceProviderService)
                GlanceBundles.feed(this@GlanceProviderService, targets, LauncherFeed.generation, GlanceWideBundles.spaceFor(caller))
            }
        }

        /**
         * API v2 (glance-wide v1, Origami docs/contracts/glance-wide-v1.md section 2): the space
         * the launcher draws the cards in. Kept for this caller; the wide payload is worked out on
         * a worker thread and, when it changes, the listeners are told (never blocks this call).
         */
        override fun setHostSpace(space: Bundle?) {
            enforce()
            val caller = Binder.getCallingUid()
            withOurIdentity { GlanceWideBundles.onHostSpace(this@GlanceProviderService, caller, space) }
        }

        override fun registerListener(listener: IGlanceListener?) {
            enforce()
            if (listener == null) return
            LauncherFeed.listeners.register(listener)
            withOurIdentity {
                LauncherFeed.markSeen(this@GlanceProviderService)
                GlanceScheduler.ensureJobs(this@GlanceProviderService)
            }
        }

        override fun unregisterListener(listener: IGlanceListener?) {
            enforce()
            if (listener != null) LauncherFeed.listeners.unregister(listener)
        }

        override fun performAction(targetId: String?, actionId: String?): Boolean =
            perform(targetId, actionId, null)

        override fun performActionWithOptions(targetId: String?, actionId: String?, activityOptions: Bundle?): Boolean =
            perform(targetId, actionId, activityOptions)

        override fun getActionIntent(targetId: String?, actionId: String?): Bundle? {
            enforce()
            if (targetId == null || actionId == null) return null
            return withOurIdentity {
                val context = this@GlanceProviderService
                when (val resolved = resolve(targetId, actionId)) {
                    is Resolved.Button -> Bundle().apply {
                        putParcelable(GlanceBundles.KEY_PENDING_INTENT, GlanceButtonActivity.pending(context, targetId, resolved.buttonId))
                        putString(KEY_KIND, KIND_BUTTON)
                    }
                    is Resolved.Action -> LauncherIntents.pendingFor(context, resolved.target, resolved.action)?.let { pi ->
                        Bundle().apply {
                            putParcelable(GlanceBundles.KEY_PENDING_INTENT, pi)
                            putString(KEY_KIND, KIND_ACTIVITY)
                        }
                    }
                    null -> null
                }
            }
        }

        override fun requestUpdate() {
            enforce()
            withOurIdentity {
                LauncherFeed.markSeen(this@GlanceProviderService)
                GlanceWidgetProvider.requestUpdate(this@GlanceProviderService)
                // Enhanced Glance: a live match is fetched now, not at the next poll (home came
                // back into view; Origami calls this on every connect).
                FootballLive.kick()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? {
        if (intent?.action != null && intent.action != ACTION_GLANCE_PROVIDER) return null
        // A launcher's At a Glance is showing: the house sources poll as Origami's do on the home screen.
        LauncherVisibility.open(LauncherVisibility.Reason.LAUNCHER)
        SmartspaceProvider.get(this).startLive()
        return binder
    }

    override fun onUnbind(intent: Intent?): Boolean {
        LauncherVisibility.close(LauncherVisibility.Reason.LAUNCHER)
        return false
    }

    override fun onDestroy() {
        LauncherVisibility.close(LauncherVisibility.Reason.LAUNCHER)
        super.onDestroy()
    }

    private sealed interface Resolved {
        class Action(val target: SmartspaceTarget, val action: SmartspaceAction) : Resolved
        class Button(val target: SmartspaceTarget, val index: Int, val button: GlanceButton, val buttonId: String) : Resolved
    }

    /**
     * Finds what [actionId] names on the card [targetId]: "header"/"base", an action's own id, a
     * button's own id, or the legacy "button:<n>".
     */
    private fun resolve(targetId: String, actionId: String): Resolved? {
        val target = LauncherFeed.targets(this).firstOrNull { it.id == targetId } ?: return null
        val header = target.headerAction
        val base = target.baseAction
        when {
            header != null && (actionId == ACTION_HEADER || actionId == header.id) -> return Resolved.Action(target, header)
            base != null && (actionId == ACTION_BASE || actionId == base.id) -> return Resolved.Action(target, base)
        }
        val buttons = target.glanceButtons
        val index = if (actionId.startsWith(GlanceBundles.ACTION_BUTTON_PREFIX)) {
            actionId.removePrefix(GlanceBundles.ACTION_BUTTON_PREFIX).toIntOrNull() ?: -1
        } else {
            GlanceBundles.buttonIds(buttons).indexOf(actionId)
        }
        val button = buttons.getOrNull(index) ?: return null
        val buttonId = GlanceBundles.buttonIds(buttons).getOrNull(index) ?: return null
        return Resolved.Button(target, index, button, buttonId)
    }

    private fun perform(targetId: String?, actionId: String?, activityOptions: Bundle?): Boolean {
        enforce()
        if (targetId == null || actionId == null) return false
        return withOurIdentity {
            when (val resolved = resolve(targetId, actionId)) {
                // A button: the launcher has asked for any confirmation the card wants already.
                is Resolved.Button -> {
                    Handler(Looper.getMainLooper()).post {
                        GlanceButtons.press(this, resolved.button, confirmed = true)
                    }
                    true
                }
                is Resolved.Action -> LauncherIntents.run(this, resolved.target, resolved.action, activityOptions)
                null -> false
            }
        }
    }

    /** The manifest already guards binding; this also covers a binder handed on to another app. */
    private fun enforce() {
        val permission = readPermission(this)
        enforceCallingOrSelfPermission(permission, "Needs $permission")
    }

    private inline fun <T> withOurIdentity(block: () -> T): T {
        val token = Binder.clearCallingIdentity()
        try {
            return block()
        } finally {
            Binder.restoreCallingIdentity(token)
        }
    }

    companion object {
        const val ACTION_GLANCE_PROVIDER = LauncherApi.ACTION_GLANCE_PROVIDER
        /** The release build's permission; other applicationIds get their own, see [readPermission]. */
        const val PERMISSION_READ_GLANCE = LauncherApi.PERMISSION_READ_GLANCE
        const val KEY_KIND = "kind"
        const val KIND_ACTIVITY = "activity"
        const val KIND_BUTTON = "button"

        /**
         * The permission this install defines: `${applicationId}.permission.READ_GLANCE` in the
         * manifest, so a debug or test applicationId installs beside the release one. Launchers
         * read it from the service's meta-data rather than hard-coding it.
         */
        fun readPermission(context: Context): String = context.packageName + ".permission.READ_GLANCE"
        const val ACTION_HEADER = "header"
        const val ACTION_BASE = "base"
    }
}
