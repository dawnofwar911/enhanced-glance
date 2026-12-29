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

package dev.dawnofwar911.enhancedglance.f1

import dev.dawnofwar911.enhancedglance.f1.core.F1Time
import dev.dawnofwar911.enhancedglance.f1.core.FeedUpdate
import dev.dawnofwar911.enhancedglance.f1.core.OpenF1
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Request

/**
 * The fallback when live timing's socket won't hold: polls OpenF1 for the latest session and
 * turns its rows into the same updates ([OpenF1.Converter]). The first poll reads everything
 * (so the grid and pit counts are right); later polls only rows newer than the last seen,
 * laps from three minutes back (a lap row gets its time when it ends). Updates dated in the
 * future (a car leaving the pits) wait for their time.
 */
class F1OpenF1Poller {
    private var session: OpenF1.SessionRef? = null
    private var converter = OpenF1.Converter()
    private val since = HashMap<String, Long>()
    private val seen = HashSet<String>()
    private val pending = ArrayList<FeedUpdate>()

    val sessionKey: String? get() = session?.key

    /** One poll: the updates to apply now. Throws when OpenF1 can't be reached. */
    suspend fun poll(meeting: String? = null): List<FeedUpdate> {
        val now = System.currentTimeMillis()
        val out = ArrayList<FeedUpdate>()
        val ref = OpenF1.parseSession(get(OpenF1.sessionUrl()))
        if (ref != null && ref.key != session?.key) {
            session = ref
            converter = OpenF1.Converter()
            since.clear()
            seen.clear()
            pending.clear()
            out += converter.session(ref, meeting)
        }
        val key = session?.key ?: return emptyList()
        for (endpoint in OpenF1.ENDPOINTS) {
            val from = since[endpoint]?.let { if (endpoint == "laps") it - LAP_LOOKBACK_MS else it }
            val rows = OpenF1.rows(get(OpenF1.url(endpoint, key, from))).filter { fresh(endpoint, it) }
            rows.mapNotNull { F1Time.parse(dateOf(endpoint, it)) }.maxOrNull()?.let { latest ->
                since[endpoint] = maxOf(since[endpoint] ?: 0L, latest)
            }
            out += converter.convert(endpoint, rows)
        }
        pending += out
        val due = pending.filter { (it.utc ?: 0L) <= now }.sortedBy { it.utc ?: 0L }
        pending.removeAll(due.toSet())
        return due
    }

    /** Pit stops and race control messages are counted, so a row seen twice is skipped. */
    private fun fresh(endpoint: String, row: JsonElement): Boolean {
        if (endpoint != "pit" && endpoint != "race_control") return true
        val o = row as? JsonObject ?: return false
        val id = endpoint + "|" + (o["date"] as? JsonPrimitive)?.content + "|" + (o["driver_number"] as? JsonPrimitive)?.content +
            "|" + (o["message"] as? JsonPrimitive)?.content
        return seen.add(id)
    }

    private fun dateOf(endpoint: String, row: JsonElement): String? =
        ((row as? JsonObject)?.get(if (endpoint == "laps") "date_start" else "date") as? JsonPrimitive)?.content

    /** Straight over OkHttp: polled rows are never worth caching (GlanceNet keeps every body in memory). */
    private suspend fun get(url: String): String = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("OpenF1 HTTP ${response.code}")
            response.body.string()
        }
    }

    private val client = F1SignalRClient.shared.newBuilder().callTimeout(30, TimeUnit.SECONDS).build()

    private companion object {
        const val LAP_LOOKBACK_MS = 3 * 60_000L
        const val USER_AGENT = "EnhancedGlance/1 (+https://github.com/dawnofwar911/enhanced-glance)"
    }
}
