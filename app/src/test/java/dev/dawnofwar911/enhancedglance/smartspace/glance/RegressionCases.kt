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

package dev.dawnofwar911.enhancedglance.smartspace.glance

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
import org.junit.Assert.assertTrue
import org.junit.Assert.fail

/**
 * Enhanced Glance's table-driven regression cases (app/src/test/resources/cases/\*.json): each
 * case's inputs run through Enhanced Glance's own code and must give its "expect". The cases began
 * as a shared fixture with Origami; Origami's built-in Glance is gone, so they are Enhanced
 * Glance's own now. Change a case only together with the code it covers.
 */
object RegressionCases {

    fun load(name: String): JsonObject {
        val stream = RegressionCases::class.java.classLoader?.getResourceAsStream("cases/$name")
            ?: error("Cases $name are not on the test classpath (app/src/test/resources/cases)")
        return Json.parseToJsonElement(stream.bufferedReader(Charsets.UTF_8).use { it.readText() }).jsonObject
    }

    /**
     * Runs every case of [file]'s [sections] through its function and fails listing each case that
     * answered differently from its "expect".
     */
    fun check(file: String, vararg sections: Pair<String, (JsonObject) -> JsonElement>) {
        val table = RegressionCases.load(file)
        val failures = mutableListOf<String>()
        var count = 0
        for ((section, run) in sections) {
            val cases = table[section]?.jsonArray ?: error("$file has no \"$section\" section")
            cases.forEachIndexed { i, element ->
                val case = element.jsonObject
                val expected = case["expect"] ?: error("$file $section[$i] has no \"expect\"")
                val actual = runCatching { run(case) }.getOrElse { e -> failures += "$section[$i] threw $e"; return@forEachIndexed }
                count++
                if (actual != expected) {
                    val label = (case["name"] ?: case["text"] ?: case["packageName"])?.toString() ?: "#$i"
                    failures += "$section[$i] $label: expected $expected, got $actual"
                }
            }
        }
        println("cases: $file ${sections.joinToString { it.first }}: $count cases checked, ${failures.size} differ")
        if (failures.isNotEmpty()) fail("$file: ${failures.size} case(s) differ:\n" + failures.joinToString("\n"))
        assertTrue("$file has no cases", count > 0)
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
