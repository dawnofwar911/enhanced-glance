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

import java.io.File
import kotlinx.serialization.json.JsonObject

/**
 * Fixtures captured from the 2026 Abu Dhabi Grand Prix race (session 11436): live timing's
 * Subscribe answer (`subscribe_result.json`), OpenF1 rows (`oa_*.json`, laps cut to cars 1 and 3,
 * intervals to the first 400 rows) and Jolpica answers (`jolpica_*.json`), in test resources/f1.
 */
object F1Fixtures {
    fun text(name: String): String =
        requireNotNull(F1Fixtures::class.java.getResource("/f1/$name")) { "missing fixture $name" }.readText()

    /** The full state from the Subscribe completion (type 3). */
    fun subscribeResult(): JsonObject {
        val message = SignalR.parse(text("subscribe_result.json")) as SignalR.Message.Completion
        return requireNotNull(message.result)
    }

    fun subscribeState(): F1State = F1State().also { it.applyFull(subscribeResult()) }

    /** The bundled replay (app/src/main/assets), found from the module or the repo root. */
    fun replayText(): String = replayFile().readText()

    /** The asset file itself (null when it isn't where [F1Replay.ASSET] says). */
    fun replayFileOrNull(): File? {
        val rel = "src/main/assets/${F1Replay.ASSET}"
        return listOf(File(rel), File("app/$rel"), File("enhanced-glance/app/$rel")).firstOrNull { it.exists() }
    }

    fun replayFile(): File = requireNotNull(replayFileOrNull()) { "missing asset ${F1Replay.ASSET}" }

    /** app/src/main/assets, from the module or the repo root. */
    fun assetsDir(): File =
        listOf(File("src/main/assets"), File("app/src/main/assets"), File("enhanced-glance/app/src/main/assets")).first { it.isDirectory }
}
