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
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

/**
 * How F1 live timing patches its state. Each `feed` message carries `[topic, patch, utc]`; the
 * patch is merged into the topic's state:
 * - objects merge key by key, recursively;
 * - an object patch onto an array addresses its elements by index ("Messages": {"57": {...}}
 *   onto the list of race control messages appends the 58th); an index past the end grows it;
 * - `_deleted` lists keys (or indices) to remove;
 * - `_kf` (keyframe marker) is dropped;
 * - anything else (a primitive, an array patch) replaces the old value.
 */
object F1Merge {
    private const val DELETED = "_deleted"
    private const val KEYFRAME = "_kf"

    fun merge(target: JsonElement?, patch: JsonElement): JsonElement = when {
        patch is JsonObject && target is JsonObject -> mergeObject(target, patch)
        patch is JsonObject && target is JsonArray -> mergeArray(target, patch)
        patch is JsonObject -> mergeObject(JsonObject(emptyMap()), patch)
        else -> patch
    }

    private fun mergeObject(target: JsonObject, patch: JsonObject): JsonObject {
        val out = LinkedHashMap(target)
        patch[DELETED]?.children()?.forEach { key -> key.str()?.let { out.remove(it) } }
        out.remove(KEYFRAME)
        for ((key, value) in patch) {
            if (key == DELETED || key == KEYFRAME) continue
            out[key] = merge(out[key], value)
        }
        return JsonObject(out)
    }

    private fun mergeArray(target: JsonArray, patch: JsonObject): JsonArray {
        val out = target.toMutableList()
        val deleted = patch[DELETED]?.children()?.mapNotNull { it.int() }?.toSet().orEmpty()
        for ((key, value) in patch) {
            if (key == DELETED || key == KEYFRAME) continue
            val index = key.toIntOrNull() ?: continue
            while (out.size <= index) out.add(JsonNull)
            out[index] = merge(out[index].takeUnless { it is JsonNull }, value)
        }
        return JsonArray(out.filterIndexed { i, _ -> i !in deleted })
    }
}
