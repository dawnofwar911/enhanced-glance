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
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable
import android.util.Log
import dev.dawnofwar911.core.protocol.GlanceWide as Wire
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import dev.dawnofwar911.enhancedglance.widget.GlanceRenderer
import androidx.datastore.preferences.core.Preferences
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * glance-wide v1 on Android: the host space each launcher sent (setHostSpace, launcher API v2),
 * kept per caller, and the wide payload [GlanceWideWire] builds turned into the Bundles getTargets
 * carries (Origami docs/contracts/glance-wide-v1.md, sections 2 and 4).
 */
object GlanceWideBundles {
    private const val TAG = "GlanceWide"

    /** The last space per caller (its uid): only kept in memory; a launcher sends it again on every connect. */
    private val spaces = ConcurrentHashMap<Int, GlanceWideWire.HostSpace>()

    /** setHostSpace mustn't block the launcher's binder call: the work runs here. */
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "GlanceWideHost").apply { isDaemon = true } }

    fun spaceFor(uid: Int): GlanceWideWire.HostSpace? = spaces[uid]

    /**
     * A launcher (calling [uid]) told us its space. Stored, and when the wide payload it gets would
     * change (a new size, a new generation, wide turned on or off) the cards' generation is bumped
     * and the listeners called, so it asks for getTargets again.
     */
    fun onHostSpace(context: Context, uid: Int, space: Bundle?) {
        val app = context.applicationContext
        val parsed = space?.let { GlanceWideWire.parseSpace(toMap(it)) }
        worker.execute {
            try {
                val settings = settings(app)
                val before = spaces[uid]?.let { s -> GlanceWideWire.feedWide(s, GlanceWideWire.layouts(s, settings)) }
                if (parsed == null) spaces.remove(uid) else spaces[uid] = parsed
                val after = parsed?.let { s -> GlanceWideWire.feedWide(s, GlanceWideWire.layouts(s, settings)) }
                val active = parsed?.surfaces?.firstOrNull { it.active }
                Log.i(
                    TAG,
                    "setHostSpace from uid $uid: gen ${parsed?.generation}, hosting ${parsed?.hosting}, " +
                        "wideAllowed ${parsed?.wideAllowed}, active ${active?.surface} " +
                        "${active?.widthDp?.toInt()}x${active?.heightDp?.toInt()} dp (${active?.posture}), " +
                        "layouts ${GlanceWideWire.layouts(parsed, settings).joinToString { "${it.surface}=${it.layout}" }.ifEmpty { "none" }}",
                )
                if (before != after) LauncherFeed.bump(app)
            } catch (e: Exception) {
                Log.w(TAG, "setHostSpace failed", e)
            }
        }
    }

    /** The wide settings (Appearance › Wide screens): the last render's, else read now. */
    fun settings(context: Context): GlanceWideWire.Settings =
        LauncherFeed.wideSettings ?: settingsOf(kotlinx.coroutines.runBlocking { GlancePrefs.get(context).snapshot() })

    fun settingsOf(prefs: Preferences): GlanceWideWire.Settings = GlanceWideWire.Settings(
        layout = prefs[GlancePrefs.wideLayout],
        tileMode = prefs[GlancePrefs.wideTiles],
        pinned = prefs[GlancePrefs.widePinned],
    )

    /** What the host draws in a card's box (its headline, eyebrow and visuals), for GlanceWideWire.fitWidth. */
    fun faceOf(target: SmartspaceTarget): GlanceWideWire.Face = GlanceWideWire.Face(
        headline = target.bold?.headline ?: target.headerAction?.title,
        eyebrow = target.bold?.eyebrow,
        visuals = target.bold?.visuals?.size ?: 0,
        bold = target.bold != null,
    )

    /** Text widths in dp, measured with the system font (the host draws with a similar sans). */
    private val measure = GlanceWideWire.TextWidth { text, sp, bold ->
        Paint().apply {
            isAntiAlias = true
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            textSize = sp
        }.measureText(text, 0, text.length)
    }

    /** The card's source for pinned tiles; the plain date card counts as the weather's (as the widget's tiles). */
    fun sourceOf(target: SmartspaceTarget): String =
        target.source.ifEmpty { if (GlanceRenderer.isDateCard(target)) GlanceRenderer.WEATHER_SOURCE else "" }

    /**
     * Adds the wide payload to [feed] (built by GlanceBundles.feed, its "targets" in [targets]
     * order) for [space]: the feed-level layouts and each card's wide Bundle. Nothing when the
     * launcher sent no space, doesn't allow wide, or has no surface wide enough. Kept under
     * [Wire.MAX_PAYLOAD_BYTES]: over it, the last cards' panels are left out.
     */
    fun addWide(context: Context, feed: Bundle, targets: List<SmartspaceTarget>, space: GlanceWideWire.HostSpace?) {
        if (space == null) return
        val settings = settings(context)
        val layouts = GlanceWideWire.layouts(space, settings)
        val wide = GlanceWideWire.feedWide(space, layouts) ?: return
        val res = context.resources
        val pkg = context.packageName
        val cards = targets.map { t -> GlanceWideWire.Card(t.id, sourceOf(t), t.wide, GlanceRenderer.shownTexts(t), faceOf(t)) }
        // One tiles list for every card, so paging never reshuffles the tiles.
        val tileIds = GlanceWideWire.tileIds(cards, settings, layouts)
        val bundles = cards.map { card ->
            GlanceWideWire.targetWide(
                card,
                settings,
                hourIcon = { id -> runCatching { Icon.createWithResource(pkg, id) }.getOrNull() },
                hourIconName = { id -> GlanceWideWire.iconNameForEntry(runCatching { res.getResourceEntryName(id) }.getOrNull()) },
                layouts = layouts,
                tileIds = tileIds,
                measure = measure,
            )?.let { toBundle(it) }
        }.toMutableList()
        val feedWide = toBundle(wide)
        // The limit (section 4.4): drop panels from the back of the order until it fits.
        var i = bundles.lastIndex
        while (i >= 0 && size(feedWide, bundles) > Wire.MAX_PAYLOAD_BYTES) {
            bundles[i]?.remove(Wire.KEY_DETAIL)
            i--
        }
        feed.putBundle(Wire.KEY_WIDE, feedWide)
        @Suppress("DEPRECATION")
        val list = feed.getParcelableArrayList<Bundle>(GlanceBundles.KEY_TARGETS) ?: return
        list.forEachIndexed { index, b -> bundles.getOrNull(index)?.takeIf { !it.isEmpty }?.let { b.putBundle(Wire.KEY_WIDE, it) } }
    }

    private fun size(feedWide: Bundle, targets: List<Bundle?>): Int {
        val all = Bundle().apply {
            putBundle("f", feedWide)
            targets.forEachIndexed { i, b -> if (b != null) putBundle("t$i", b) }
        }
        val parcel = Parcel.obtain()
        return try {
            all.writeToParcel(parcel, 0)
            parcel.dataSize()
        } finally {
            parcel.recycle()
        }
    }

    /** A Bundle as the wire's plain map (nested Bundles and Bundle lists as maps and lists). */
    @Suppress("DEPRECATION")
    fun toMap(bundle: Bundle): Map<String, Any?> = bundle.keySet().associateWith { key ->
        when (val v = bundle.get(key)) {
            is Bundle -> toMap(v)
            is List<*> -> v.map { if (it is Bundle) toMap(it) else it }
            else -> v
        }
    }

    /** The wire's map as a Bundle, every value with the type the contract gives its key. */
    fun toBundle(map: Map<String, Any?>): Bundle = Bundle().apply {
        map.forEach { (key, value) ->
            when (value) {
                null -> Unit
                is String -> putString(key, value)
                is CharSequence -> putCharSequence(key, value)
                is Boolean -> putBoolean(key, value)
                is Int -> putInt(key, value)
                is Long -> putLong(key, value)
                is Float -> putFloat(key, value)
                is Double -> putDouble(key, value)
                is FloatArray -> putFloatArray(key, value)
                is IntArray -> putIntArray(key, value)
                is Parcelable -> putParcelable(key, value)
                is Map<*, *> -> {
                    @Suppress("UNCHECKED_CAST")
                    putBundle(key, toBundle(value as Map<String, Any?>))
                }
                is List<*> -> when {
                    value.all { it is String } -> putStringArrayList(key, ArrayList(value.map { it as String }))
                    else -> putParcelableArrayList(
                        key,
                        ArrayList(
                            value.mapNotNull {
                                @Suppress("UNCHECKED_CAST")
                                (it as? Map<String, Any?>)?.let { m -> toBundle(m) }
                            },
                        ),
                    )
                }
                else -> Unit
            }
        }
    }
}
