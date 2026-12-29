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

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * The merged live timing state: one JSON value per topic. Not thread-safe; the caller owns it
 * (the Android hub guards it with a lock). Immutable JSON underneath, so [topics] is a cheap
 * snapshot.
 */
class F1State(initial: Map<String, JsonElement> = emptyMap()) {
    private val state = LinkedHashMap(initial)

    /** When the last update was applied (its utc, or the caller's clock). */
    var updatedAt: Long? = null
        private set

    val topics: Map<String, JsonElement> get() = LinkedHashMap(state)

    operator fun get(topic: String): JsonElement? = state[topic]

    val isEmpty: Boolean get() = state.isEmpty()

    /** The Subscribe answer: every topic's full state replaces what was there. */
    fun applyFull(result: JsonObject, at: Long? = null) {
        for ((topic, value) in result) state[topic] = F1Merge.merge(null, value)
        at?.let { updatedAt = it }
    }

    fun apply(update: FeedUpdate, at: Long? = null) {
        if (update.topic.endsWith(".z")) return // compressed car data: not used
        state[update.topic] = F1Merge.merge(state[update.topic], update.patch)
        (update.utc ?: at)?.let { updatedAt = it }
    }

    fun applyAll(updates: List<FeedUpdate>, at: Long? = null) = updates.forEach { apply(it, at) }

    fun clear() {
        state.clear()
        updatedAt = null
    }

    /** For persisting between processes: `{"topics": {...}, "updatedAt": n}`. */
    fun toJson(): String = jsonOf("topics" to JsonObject(state), "updatedAt" to updatedAt).toString()

    companion object {
        fun fromJson(text: String): F1State? = runCatching {
            val json = parseJson(text)
            val topics = json["topics"].obj() ?: return null
            F1State(topics).also { s -> json["updatedAt"].long()?.let { s.updatedAt = it } }
        }.getOrNull()
    }
}

/** TrackStatus.Status codes. */
enum class TrackStatus(val code: String) {
    CLEAR("1"),
    YELLOW("2"),
    SAFETY_CAR("4"),
    RED_FLAG("5"),
    VSC("6"),
    VSC_ENDING("7"),
    UNKNOWN("");

    /** Safety car, virtual safety car or red flag: what the "flags" field and alert are about. */
    val isNeutralised: Boolean get() = this == SAFETY_CAR || this == RED_FLAG || this == VSC || this == VSC_ENDING

    companion object {
        fun of(code: String?): TrackStatus = entries.firstOrNull { it.code.isNotEmpty() && it.code == code?.trim() } ?: UNKNOWN
    }
}
