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

package dev.dawnofwar911.enhancedglance.parity

import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceNotices
import dev.dawnofwar911.enhancedglance.smartspace.glance.NowPlayingMatch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Runs Origami's shared golden fixtures (Origami fold/parity/fixtures, copied byte for byte to
 * app/src/test/resources; see docs/PARITY.md) through Enhanced Glance's own code. Ported from
 * Origami's fold/parity/test/app/lawnchair/parity/ParityFixtures.kt (PR #36, f509d02) with the
 * package renamed and the feed ranker section dropped (it lives in Enhanced Feed).
 */
object ParityFixtures {

    fun load(name: String): JsonObject {
        val stream = ParityFixtures::class.java.classLoader?.getResourceAsStream(name)
            ?: error("Fixture $name is not on the test classpath (app/src/test/resources)")
        return Json.parseToJsonElement(stream.bufferedReader(Charsets.UTF_8).use { it.readText() }).jsonObject
    }

    // ---- glance_notices.json ----

    fun walletAppName(case: JsonObject): JsonElement =
        GlanceNotices.walletAppName(case.str("packageName")!!).json()

    fun classifyWallet(case: JsonObject): JsonElement {
        val n = case.obj("notice")
        val decision = GlanceNotices.classifyWallet(
            GlanceNotices.WalletNotice(
                packageName = n.str("packageName")!!,
                title = n.str("title").orEmpty(),
                text = n.str("text").orEmpty(),
                category = n.str("category"),
                channelId = n.str("channelId"),
                channelName = n.str("channelName"),
                ongoing = n.bool("ongoing"),
            ),
        )
        return JsonObject(mapOf("kind" to decision.kind?.name.json(), "reason" to decision.reason.json()))
    }

    fun flightCodeIn(case: JsonObject): JsonElement = GlanceNotices.flightCodeIn(case.str("text")!!).json()

    fun parcelState(case: JsonObject): JsonElement = GlanceNotices.parcelState(case.str("text")!!)?.name.json()

    // ---- now_playing_match.json ----

    fun sameTrack(case: JsonObject): JsonElement = JsonPrimitive(
        NowPlayingMatch.sameTrack(case.str("phoneTitle"), case.str("phoneArtist"), case.str("title"), case.str("artist")),
    )

    fun why(case: JsonObject): JsonElement {
        val s = case.obj("session")
        val h = case.obj("house")
        val session = NowPlayingMatch.Session(
            title = s.str("title"),
            artist = s.str("artist"),
            packageName = s.str("packageName"),
            apps = s.strings("apps"),
            remote = s.bool("remote"),
            extras = s.strings("extras"),
        )
        return NowPlayingMatch.why(
            session,
            title = h.str("title"),
            artist = h.str("artist"),
            app = h.str("app"),
            device = h.str("device").orEmpty(),
            playing = h.bool("playing"),
            playingCount = case["playingCount"]!!.jsonPrimitive.longOrNull!!.toInt(),
        ).json()
    }

    // ---- helpers ----

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    private fun JsonObject.bool(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull ?: false
    private fun JsonObject.obj(key: String): JsonObject = this[key]?.jsonObject ?: JsonObject(emptyMap())
    private fun JsonObject.strings(key: String): List<String> =
        (this[key] as? JsonArray)?.map { it.jsonPrimitive.content } ?: emptyList()
    private fun String?.json(): JsonElement = if (this == null) JsonNull else JsonPrimitive(this)
}
