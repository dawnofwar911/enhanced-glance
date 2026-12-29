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
import android.content.Intent
import android.os.Handler
import android.os.Looper
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceButtons
import dev.dawnofwar911.enhancedglance.smartspace.glance.LauncherVisibility
import dev.dawnofwar911.enhancedglance.smartspace.provider.SmartspaceProvider
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import dev.dawnofwar911.enhancedglance.api.IGlanceListener
import dev.dawnofwar911.enhancedglance.api.IGlanceProvider
import dev.dawnofwar911.enhancedglance.widget.GlanceScheduler
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider

/**
 * Launcher mode, native API (docs/LAUNCHER_API.md): a bound service a launcher finds by
 * [ACTION_GLANCE_PROVIDER] and binds while its At a Glance is in view. Only callers holding
 * [PERMISSION_READ_GLANCE] (a runtime permission the user grants the launcher) can bind or call.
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

        override fun performAction(targetId: String?, actionId: String?): Boolean {
            enforce()
            if (targetId == null || actionId == null) return false
            return withOurIdentity {
                val target = LauncherFeed.targets(this@GlanceProviderService).firstOrNull { it.id == targetId }
                // A button: the launcher has asked for any confirmation the card wants already.
                if (actionId.startsWith(GlanceBundles.ACTION_BUTTON_PREFIX)) {
                    val button = actionId.removePrefix(GlanceBundles.ACTION_BUTTON_PREFIX).toIntOrNull()
                        ?.let { target?.glanceButtons?.getOrNull(it) }
                        ?: return@withOurIdentity false
                    Handler(Looper.getMainLooper()).post {
                        GlanceButtons.press(this@GlanceProviderService, button, confirmed = true)
                    }
                    return@withOurIdentity true
                }
                val action = when {
                    target == null -> null
                    actionId == ACTION_HEADER || actionId == target.headerAction?.id -> target.headerAction
                    actionId == ACTION_BASE || actionId == target.baseAction?.id -> target.baseAction
                    else -> null
                }
                if (target != null && action != null) LauncherIntents.run(this@GlanceProviderService, target, action) else false
            }
        }

        override fun requestUpdate() {
            enforce()
            withOurIdentity {
                LauncherFeed.markSeen(this@GlanceProviderService)
                GlanceWidgetProvider.requestUpdate(this@GlanceProviderService)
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

    /** The manifest already guards binding; this also covers a binder handed on to another app. */
    private fun enforce() = enforceCallingOrSelfPermission(PERMISSION_READ_GLANCE, "Needs $PERMISSION_READ_GLANCE")

    private inline fun <T> withOurIdentity(block: () -> T): T {
        val token = Binder.clearCallingIdentity()
        try {
            return block()
        } finally {
            Binder.restoreCallingIdentity(token)
        }
    }

    companion object {
        const val ACTION_GLANCE_PROVIDER = "dev.dawnofwar911.enhancedglance.action.GLANCE_PROVIDER"
        const val PERMISSION_READ_GLANCE = "dev.dawnofwar911.enhancedglance.permission.READ_GLANCE"
        const val ACTION_HEADER = "header"
        const val ACTION_BASE = "base"
    }
}
