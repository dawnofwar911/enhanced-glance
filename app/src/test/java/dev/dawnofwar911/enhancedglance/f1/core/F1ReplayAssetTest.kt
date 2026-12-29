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

import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The debug replay's asset is where F1LiveService opens it, under a name the APK keeps
 * (main-44 shipped `….jsonl.gz`, which AGP packaged as `….jsonl`, so the replay never started).
 */
class F1ReplayAssetTest {

    @Test
    fun assetIsInTheMainSourceSetAtItsPath() {
        assertNotNull("app/src/main/assets/${F1Replay.ASSET} is missing", F1Fixtures.replayFileOrNull())
    }

    @Test
    fun noAssetIsNamedGz() {
        // AGP strips `.gz` from asset names when packaging, so AssetManager.open("x.gz") fails.
        val gz = F1Fixtures.assetsDir().walkTopDown().filter { it.isFile && it.name.endsWith(".gz") }.map { it.name }.toList()
        assertTrue("assets named .gz don't keep their name in the APK: $gz", gz.isEmpty())
        assertFalse(F1Replay.ASSET.endsWith(".gz"))
    }

    @Test
    fun assetDecodesAsAReplay() {
        val replay = F1Replay.decode(F1Fixtures.replayFile().readBytes())
        assertEquals("2026 Abu Dhabi Grand Prix · Race", replay.name)
        assertTrue(replay.events.size > 700)
    }

    @Test
    fun decodeReadsGzippedFilesToo() {
        val bytes = F1Fixtures.replayFile().readBytes()
        val gz = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes) } }.toByteArray()
        val replay = F1Replay.decode(gz)
        assertEquals(F1Replay.decode(bytes).events.size, replay.events.size)
    }

    /** Started at a fake "now" at 60x: 45 s in is lap ~28 of the race, a live card with a leader. */
    @Test
    fun replayAtAFakeNowGivesALiveRace() {
        val replay = F1Replay.decode(F1Fixtures.replayFile().readBytes())
        val startedAt = 1_798_570_000_000L // 2026-12-29, weeks after the race: the replay ignores the date
        val now = startedAt + 45_000L
        val live = F1Live.from(replay.stateAt(replay.offsetAt(startedAt, 60, now)), F1Follow(setOf("NOR"), setOf("McLaren")))
        assertEquals(SessionPhase.RUNNING, live.phase)
        assertTrue(live.lap!! in 20..35)
        assertNotNull(live.leader)
        assertEquals(setOf("NOR", "PIA"), live.followed.map { it.code }.toSet()) // NOR, and McLaren brings PIA
        // And the end: over, so the provider shows the results card.
        val end = F1Live.from(replay.stateAt(replay.offsetAt(startedAt, 60, startedAt + 10 * 60_000L)))
        assertTrue(end.phase.isOver)
    }
}
