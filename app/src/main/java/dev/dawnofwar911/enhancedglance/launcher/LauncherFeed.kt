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
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Icon
import android.os.RemoteCallbackList
import android.os.RemoteException
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.annotation.WorkerThread
import dev.dawnofwar911.enhancedglance.api.IGlanceListener
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import dev.dawnofwar911.enhancedglance.smartspace.provider.SmartspaceProvider
import dev.dawnofwar911.enhancedglance.widget.GlanceScheduler
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.WeakHashMap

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

    /**
     * The wide settings of the last render (Appearance › Wide screens), for the glance-wide payload
     * (GlanceWideBundles); null until the first render of this process.
     */
    @Volatile var wideSettings: GlanceWideWire.Settings? = null
        private set

    /**
     * After a render: keep the cards and, when they changed, tell Smartspacer and the listeners.
     * [wide] is the render's wide settings: a change there changes a hosting launcher's wide payload.
     */
    fun publish(context: Context, targets: List<SmartspaceTarget>, wide: GlanceWideWire.Settings? = null) {
        val app = context.applicationContext
        val sig = signatureOf(targets) { iconKey(app, it) } + "\nwide:" + wide
        val changed = synchronized(this) {
            if (wide != null) wideSettings = wide
            latest = targets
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

    /**
     * The cards for a launcher, rendering from caches first if this process has none yet. That
     * cold render can block for up to [COLD_TIMEOUT_MS], so this is for binder and provider
     * threads only (the native API, Smartspacer); the main thread uses [targetsAsync].
     */
    @WorkerThread
    fun targets(context: Context): List<SmartspaceTarget> {
        latest?.let { return it }
        val app = context.applicationContext
        return runBlocking(Dispatchers.Default) { coldRender(app) }
    }

    /**
     * [targets] without blocking the caller: the cold render (when this process has no cards yet)
     * runs off the main thread. For taps that arrive on the main thread (GlanceActionReceiver,
     * GlanceButtonActivity) on a cold start.
     */
    suspend fun targetsAsync(context: Context): List<SmartspaceTarget> {
        latest?.let { return it }
        val app = context.applicationContext
        return withContext(Dispatchers.Default) { coldRender(app) }
    }

    private suspend fun coldRender(app: Context): List<SmartspaceTarget> {
        latest?.let { return it }
        val cold = try {
            withTimeoutOrNull(COLD_TIMEOUT_MS) { SmartspaceProvider.get(app).collect(network = false).let { it.launcherTargets ?: it.targets } }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Cold render failed", e)
            null
        }
        val sig = cold?.let { c -> signatureOf(c) { iconKey(app, it) } }
        synchronized(this) {
            if (latest == null && cold != null) {
                latest = cold
                signature = sig
                generation++
            }
        }
        // The full pipeline (redraw alarms, network jobs) runs behind it and publishes again.
        GlanceScheduler.ensureJobs(app)
        GlanceWidgetProvider.requestUpdate(app)
        return latest ?: emptyList()
    }

    /**
     * The wide payload changed without the cards changing (a launcher sent a new host space,
     * glance-wide v1): a new generation, and the listeners ask for getTargets again.
     */
    fun bump(context: Context) {
        val gen = synchronized(this) { ++generation }
        notifyListeners(gen)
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

    /**
     * What a launcher would draw: a change in anything here is worth a redraw there. Covers the
     * text, every icon and bold visual by what it shows ([iconKey]: a new weather icon at the same
     * temperature, album art replacing the placeholder), and each button's label, url, confirm and
     * what it presses. Pure (icons are read through [iconOf]) so it can be unit tested.
     */
    @VisibleForTesting
    internal fun signatureOf(targets: List<SmartspaceTarget>, iconOf: (Icon) -> String): String = buildString {
        fun icon(i: Icon?) = append(i?.let(iconOf) ?: "-").append('|')
        targets.forEach { t ->
            append(t.id).append('|').append(t.featureType.ordinal).append('|')
            t.headerAction?.let { h ->
                append(h.id).append('|').append(h.title).append('|').append(h.subtitle).append('|')
                icon(h.icon)
                append(h.contentDescription).append('|')
            }
            t.baseAction?.let { b ->
                append(b.id).append('|').append(b.title).append('|').append(b.subtitle).append('|')
                icon(b.icon)
                append(b.contentDescription).append('|')
            }
            t.bold?.let { b ->
                append(b.eyebrow).append('|').append(b.headline).append('|').append(b.support).append('|')
                append(b.progress).append('|').append(b.visuals.size).append('|').append(b.countdownEndsAt).append('|')
                append(b.progressStartAt).append('|').append(b.progressEndAt).append('|')
                append(b.visualStyle.name).append('|').append(b.numeric).append('|')
                b.visuals.forEach { icon(it) }
            }
            // The wide detail panel (glance-wide v1): plain data classes, so their text is their content.
            t.wide?.let { append(it.toString()).append('|') }
            t.glanceButtons.forEach { b ->
                append(b.label).append('|').append(b.url).append('|').append(b.confirm).append('|')
                append(b.media).append('|').append(b.cast).append('|').append(b.homeAssistant).append('|')
                append(b.timer).append('|').append(b.primary).append('|')
            }
            append('\n')
        }
    }

    /** [signatureOf] with each icon read by what it shows; the Stack swipe widget's "same render" check. */
    internal fun signature(context: Context, targets: List<SmartspaceTarget>): String =
        signatureOf(targets) { iconKey(context.applicationContext, it) }

    // A bitmap icon's content hash, worked out once per Icon object (sources keep one Icon per picture).
    private val bitmapKeys = WeakHashMap<Icon, String>()

    /**
     * What [icon] shows: its resource or uri, or for a bitmap (album art, card art, a cached PNG)
     * a hash of its pixels, so a rebuilt card with the same picture doesn't count as a change.
     */
    private fun iconKey(context: Context, icon: Icon): String = when (icon.type) {
        Icon.TYPE_RESOURCE -> "r:${icon.resPackage}:${icon.resId}"
        Icon.TYPE_URI, Icon.TYPE_URI_ADAPTIVE_BITMAP -> "u:${icon.uri}"
        else -> synchronized(bitmapKeys) { bitmapKeys[icon] } ?: bitmapKey(context, icon).also { key ->
            synchronized(bitmapKeys) { bitmapKeys[icon] = key }
        }
    }

    private fun bitmapKey(context: Context, icon: Icon): String = try {
        val bitmap = (icon.loadDrawable(context) as? BitmapDrawable)?.bitmap
        if (bitmap == null) {
            "i:${System.identityHashCode(icon)}"
        } else {
            val readable = if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap
            val pixels = IntArray(readable.width * readable.height)
            readable.getPixels(pixels, 0, readable.width, 0, 0, readable.width, readable.height)
            "b:${readable.width}x${readable.height}:${pixels.contentHashCode()}"
        }
    } catch (e: Exception) {
        "i:${System.identityHashCode(icon)}"
    }
}
