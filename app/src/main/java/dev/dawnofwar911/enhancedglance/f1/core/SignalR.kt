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

package dev.dawnofwar911.enhancedglance.f1.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** One `[topic, patch, utc]` from the feed (or made from OpenF1 rows, or replayed). */
data class FeedUpdate(val topic: String, val patch: JsonElement, val utc: Long? = null)

/**
 * F1 live timing over ASP.NET SignalR Core, JSON protocol, no sign-in:
 * 1. POST [NEGOTIATE_URL] → `connectionToken`, plus AWSALB / AWSALBCORS cookies to send on the socket;
 * 2. open `wss://livetiming.formula1.com/signalrcore?id=<token>` ([socketUrl]);
 * 3. send the [handshake] (every record ends with the 0x1E record separator);
 * 4. send [subscribe]: its completion (type 3) carries the full state of every topic;
 * 5. type 1 `feed` invocations carry `[topic, patch, utc]` to merge ([F1Merge]);
 * 6. send [PING] every 15 s; type 7 is a close.
 * The transport (OkHttp on Android) lives outside this package; this is the protocol only.
 */
object SignalR {
    const val RS = '\u001e'
    const val NEGOTIATE_URL = "https://livetiming.formula1.com/signalrcore/negotiate?negotiateVersion=1"
    const val PING_INTERVAL_MS = 15_000L

    /** What the card, alerts and standings read. */
    val TOPICS = listOf(
        "SessionInfo",
        "SessionStatus",
        "TimingData",
        "TimingAppData",
        "DriverList",
        "LapCount",
        "TrackStatus",
        "RaceControlMessages",
        "ExtrapolatedClock",
        "Heartbeat",
    )

    fun socketUrl(connectionToken: String): String =
        "wss://livetiming.formula1.com/signalrcore?id=" + java.net.URLEncoder.encode(connectionToken, "UTF-8")

    /** The connection token from negotiate's answer, or null. */
    fun connectionToken(negotiateBody: String): String? =
        runCatching { parseJson(negotiateBody)["connectionToken"].str() }.getOrNull()?.takeIf { it.isNotBlank() }

    /** "AWSALB=abc; Path=/; ..." headers → "AWSALB=abc; AWSALBCORS=def" for the socket's Cookie header. */
    fun cookieHeader(setCookies: List<String>): String =
        setCookies.mapNotNull { it.substringBefore(';').trim().takeIf { c -> c.contains('=') } }.joinToString("; ")

    fun handshake(): String = """{"protocol":"json","version":1}$RS"""

    fun subscribe(topics: List<String> = TOPICS, invocationId: String = "1"): String {
        val args = JsonArray(listOf(JsonArray(topics.map { JsonPrimitive(it) })))
        val msg = JsonObject(
            mapOf(
                "type" to JsonPrimitive(1),
                "target" to JsonPrimitive("Subscribe"),
                "arguments" to args,
                "invocationId" to JsonPrimitive(invocationId),
            ),
        )
        return msg.toString() + RS
    }

    val PING = """{"type":6}$RS"""

    /** Splits what arrived (possibly several records, possibly a partial one) into whole records and the rest. */
    fun split(buffer: String): Pair<List<String>, String> {
        if (buffer.isEmpty()) return emptyList<String>() to ""
        val parts = buffer.split(RS)
        return parts.dropLast(1).filter { it.isNotBlank() } to parts.last()
    }

    sealed interface Message {
        /** The handshake answer `{}` (or with an error). */
        data class Handshake(val error: String?) : Message
        /** Type 1 invocation; `feed` carries topic updates. */
        data class Invocation(val target: String, val arguments: List<JsonElement>) : Message
        /** Type 3: the Subscribe answer, the full state as an object of topics. */
        data class Completion(val invocationId: String?, val result: JsonObject?, val error: String?) : Message
        data object Ping : Message
        data class Close(val error: String?) : Message
        data class Other(val type: Int?) : Message
    }

    fun parse(record: String): Message? {
        val json = runCatching { parseJson(record) }.getOrNull() as? JsonObject ?: return null
        val type = json["type"].int()
        return when (type) {
            null -> Message.Handshake(json["error"].str())
            1 -> Message.Invocation(json["target"].str().orEmpty(), json["arguments"].arr()?.toList().orEmpty())
            3 -> Message.Completion(json["invocationId"].str(), json["result"].obj(), json["error"].str())
            6 -> Message.Ping
            7 -> Message.Close(json["error"].str())
            else -> Message.Other(type)
        }
    }

    /** The topic updates in a message: a `feed` invocation's `[topic, patch, utc]`. */
    fun updates(message: Message): List<FeedUpdate> {
        if (message !is Message.Invocation || !message.target.equals("feed", ignoreCase = true)) return emptyList()
        val args = message.arguments
        val topic = args.getOrNull(0).str() ?: return emptyList()
        val patch = args.getOrNull(1) ?: return emptyList()
        return listOf(FeedUpdate(topic, patch, F1Time.parse(args.getOrNull(2).str())))
    }
}
