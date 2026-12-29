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
import dev.dawnofwar911.core.protocol.HostKey
import dev.dawnofwar911.core.protocol.LauncherApi

/**
 * Launcher mode, native API (docs/LAUNCHER_API.md): a bound service a launcher finds by
 * [ACTION_GLANCE_PROVIDER] and binds while its At a Glance is in view. Only callers holding
 * [readPermission] (a runtime permission the user grants the launcher) can bind or call.
 * Not a foreground service: it lives only while a launcher is bound.
 */
class GlanceProviderService : Service() {

    private val binder = object : IGlanceProvider.Stub() {
        override fun getVersion(): Int = GlanceBundles.API_VERSION

        override fun getTargets(): Bundle {
            enforce()
            return withOurIdentity {
                LauncherFeed.markSeen(this@GlanceProviderService)
                val targets = LauncherFeed.targets(this@GlanceProviderService)
                GlanceBundles.feed(this@GlanceProviderService, targets, LauncherFeed.generation)
            }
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
        if (targetId == HOST_TARGET) {
            // Who is asking, read before the identity is cleared: READ_GLANCE alone may not set a key.
            val uid = Binder.getCallingUid()
            return when (actionId) {
                ACTION_SET_HOST_KEY -> withOurIdentity { setHostKey(uid, activityOptions) }
                SettingsImporter.ACTION_IMPORT_SETTINGS -> withOurIdentity { importSettings(uid, activityOptions) }
                else -> false
            }
        }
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

    /**
     * set_host_key (docs/LAUNCHER_API.md, section 11): the launcher hands over its own GLANCE_POST
     * key, so the same key posts to both. An empty key clears it. Only a trusted caller's key is
     * stored straight away (Origami with its signing certificate, or an app the user allowed);
     * any other caller's waits for the user's answer in settings ([GlanceHostTrust]). Returns true
     * when stored or cleared.
     */
    private fun setHostKey(uid: Int, options: Bundle?): Boolean {
        options ?: return false
        val key = runCatching { options.getString(EXTRA_HOST_KEY) }.getOrNull()?.trim() ?: return false
        if (key.length > MAX_HOST_KEY_LENGTH) return false
        val name = runCatching { options.getString(EXTRA_HOST_NAME) }.getOrNull()?.trim().orEmpty().take(MAX_HOST_NAME_LENGTH)
        return GlanceHostTrust.get(this).setHostKey(uid, key, name)
    }

    /**
     * import_settings (docs/LAUNCHER_API.md, section 12): Origami's Glance settings and credentials.
     * Only a launcher on the trusted list (signing certificate checked, as for set_host_key) may
     * send one. Returns true when imported; the report goes to the caller's ResultReceiver.
     */
    private fun importSettings(uid: Int, options: Bundle?): Boolean {
        val caller = GlanceHostTrust.get(this).trustedPackage(uid)
        if (caller == null || options == null) {
            android.util.Log.i("GlanceImport", "import_settings refused (uid $uid)")
            SettingsImporter.reply(options, null)
            return false
        }
        val report = runCatching { SettingsImporter.import(this, caller, options) }
            .onFailure { android.util.Log.w("GlanceImport", "import_settings failed: ${it.javaClass.simpleName}") }
            .getOrNull()
        SettingsImporter.reply(options, report)
        return report != null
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

        /** performActionWithOptions(HOST_TARGET, ACTION_SET_HOST_KEY, options): the launcher's key. */
        const val HOST_TARGET = HostKey.TARGET_ID
        const val ACTION_SET_HOST_KEY = HostKey.ACTION_SET_KEY
        const val EXTRA_HOST_KEY = HostKey.EXTRA_HOST_KEY
        const val EXTRA_HOST_NAME = HostKey.EXTRA_HOST_NAME
        private const val MAX_HOST_KEY_LENGTH = 256
        private const val MAX_HOST_NAME_LENGTH = 40
        const val ACTION_BASE = "base"
    }
}
