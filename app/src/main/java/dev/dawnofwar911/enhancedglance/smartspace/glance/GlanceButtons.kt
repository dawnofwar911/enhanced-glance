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
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.smartspace.provider.NowPlayingProvider
import dev.dawnofwar911.enhancedglance.smartspace.provider.SmartspaceProvider
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Fold Launcher: a small button on a posted At a Glance card (action1_* / action2_* extras, see
 * docs/GLANCE_API.md). Pressing it POSTs to [url] in the background; no browser opens.
 *
 * [url] is null for an inert button, as in Preview cards: it draws but does nothing.
 *
 * [homeAssistant] is set instead of [url] on the house Now Playing cards: a media_player service
 * call to the user's own Home Assistant (see [GlanceHomeAssistant]).
 *
 * Enhanced Glance: a widget button opens GlanceButtonActivity (no UI of its own), which asks
 * first when [confirm] is set (Origami's dialog) and then calls [GlanceButtons.press].
 */
data class GlanceButton(
    val label: String,
    val url: String?,
    val confirm: Boolean,
    val homeAssistant: GlanceHomeAssistant.Call? = null,
    /** Set instead of [url] on a house Now Playing card from a Google Cast receiver ([GlanceCast]). */
    val cast: GlanceCast.Call? = null,
    /**
     * Enhanced Glance: set instead of [url] on the phone's own Now Playing card: Play, Pause or
     * Next on the media session it shows ([MediaCall]).
     */
    val media: MediaCall? = null,
    /**
     * Enhanced Glance: set instead of [url] on a phone timer's card: one of its clock app's own
     * notification actions (Stop, Pause, Resume, Cancel...), fired by [PhoneTimerActions].
     */
    val timer: TimerCall? = null,
    /** Enhanced Glance: the button to press (a ringing timer's Stop): drawn with more weight. */
    val primary: Boolean = false,
) {
    /** Enhanced Glance: a press on the phone's own media session (by its app's package). */
    data class MediaCall(val packageName: String, val command: GlanceCast.Command)

    /**
     * Enhanced Glance: the clock app notification [notificationKey]'s action [actionIndex], titled
     * [actionTitle], picked for [role]. Looked up again when pressed (TimerActions.resolve), so a
     * timer that moved on never fires the wrong action. [opensActivity]: its PendingIntent opens
     * an activity, so a widget press goes through GlanceButtonActivity (allowed to start one).
     */
    data class TimerCall(
        val notificationKey: String,
        val role: TimerActions.Role,
        val actionIndex: Int,
        val actionTitle: String,
        val opensActivity: Boolean = false,
    )
}

object GlanceButtons {
    const val MAX_BUTTONS = 2
    const val MAX_LABEL = 20
    const val MAX_URL = 2048
    private const val TIMEOUT_MS = 10_000
    private const val DEBOUNCE_MS = 1_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Urls with a request in flight, and when each button was last pressed, for debouncing. */
    private val inFlight = mutableSetOf<String>()
    private var lastPressKey: String? = null
    private var lastPressAt = 0L

    /**
     * A tap on a button, once confirmed when it asks to be (the caller shows the dialog and passes
     * [confirmed]). Must run on the main thread.
     */
    fun press(context: Context, button: GlanceButton, confirmed: Boolean = false) {
        button.timer?.let { call ->
            runCatching { PhoneTimerActions.press(context, call) }
                .onFailure { Log.w(PhoneTimerActions.TAG, "Timer button failed", it) }
            return
        }
        button.media?.let { call ->
            runCatching {
                SmartspaceProvider.get(context.applicationContext).source<NowPlayingProvider>()?.press(call)
            }.onFailure { Log.w(GlanceCast.TAG, "Media button failed", it) }
            return
        }
        button.cast?.let { call ->
            runCatching { GlanceCast.press(context, call) }
                .onFailure { Log.w(GlanceCast.TAG, "Cast button failed", it) }
            return
        }
        button.homeAssistant?.let { call ->
            runCatching { GlanceHomeAssistant.press(context, call) }
                .onFailure { Log.w(GlanceHomeAssistant.TAG, "Home Assistant button failed", it) }
            return
        }
        val url = button.url ?: return
        val now = SystemClock.elapsedRealtime()
        val key = "${button.label}\u0000$url"
        if (key == lastPressKey && now - lastPressAt < DEBOUNCE_MS) return
        lastPressKey = key
        lastPressAt = now
        if (url in inFlight) return
        // Never send without the confirmation the sender asked for.
        if (button.confirm && !confirmed) return
        send(context, url)
    }

    private fun send(context: Context, url: String) {
        if (!inFlight.add(url)) return
        val app = context.applicationContext
        scope.launch {
            val result = withContext(Dispatchers.IO) { post(url) }
            inFlight.remove(url)
            val message = when {
                result -> R.string.glance_button_done
                isHomeAssistant(url) -> R.string.glance_button_failed_home_assistant
                else -> R.string.glance_button_failed
            }
            Toast.makeText(app, message, Toast.LENGTH_SHORT).show()
        }
    }

    /** True on a 2xx answer. */
    private fun post(url: String): Boolean = runCatching {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            val body = "{}".toByteArray()
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
            val code = connection.responseCode
            if (code !in 200..299) Log.w(GlanceApi.TAG, "Button POST answered $code")
            code in 200..299
        } finally {
            connection.disconnect()
        }
    }.getOrElse {
        Log.w(GlanceApi.TAG, "Button POST failed", it)
        false
    }

    private fun isHomeAssistant(url: String): Boolean {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
        return host.endsWith("nabu.casa") || uri.path.orEmpty().startsWith("/api/webhook/")
    }

    /** Reads action1_* and action2_* from a GLANCE_POST broadcast. Bad buttons are dropped, logged. */
    fun from(extras: Bundle): List<GlanceButton> = (1..MAX_BUTTONS).mapNotNull { n ->
        val label = extras.text("action${n}_label")?.take(MAX_LABEL)
        val rawUrl = extras.text("action${n}_url")
        when {
            label.isNullOrBlank() && rawUrl.isNullOrBlank() -> null
            label.isNullOrBlank() -> {
                Log.d(GlanceApi.TAG, "Ignoring action$n: no label")
                null
            }
            rawUrl.isNullOrBlank() || !isHttps(rawUrl) || rawUrl.length > MAX_URL -> {
                Log.w(GlanceApi.TAG, "Ignoring action$n: the url must be https")
                null
            }
            else -> GlanceButton(label = label, url = rawUrl, confirm = extras.flag("action${n}_confirm"))
        }
    }

    fun isHttps(url: String): Boolean {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        return uri.scheme?.lowercase(Locale.ROOT) == "https" && !uri.host.isNullOrBlank()
    }

    fun toJson(buttons: List<GlanceButton>): JSONArray = JSONArray().also { array ->
        buttons.forEach { b ->
            array.put(JSONObject().put("label", b.label).putOpt("url", b.url).put("confirm", b.confirm))
        }
    }

    fun fromJson(array: JSONArray?): List<GlanceButton> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val label = o.optString("label").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val url = o.optString("url").takeIf { o.has("url") && isHttps(it) } ?: return@mapNotNull null
            GlanceButton(label = label, url = url, confirm = o.optBoolean("confirm", false))
        }.take(MAX_BUTTONS)
    }

    @Suppress("DEPRECATION")
    private fun Bundle.text(key: String): String? = get(key)?.toString()?.trim()

    @Suppress("DEPRECATION")
    private fun Bundle.flag(key: String): Boolean = when (val v = get(key)) {
        is Boolean -> v
        is Number -> v.toInt() != 0
        is String -> v.trim().lowercase(Locale.ROOT) in setOf("true", "1", "yes", "on")
        else -> false
    }
}
