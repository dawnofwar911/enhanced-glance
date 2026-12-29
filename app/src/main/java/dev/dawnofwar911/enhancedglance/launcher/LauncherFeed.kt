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

import android.content.Context
import android.os.RemoteCallbackList
import android.os.RemoteException
import android.util.Log
import dev.dawnofwar911.enhancedglance.api.IGlanceListener
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import dev.dawnofwar911.enhancedglance.smartspace.provider.SmartspaceProvider
import dev.dawnofwar911.enhancedglance.widget.GlanceScheduler
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Launcher mode: the ranked cards of the last render, for launchers instead of (or as well as) the
 * widget. Every render (GlanceUpdater) publishes here; when the cards changed, Smartspacer and the
 * native API's listeners are told, and they read them back.
 *
 * The cards are only kept in memory. A launcher that asks while the process was gone gets a
 * cache-only render (as a widget redraw does), and a full update is queued behind it.
 */
object LauncherFeed {
    private const val TAG = "LauncherFeed"
    private const val PREFS = "launcher_feed"
    private const val KEY_LAST_SEEN = "last_seen"

    /** A launcher that asked within this long still counts as using launcher mode. */
    private const val ACTIVE_MS = 2 * 24 * 60 * 60_000L
    private const val COLD_TIMEOUT_MS = 4_000L

    @Volatile private var latest: List<SmartspaceTarget>? = null
    private var signature: String? = null

    /** Bumped every time the cards change; the native API hands it to listeners. */
    @Volatile var generation: Long = 0L
        private set

    val listeners = RemoteCallbackList<IGlanceListener>()

    /** After a render: keep the cards and, when they changed, tell Smartspacer and the listeners. */
    fun publish(context: Context, targets: List<SmartspaceTarget>) {
        val app = context.applicationContext
        val changed = synchronized(this) {
            latest = targets
            val sig = signatureOf(targets)
            if (sig == signature) {
                false
            } else {
                signature = sig
                generation++
                true
            }
        }
        if (!changed) return
        GlanceSmartspacer.notifyChanged(app)
        notifyListeners(generation)
    }

    /** The cards for a launcher, rendering from caches first if this process has none yet. */
    fun targets(context: Context): List<SmartspaceTarget> {
        latest?.let { return it }
        val app = context.applicationContext
        val cold = try {
            runBlocking(Dispatchers.Default) {
                withTimeoutOrNull(COLD_TIMEOUT_MS) { SmartspaceProvider.get(app).collect(network = false).targets }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Cold render failed", e)
            null
        }
        synchronized(this) {
            if (latest == null && cold != null) {
                latest = cold
                signature = signatureOf(cold)
                generation++
            }
        }
        // The full pipeline (redraw alarms, network jobs) runs behind it and publishes again.
        GlanceScheduler.ensureJobs(app)
        GlanceWidgetProvider.requestUpdate(app)
        return latest ?: emptyList()
    }

    /** A launcher (Smartspacer or a native client) asked for the cards. */
    fun markSeen(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        // Written at most once a minute: Smartspacer asks often.
        if (now - prefs.getLong(KEY_LAST_SEEN, 0L) > 60_000L) prefs.edit().putLong(KEY_LAST_SEEN, now).apply()
    }

    /**
     * Whether launcher mode is in use: a native client is listening, or a launcher asked for the
     * cards lately. Keeps renders and jobs going when no widget is on the home screen.
     */
    fun isActive(context: Context): Boolean {
        if (listeners.registeredCallbackCount > 0) return true
        val lastSeen = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_LAST_SEEN, 0L)
        return System.currentTimeMillis() - lastSeen < ACTIVE_MS
    }

    private fun notifyListeners(generation: Long) {
        synchronized(listeners) {
            val n = listeners.beginBroadcast()
            try {
                for (i in 0 until n) {
                    try {
                        listeners.getBroadcastItem(i).onTargetsChanged(generation)
                    } catch (e: RemoteException) {
                        // The launcher died; RemoteCallbackList drops it.
                    } catch (e: RuntimeException) {
                        Log.w(TAG, "Listener failed", e)
                    }
                }
            } finally {
                listeners.finishBroadcast()
            }
        }
    }

    /** What a launcher would draw: a change in anything here is worth a redraw there. */
    private fun signatureOf(targets: List<SmartspaceTarget>): String = buildString {
        targets.forEach { t ->
            append(t.id).append('|').append(t.featureType.ordinal).append('|')
            t.headerAction?.let { h ->
                append(h.id).append('|').append(h.title).append('|').append(h.subtitle).append('|')
                append(h.icon != null).append('|').append(h.contentDescription).append('|')
            }
            t.baseAction?.let { b -> append(b.id).append('|').append(b.title).append('|').append(b.subtitle).append('|') }
            t.bold?.let { b ->
                append(b.eyebrow).append('|').append(b.headline).append('|').append(b.support).append('|')
                append(b.progress).append('|').append(b.visuals.size).append('|').append(b.countdownEndsAt).append('|')
                append(b.progressStartAt).append('|').append(b.progressEndAt).append('|')
            }
            t.glanceButtons.forEach { append(it.label).append('|') }
            append('\n')
        }
    }
}
