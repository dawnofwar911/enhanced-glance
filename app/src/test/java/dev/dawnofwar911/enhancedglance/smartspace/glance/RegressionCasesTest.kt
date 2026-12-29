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

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The GlanceNotices (Wallet passes, flight codes, parcel states) and NowPlayingMatch (one card per
 * playback) regression cases ([RegressionCases]). A failure lists every case that answered
 * differently.
 */
class RegressionCasesTest {

    @Test fun glanceNotices() = check(
        "glance_notices.json",
        "walletAppName" to RegressionCases::walletAppName,
        "classifyWallet" to RegressionCases::classifyWallet,
        "flightCodeIn" to RegressionCases::flightCodeIn,
        "parcelState" to RegressionCases::parcelState,
    )

    @Test fun nowPlayingMatch() = check(
        "now_playing_match.json",
        "sameTrack" to RegressionCases::sameTrack,
        "why" to RegressionCases::why,
    )

    private fun check(file: String, vararg sections: Pair<String, (JsonObject) -> JsonElement>) {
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
}
