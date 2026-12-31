/*
 * Copyright (c) 2026 dawnofwar911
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
package dev.dawnofwar911.enhancedglance.update

import dev.dawnofwar911.enhancedglance.update.UpdateChanges.AgeUnit
import dev.dawnofwar911.enhancedglance.update.UpdateChanges.Why
import dev.dawnofwar911.enhancedglance.update.UpdateVersion.BuildId
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateChangesTest {
    @Test
    fun nightlyRangeComesFromVersionNameAndAssetName() {
        val installed = UpdateVersion.installed(390, "1.0.0-16780ec")
        val latest = UpdateVersion.parseAsset("EnhancedGlance-main-394-619582e.apk")!!
        val range = UpdateChanges.range(installed, latest)!!
        assertEquals("16780ec", range.base)
        assertEquals("619582e", range.head)
        assertEquals(
            "https://api.github.com/repos/dawnofwar911/enhanced-glance/compare/16780ec...619582e",
            UpdateChanges.compareUrl("dawnofwar911", "enhanced-glance", range),
        )
        assertEquals("16780ec...619582e", range.cacheKey)
    }

    @Test
    fun shaParsingIsCaseInsensitiveAndRejectsNonHex() {
        assertEquals("abcdef1", UpdateVersion.installed(200, "1.0.0-ABCDEF1").sha)
        assertEquals("", UpdateVersion.installed(200, "1.0.0-local").sha)
        assertEquals("abcdef1", UpdateVersion.parseAsset("EnhancedGlance-main-201-ABCDEF1.apk")!!.sha)
        assertNull(UpdateVersion.parseAsset("EnhancedGlance-main-201-xyz1234.apk"))
    }

    @Test
    fun stableComparesTags() {
        val installed = UpdateVersion.installed(250, "1.0.0")
        val latest = BuildId(300, "1a2b3c4", "1.1.0")
        assertEquals(UpdateChanges.Range("v1.0.0", "v1.1.0"), UpdateChanges.range(installed, latest))
        // A nightly installed, a stable release offered: its commit to the tag
        val nightly = UpdateVersion.installed(280, "1.0.0-abc1234")
        assertEquals(UpdateChanges.Range("abc1234", "v1.1.0"), UpdateChanges.range(nightly, latest))
    }

    @Test
    fun localBuildHasNoRange() {
        val local = UpdateVersion.installed(1, "1.0.0-local")
        assertNull(UpdateChanges.range(local, BuildId(394, "619582e")))
        assertNull(UpdateChanges.range(BuildId(390, "619582e"), BuildId(394, "619582E")))
    }

    @Test
    fun compareIsNewestFirstWithMergeCommitsAndFirstBodyLine() {
        val json = """
            {"total_commits": 3, "ahead_by": 3, "behind_by": 0, "commits": [
              {"sha": "16780ecaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
               "commit": {"message": "Dock split: shave time (build 390)\n\nDrop: the drag's task list\nmore", "author": {"name": "dawnofwar911", "date": "2026-12-31T21:30:00Z"}},
               "author": {"login": "dawnofwar911"}},
              {"sha": "86408e2bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
               "commit": {"message": "Glance timer: round down", "author": {"name": "", "date": "2026-12-31T22:06:00Z"}},
               "author": {"login": "someone"}},
              {"sha": "619582eccccccccccccccccccccccccccccccccc",
               "parents": [{"sha": "a"}, {"sha": "b"}],
               "commit": {"message": "Merge Glance timer rounding (#96) into main\n\nGlance timer: round down like Chronometer", "author": {"name": "dawnofwar911", "date": "2026-12-31T22:18:00Z"}}}
            ]}
        """.trimIndent()
        val result = UpdateChanges.parseCompare(json)
        assertEquals(3, result.total)
        assertEquals(listOf("619582e", "86408e2", "16780ec"), result.commits.map { it.shortSha })
        val merge = result.commits[0]
        assertEquals("Merge Glance timer rounding (#96) into main", merge.title)
        assertEquals("Glance timer: round down like Chronometer", merge.detail)
        assertEquals("dawnofwar911", merge.author)
        assertEquals("", result.commits[1].detail)
        assertEquals("someone", result.commits[1].author) // no git name: the GitHub login
        assertEquals("Drop: the drag's task list", result.commits[2].detail)
    }

    @Test
    fun compareKeepsTheNewestThirty() {
        val items = (1..40).joinToString(",") { i ->
            """{"sha": "${"%07x".format(i)}", "commit": {"message": "c$i", "author": {"name": "a", "date": "2026-12-31T00:00:00Z"}}}"""
        }
        val result = UpdateChanges.parseCompare("""{"total_commits": 40, "commits": [$items]}""")
        assertEquals(UpdateChanges.MAX_COMMITS, result.commits.size)
        assertEquals("c40", result.commits.first().title)
        assertEquals("c11", result.commits.last().title)
        assertEquals(40, result.total)
    }

    @Test(expected = Exception::class)
    fun notACompareAnswerThrows() {
        UpdateChanges.parseCompare("""{"message": "API rate limit exceeded"}""")
    }

    @Test
    fun fallbackReasons() {
        assertEquals(Why.RATE_LIMITED, UpdateChanges.whyFor(403))
        assertEquals(Why.RATE_LIMITED, UpdateChanges.whyFor(429))
        assertEquals(Why.UNAVAILABLE, UpdateChanges.whyFor(404))
        assertEquals(Why.OFFLINE, UpdateChanges.whyFor(null))
    }

    @Test
    fun rateLimitRetryTime() {
        val now = 1_000_000L
        assertEquals(1_798_759_662_000L, UpdateChanges.retryAt(now, "1798759662", "30"))
        assertEquals(now + 30_000, UpdateChanges.retryAt(now, null, "30"))
        assertEquals(now + 60_000, UpdateChanges.retryAt(now, "junk", null))
    }

    @Test
    fun fallbackNotesAreTheReleaseBullets() {
        val body = "Build 219 from e28e6fb. Download the APK on your phone and install it over the previous build.\n\n" +
            "## What's new\n- Timers: countdown in step (#49)\n- Second change (#50)\n<!-- build: 219 sha: e28e6fb -->"
        assertEquals(listOf("Timers: countdown in step (#49)", "Second change (#50)"), UpdateChanges.releaseNotes(body))
        assertEquals(emptyList<String>(), UpdateChanges.releaseNotes("Build 1 from abcdef1. Download.\n\n## What's new\n- No notes"))
        assertEquals(listOf("Plain line"), UpdateChanges.releaseNotes("Plain line"))
        assertEquals(emptyList<String>(), UpdateChanges.releaseNotes(null))
    }

    @Test
    fun headerShowsBuildsOrVersions() {
        assertEquals(
            UpdateChanges.Header(false, "#390", "#394"),
            UpdateChanges.header(BuildId(390, "16780ec"), BuildId(394, "619582e")),
        )
        assertEquals(
            UpdateChanges.Header(true, "1.0.0", "1.1.0"),
            UpdateChanges.header(BuildId(250, "", "1.0.0"), BuildId(300, "1a2b3c4", "1.1.0")),
        )
        assertEquals(
            UpdateChanges.Header(false, "", "#394"),
            UpdateChanges.header(UpdateVersion.installed(1, "1.0.0-local"), BuildId(394, "619582e")),
        )
    }

    @Test
    fun ageLikeOrigami() {
        val now = Instant.parse("2026-12-31T22:30:00Z").toEpochMilli()
        assertEquals(UpdateChanges.Age(AgeUnit.JUST_NOW, 0), UpdateChanges.age(now, "2026-12-31T22:29:30Z"))
        assertEquals(UpdateChanges.Age(AgeUnit.MINUTES, 8), UpdateChanges.age(now, "2026-12-31T22:22:00Z"))
        assertEquals(UpdateChanges.Age(AgeUnit.HOURS, 3), UpdateChanges.age(now, "2026-12-31T19:00:00Z"))
        assertEquals(UpdateChanges.Age(AgeUnit.DAYS, 2), UpdateChanges.age(now, "2026-12-29T22:00:00Z"))
        assertEquals(UpdateChanges.Age(AgeUnit.WEEKS, 2), UpdateChanges.age(now, "2026-12-15T00:00:00Z"))
        assertNull(UpdateChanges.age(now, "not a date"))
        assertTrue(UpdateChanges.age(now, "2027-01-01T00:00:00Z")!!.unit == AgeUnit.JUST_NOW)
    }
}
