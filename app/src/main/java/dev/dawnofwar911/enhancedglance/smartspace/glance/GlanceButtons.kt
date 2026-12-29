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

import android.net.Uri
import android.os.Bundle
import android.util.Log
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * Fold Launcher: a small button on a posted At a Glance card (action1_* / action2_* extras, see
 * docs/GLANCE_API.md). Pressing it POSTs to [url] in the background; no browser opens.
 *
 * [url] is null for an inert button, as in Preview cards: it draws but does nothing.
 *
 * Enhanced Glance: buttons are read and stored exactly as in Origami so a posted card keeps them,
 * but the widget doesn't draw them yet (pressing needs a confirm dialog and a background POST,
 * planned with the house sources). Origami's Home Assistant and Cast calls are not ported.
 */
data class GlanceButton(
    val label: String,
    val url: String?,
    val confirm: Boolean,
)

object GlanceButtons {
    const val MAX_BUTTONS = 2
    const val MAX_LABEL = 20
    const val MAX_URL = 2048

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
