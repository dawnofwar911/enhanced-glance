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

import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/*
 * F1 live tracker core: small JSON and time helpers. Pure Kotlin (no Android), so the whole
 * f1.core package can move to origami-core unchanged.
 */

internal val F1JsonFormat = Json { ignoreUnknownKeys = true; isLenient = true }

fun parseJson(text: String): JsonElement = F1JsonFormat.parseToJsonElement(text)

internal fun JsonElement?.obj(): JsonObject? = this as? JsonObject
internal fun JsonElement?.arr(): JsonArray? = this as? JsonArray
internal operator fun JsonElement?.get(key: String): JsonElement? = (this as? JsonObject)?.get(key)

/** A primitive as text ("12", "+1.234", "true"); null for JSON null, objects and arrays. */
internal fun JsonElement?.str(): String? {
    val p = this as? JsonPrimitive ?: return null
    if (p is JsonNull) return null
    return p.content
}

internal fun JsonElement?.int(): Int? {
    val p = this as? JsonPrimitive ?: return null
    if (p is JsonNull) return null
    return p.intOrNull ?: p.doubleOrNull?.toInt() ?: p.content.trim().toIntOrNull()
}

internal fun JsonElement?.long(): Long? {
    val p = this as? JsonPrimitive ?: return null
    if (p is JsonNull) return null
    return p.longOrNull ?: p.content.trim().toLongOrNull()
}

internal fun JsonElement?.dbl(): Double? {
    val p = this as? JsonPrimitive ?: return null
    if (p is JsonNull) return null
    return p.doubleOrNull ?: p.content.trim().toDoubleOrNull()
}

internal fun JsonElement?.bool(): Boolean? {
    val p = this as? JsonPrimitive ?: return null
    if (p is JsonNull) return null
    return p.booleanOrNull
}

/** The children of an object or an array (F1's feed turns arrays into index-keyed objects). */
internal fun JsonElement?.children(): List<JsonElement> = when (this) {
    is JsonArray -> this.toList()
    is JsonObject -> this.entries.sortedBy { it.key.toIntOrNull() ?: Int.MAX_VALUE }.map { it.value }
    else -> emptyList()
}

internal fun jsonOf(vararg pairs: Pair<String, Any?>): JsonObject = JsonObject(
    pairs.mapNotNull { (k, v) -> toJson(v)?.let { k to it } }.toMap(),
)

internal fun toJson(v: Any?): JsonElement? = when (v) {
    null -> null
    is JsonElement -> v
    is String -> JsonPrimitive(v)
    is Number -> JsonPrimitive(v)
    is Boolean -> JsonPrimitive(v)
    is Map<*, *> -> JsonObject(v.entries.mapNotNull { (k, value) -> toJson(value)?.let { k.toString() to it } }.toMap())
    is List<*> -> JsonArray(v.mapNotNull { toJson(it) })
    else -> JsonPrimitive(v.toString())
}

/** Times as the feeds write them. */
object F1Time {
    private val MANGLED = DateTimeFormatter.ofPattern("EEE yyyy-MM-dd h:mm a", Locale.US)

    /**
     * Epoch millis for "2026-12-06T13:03:31.436Z", "2026-12-06T13:03:31+00:00",
     * "2026-12-06 13:03:31.436000+00:00" (OpenF1 CSV), "2026-12-06T13:03:31" (no zone: UTC, as the
     * live timing feed writes its Utc fields), and "Sun 2026-12-06 1:03 PM GMT (UTC+00:00)" (how
     * some captured fixtures were rewritten, minute precision). Null when it isn't a time.
     */
    fun parse(text: String?): Long? {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return null
        runCatching { return Instant.parse(t).toEpochMilli() }
        val iso = t.replace(' ', 'T')
        runCatching { return OffsetDateTime.parse(iso).toInstant().toEpochMilli() }
        runCatching { return LocalDateTime.parse(iso).toInstant(ZoneOffset.UTC).toEpochMilli() }
        // "Sun 2026-12-06 1:03 PM GMT (UTC+00:00)"
        val m = Regex("""^(\w{3} \d{4}-\d{2}-\d{2} \d{1,2}:\d{2} [AP]M) \S+ \(UTC([+-]\d{2}):(\d{2})\)$""").find(t)
        if (m != null) {
            return runCatching {
                val local = LocalDateTime.parse(m.groupValues[1], MANGLED)
                val sign = if (m.groupValues[2].startsWith("-")) -1 else 1
                val offset = ZoneOffset.ofHoursMinutes(m.groupValues[2].toInt(), sign * m.groupValues[3].toInt())
                local.toInstant(offset).toEpochMilli()
            }.getOrNull()
        }
        return null
    }

    /** "1:27.949" or "87.949" → 87.949 s; null for blanks and anything else. */
    fun lapSeconds(text: String?): Double? {
        val t = text?.trim()?.removePrefix("+").orEmpty()
        if (t.isEmpty()) return null
        val parts = t.split(':')
        return runCatching {
            when (parts.size) {
                1 -> parts[0].toDouble()
                2 -> parts[0].toInt() * 60 + parts[1].toDouble()
                3 -> parts[0].toInt() * 3600 + parts[1].toInt() * 60 + parts[2].toDouble()
                else -> null
            }
        }.getOrNull()
    }

    /** 87.949 → "1:27.949"; 27.5 → "27.500". */
    fun formatLap(seconds: Double): String {
        val totalMs = Math.round(seconds * 1000)
        val minutes = totalMs / 60_000
        val rest = totalMs % 60_000
        val secs = String.format(Locale.US, "%06.3f", rest / 1000.0)
        return if (minutes > 0) "$minutes:$secs" else String.format(Locale.US, "%.3f", rest / 1000.0)
    }

    /** A gap in seconds as the timing feed writes it: "+1.234". */
    fun formatGap(seconds: Double): String = "+" + String.format(Locale.US, "%.3f", seconds)
}
