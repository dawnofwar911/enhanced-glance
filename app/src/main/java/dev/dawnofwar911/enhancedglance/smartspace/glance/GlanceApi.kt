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

import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.util.Log
import java.security.SecureRandom
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import dev.dawnofwar911.core.protocol.GlancePost

/**
 * Fold Launcher: the open At a Glance cards API. Other apps (Tasker, Home Assistant, …) post
 * and remove cards with a broadcast; see docs/GLANCE_API.md for the contract.
 *
 * Two ways in, each its own receiver:
 * - [GlancePostReceiver] is protected by the launcher's dangerous POST_GLANCE permission. Only an
 *   app that declares it and that the user granted it to can reach it.
 * - [GlanceOpenPostReceiver] is open, but takes a broadcast only when the user turned on
 *   "Allow apps to post" and the broadcast carries the user's key (or, on Android 14+, comes from
 *   an app on the trusted list that shared its identity). This is the one Tasker and Home
 *   Assistant can use, since neither can hold another app's custom permission.
 *
 * The key: only this app's own key works. The cards API lives here alone; a launcher no longer
 * hands over a key of its own (set_host_key was removed, and [GlanceHostKeyMigration] clears any
 * launcher key stored before).
 */
object GlanceApi {
    // Origami's action names, accepted as they are so existing Tasker / Home Assistant setups only
    // need the package changed.
    const val ACTION_POST = GlancePost.ACTION_POST
    const val ACTION_REMOVE = GlancePost.ACTION_REMOVE

    // Enhanced Glance's own names; same extras.
    const val ACTION_POST_APP = "dev.dawnofwar911.enhancedglance.action.GLANCE_POST"
    const val ACTION_REMOVE_APP = "dev.dawnofwar911.enhancedglance.action.GLANCE_REMOVE"

    fun isPost(action: String?) = action == ACTION_POST || action == ACTION_POST_APP
    fun isRemove(action: String?) = action == ACTION_REMOVE || action == ACTION_REMOVE_APP
    const val PERMISSION_SUFFIX = ".permission.POST_GLANCE"

    const val EXTRA_ID = "id"
    const val EXTRA_TITLE = "title"
    const val EXTRA_SUBTITLE = "subtitle"
    const val EXTRA_ICON = "icon"
    const val EXTRA_PRIORITY = "priority"
    const val EXTRA_EXPIRES_IN_S = "expires_in_s"
    const val EXTRA_TAP_URI = "tap_uri"
    const val EXTRA_KEY = "key"

    // Enhanced Glance: a TV's (or any player's) Now Playing report, kind:media (PostedMedia).
    const val EXTRA_KIND = "kind"
    const val KIND_MEDIA = "media"
    const val EXTRA_MEDIA_STATE = "media_state"
    const val EXTRA_MEDIA_APP = "media_app"
    const val EXTRA_MEDIA_APP_ID = "media_app_id"
    const val EXTRA_MEDIA_TITLE = "media_title"
    const val EXTRA_MEDIA_ARTIST = "media_artist"
    const val EXTRA_MEDIA_SOURCE = "media_source"
    const val EXTRA_MEDIA_DEVICE = "media_device"
    const val EXTRA_MEDIA_VOLUME = "media_volume"
    const val EXTRA_MEDIA_MUTED = "media_muted"
    const val EXTRA_MEDIA_SINCE_S = "media_since_s"
    const val EXTRA_MEDIA_OPEN = "media_open"
    const val MAX_MEDIA_TEXT = 120

    const val SCORE_LOW = 2f
    const val SCORE_NORMAL = 6f
    const val SCORE_HIGH = 10.3f

    const val MAX_CARDS = 10
    const val MAX_ID = 64
    const val MAX_TITLE = 60
    const val MAX_SUBTITLE = 80
    const val MAX_EXPIRES_S = 7L * 24 * 60 * 60

    /** Icon names a sender may use; anything else gets the generic card icon. */
    val ICON_NAMES = listOf("info", "event", "timer", "flight", "parcel", "alarm", "headphones", "ticket", "home", "bell")

    data class Card(
        val id: String,
        val title: String,
        val subtitle: String?,
        val icon: String?,
        val score: Float,
        /** Epoch millis, or null to stay until removed. */
        val expiresAt: Long?,
        val tapUri: String?,
        val postedAt: Long,
        /** Up to two buttons (action1_* / action2_*) that POST to an https url. */
        val buttons: List<GlanceButton> = emptyList(),
        /**
         * Who posted it ([GlancePostPolicy]): "key", "permission", or the trusted package that
         * sent it ("launcher" on a card Origami relayed before set_host_key was removed). Null for
         * cards stored before this.
         */
        val source: String? = null,
        /** Enhanced Glance: set on a kind:media card; it shows as a Now Playing card, not a posted one. */
        val media: PostedMedia? = null,
    )

    fun scoreFor(priority: String?): Float = when (priority?.trim()?.lowercase()) {
        "low" -> SCORE_LOW
        "high" -> SCORE_HIGH
        else -> SCORE_NORMAL
    }

    /** Reads a card from a GLANCE_POST broadcast's extras, or null with the reason logged. */
    fun cardFrom(extras: Bundle?, now: Long): Card? {
        if (extras == null) return null
        val id = extras.text(EXTRA_ID)?.take(MAX_ID)
        val media = if (extras.text(EXTRA_KIND)?.lowercase() == KIND_MEDIA) mediaFrom(extras) else null
        // A media card needs no title of its own: its title is what's playing.
        val title = (extras.text(EXTRA_TITLE) ?: media?.let { it.title ?: it.app ?: it.device ?: KIND_MEDIA })?.take(MAX_TITLE)
        if (id.isNullOrBlank() || title.isNullOrBlank()) {
            Log.d(TAG, "GLANCE_POST needs both id and title")
            return null
        }
        val expiresIn = extras.number(EXTRA_EXPIRES_IN_S)?.coerceIn(1, MAX_EXPIRES_S)
        return Card(
            id = id,
            title = title,
            subtitle = extras.text(EXTRA_SUBTITLE)?.take(MAX_SUBTITLE)?.takeIf { it.isNotBlank() },
            icon = extras.text(EXTRA_ICON)?.lowercase()?.takeIf { it in ICON_NAMES },
            score = scoreFor(extras.text(EXTRA_PRIORITY)),
            expiresAt = expiresIn?.let { now + it * 1000 },
            tapUri = extras.text(EXTRA_TAP_URI)?.takeIf { it.isNotBlank() },
            postedAt = now,
            buttons = GlanceButtons.from(extras),
            media = media,
        )
    }

    /** The media_* extras of a kind:media card. Volume is 0..1 (0..100 is read as a percentage). */
    private fun mediaFrom(extras: Bundle): PostedMedia {
        fun t(key: String) = extras.text(key)?.take(MAX_MEDIA_TEXT)?.takeIf { it.isNotBlank() && it != "None" && it != "null" }
        val volume = extras.text(EXTRA_MEDIA_VOLUME)?.toDoubleOrNull()?.let { if (it > 1.0) it / 100.0 else it }?.coerceIn(0.0, 1.0)
        return PostedMedia(
            device = t(EXTRA_MEDIA_DEVICE),
            state = t(EXTRA_MEDIA_STATE)?.lowercase() ?: "on",
            app = t(EXTRA_MEDIA_APP),
            appId = t(EXTRA_MEDIA_APP_ID),
            title = t(EXTRA_MEDIA_TITLE),
            artist = t(EXTRA_MEDIA_ARTIST),
            source = t(EXTRA_MEDIA_SOURCE),
            volume = volume,
            muted = extras.text(EXTRA_MEDIA_MUTED)?.lowercase() in setOf("true", "1", "yes", "on"),
            since = extras.number(EXTRA_MEDIA_SINCE_S)?.takeIf { it > 0 }?.let { it * 1000 },
            open = t(EXTRA_MEDIA_OPEN)?.takeIf { PACKAGE_NAME.matches(it) },
        )
    }

    private val PACKAGE_NAME = Regex("""[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+""")

    fun mediaToJson(m: PostedMedia): JSONObject = JSONObject()
        .putOpt("device", m.device)
        .put("state", m.state)
        .putOpt("app", m.app)
        .putOpt("appId", m.appId)
        .putOpt("title", m.title)
        .putOpt("artist", m.artist)
        .putOpt("source", m.source)
        .putOpt("volume", m.volume)
        .put("muted", m.muted)
        .putOpt("since", m.since)
        .putOpt("open", m.open)

    fun mediaFromJson(o: JSONObject?): PostedMedia? {
        if (o == null) return null
        fun s(k: String) = if (o.has(k) && !o.isNull(k)) o.optString(k) else null
        return PostedMedia(
            device = s("device"),
            state = s("state") ?: "on",
            app = s("app"),
            appId = s("appId"),
            title = s("title"),
            artist = s("artist"),
            source = s("source"),
            volume = if (o.has("volume")) o.optDouble("volume") else null,
            muted = o.optBoolean("muted", false),
            since = if (o.has("since")) o.optLong("since") else null,
            open = s("open"),
        )
    }

    // Tasker and Home Assistant send numbers as Int, Long or String; accept them all.
    @Suppress("DEPRECATION")
    private fun Bundle.text(key: String): String? = get(key)?.toString()?.trim()

    @Suppress("DEPRECATION")
    private fun Bundle.number(key: String): Long? = when (val v = get(key)) {
        is Number -> v.toLong()
        is String -> v.trim().toDoubleOrNull()?.toLong()
        else -> null
    }

    const val TAG = "GlanceApi"
}

/**
 * Fold Launcher: the cards other apps posted, kept in SharedPreferences so they survive a
 * restart until they expire or are removed. Also holds the open receiver's settings, which the
 * receiver must read synchronously.
 */
class GlanceCardStore private constructor(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    init {
        // Once, on upgrade: forget any launcher key (set_host_key) and its trust answers.
        GlanceHostKeyMigration.migrate(prefs) {
            context.deleteSharedPreferences(GlanceHostKeyMigration.TRUST_FILE)
        }
    }

    private val _cards = MutableStateFlow(load())
    val cards: StateFlow<List<GlanceApi.Card>> = _cards.asStateFlow()

    private val _allowOpen = MutableStateFlow(prefs.getBoolean(KEY_ALLOW_OPEN, false))
    val allowOpen: StateFlow<Boolean> = _allowOpen.asStateFlow()

    private val _trusted = MutableStateFlow(prefs.getString(KEY_TRUSTED, "").orEmpty())
    val trustedPackages: StateFlow<String> = _trusted.asStateFlow()

    private val _key = MutableStateFlow(prefs.getString(KEY_KEY, null) ?: newKey().also { saveKey(it) })
    val key: StateFlow<String> = _key.asStateFlow()

    @Synchronized
    fun post(card: GlanceApi.Card) {
        val kept = _cards.value.filter { it.id != card.id && !it.expired(card.postedAt) }
        // Newest wins when full.
        save((kept + card).takeLast(GlanceApi.MAX_CARDS))
    }

    @Synchronized
    fun remove(id: String) {
        save(_cards.value.filter { it.id != id })
    }

    @Synchronized
    fun clear() = save(emptyList())

    @Synchronized
    fun pruneExpired(now: Long) {
        val live = _cards.value.filter { !it.expired(now) }
        if (live.size != _cards.value.size) save(live)
    }

    fun setAllowOpen(allow: Boolean) {
        prefs.edit().putBoolean(KEY_ALLOW_OPEN, allow).apply()
        _allowOpen.value = allow
    }

    fun setTrustedPackages(value: String) {
        val cleaned = trustedSet(value).joinToString(", ")
        prefs.edit().putString(KEY_TRUSTED, cleaned).apply()
        _trusted.value = cleaned
    }

    fun trustedSet(value: String = _trusted.value): Set<String> = value.split(',', ' ', '\n')
        .map { it.trim() }
        .filter { PACKAGE_NAME.matches(it) }
        .toSet()

    fun regenerateKey() {
        val key = newKey()
        saveKey(key)
        _key.value = key
    }

    /** Puts back a key from an encrypted backup; false (and nothing changed) when it doesn't look like one. */
    fun restoreKey(key: String): Boolean {
        val k = key.trim()
        if (!KEY_SHAPE.matches(k)) return false
        saveKey(k)
        _key.value = k
        return true
    }

    private fun saveKey(key: String) {
        prefs.edit().putString(KEY_KEY, key).apply()
    }

    private fun GlanceApi.Card.expired(now: Long) = expiresAt != null && expiresAt <= now

    private fun save(cards: List<GlanceApi.Card>) {
        val array = JSONArray()
        cards.forEach { c ->
            array.put(
                JSONObject()
                    .put("id", c.id)
                    .put("title", c.title)
                    .putOpt("subtitle", c.subtitle)
                    .putOpt("icon", c.icon)
                    .put("score", c.score.toDouble())
                    .putOpt("expiresAt", c.expiresAt)
                    .putOpt("tapUri", c.tapUri)
                    .put("postedAt", c.postedAt)
                    .putOpt("source", c.source)
                    .apply { if (c.buttons.isNotEmpty()) put("buttons", GlanceButtons.toJson(c.buttons)) }
                    .apply { c.media?.let { put("media", GlanceApi.mediaToJson(it)) } },
            )
        }
        prefs.edit().putString(KEY_CARDS, array.toString()).apply()
        _cards.value = cards
    }

    private fun load(): List<GlanceApi.Card> = runCatching {
        val array = JSONArray(prefs.getString(KEY_CARDS, "[]"))
        (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            GlanceApi.Card(
                id = o.getString("id"),
                title = o.getString("title"),
                subtitle = o.optString("subtitle").takeIf { o.has("subtitle") },
                icon = o.optString("icon").takeIf { o.has("icon") },
                score = o.getDouble("score").toFloat(),
                expiresAt = if (o.has("expiresAt")) o.getLong("expiresAt") else null,
                tapUri = o.optString("tapUri").takeIf { o.has("tapUri") },
                postedAt = o.getLong("postedAt"),
                buttons = GlanceButtons.fromJson(o.optJSONArray("buttons")),
                source = o.optString("source").takeIf { o.has("source") },
                media = GlanceApi.mediaFromJson(o.optJSONObject("media")),
            )
        }
    }.getOrElse {
        Log.w(GlanceApi.TAG, "Dropping unreadable posted cards", it)
        emptyList()
    }

    companion object {
        internal const val FILE = "glance_api"
        private const val KEY_CARDS = "cards"
        private const val KEY_ALLOW_OPEN = "allow_open"
        private const val KEY_TRUSTED = "trusted_packages"
        private const val KEY_KEY = "key"
        private val KEY_SHAPE = Regex("[a-z0-9-]{8,128}")
        private val PACKAGE_NAME = Regex("""[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+""")

        @Volatile private var instance: GlanceCardStore? = null

        fun get(context: Context): GlanceCardStore = instance ?: synchronized(this) {
            instance ?: GlanceCardStore(context.applicationContext).also { instance = it }
        }

        /** 20 characters from an unambiguous alphabet, grouped for reading: "k7mq-…". */
        fun newKey(): String {
            val alphabet = "abcdefghjkmnpqrstuvwxyz23456789"
            val random = SecureRandom()
            return (1..4).joinToString("-") { buildString { repeat(5) { append(alphabet[random.nextInt(alphabet.length)]) } } }
        }
    }
}
