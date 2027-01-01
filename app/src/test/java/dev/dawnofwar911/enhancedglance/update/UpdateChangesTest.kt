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

    /** A compare answer item: [parents] by sha, [message] as git has it. */
    private fun item(sha: String, parents: List<String>, message: String, date: String = "2026-12-31T21:30:00Z", name: String = "dawnofwar911"): String {
        val msg = message.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
        val ps = parents.joinToString(",") { """{"sha": "$it"}""" }
        return """{"sha": "$sha", "parents": [$ps], "commit": {"message": "$msg", "author": {"name": "$name", "date": "$date"}}, "author": {"login": "someone"}}"""
    }

    private fun sha(c: Char) = c.toString().repeat(40)

    @Test
    fun compareIsOneCardPerMergedPullRequestWithoutBranchCommitsOrReleaseBumps() {
        // v1.1.0...v1.1.1 as GitHub lists it (oldest first): each PR's branch commit, then its merge.
        val base = sha('0')
        val json = """{"total_commits": 8, "commits": [""" + listOf(
            item(sha('1'), listOf(base), "After an update: the Updates sheet on nightlies\n\n- details"),
            item(sha('2'), listOf(base, sha('1')), "Merge pull request #51 from dawnofwar911/after-update-sheet\n\nAfter an update: Updates sheet on nightlies"),
            item(sha('3'), listOf(sha('2')), "F1: results cards show for at most 7 days"),
            item(sha('4'), listOf(sha('2'), sha('3')), "Merge pull request #52 from dawnofwar911/f1-results-7-day-cap\n\nF1: results for at most 7 days"),
            item(sha('5'), listOf(sha('4')), "Direct fix on main\n\nWhy it was needed", date = "2027-01-01T10:00:00Z"),
            item(sha('6'), listOf(sha('5')), "Release 1.1.1"),
            item(sha('7'), listOf(sha('5'), sha('6')), "Merge pull request #54 from dawnofwar911/release-1.1.1\n\nRelease 1.1.1"),
        ).joinToString(",") + "]}"
        val result = UpdateChanges.parseCompare(json)
        assertEquals(listOf("5555555", "4444444", "2222222"), result.commits.map { it.shortSha })
        assertEquals(3, result.total)
        val direct = result.commits[0]
        assertEquals("Direct fix on main", direct.title)
        assertEquals("Why it was needed", direct.detail)
        assertEquals(0, direct.pr)
        val pr = result.commits[1]
        assertEquals("F1: results for at most 7 days", pr.title)
        assertEquals(52, pr.pr)
        assertEquals("", pr.detail)
        assertEquals("After an update: Updates sheet on nightlies", result.commits[2].title)
        assertEquals("https://github.com/o/r/pull/52", UpdateChanges.cardUrl("o", "r", pr))
        assertEquals("https://github.com/o/r/commit/${sha('5')}", UpdateChanges.cardUrl("o", "r", direct))
    }

    @Test
    fun onlyAReleaseBumpIsNothingToList() {
        val json = """{"total_commits": 2, "commits": [""" + listOf(
            item(sha('6'), listOf(sha('0')), "Release 1.1.1"),
            item(sha('7'), listOf(sha('0'), sha('6')), "Merge pull request #54 from dawnofwar911/release-1.1.1\n\nRelease 1.1.1"),
        ).joinToString(",") + "]}"
        val result = UpdateChanges.parseCompare(json)
        assertEquals(emptyList<Any>(), result.commits)
        assertTrue(result.versionOnly)
        // A release bump made straight on main is left out too
        val direct = UpdateChanges.parseCompare("""{"commits": [""" + item(sha('6'), listOf(sha('0')), "Release 1.1.2") + "]}")
        assertTrue(direct.versionOnly)
    }

    @Test
    fun mergeCommitParsing() {
        assertEquals(54 to "Release 1.1.1", UpdateChanges.mergedPullRequest("Merge pull request #54 from dawnofwar911/release-1.1.1\n\nRelease 1.1.1"))
        assertEquals(
            53 to "Developer options hidden until Version is tapped seven times",
            UpdateChanges.mergedPullRequest("Merge pull request #53 from dawnofwar911/developer-options-hidden\r\n\r\nDeveloper options hidden until Version is tapped seven times\n\nmore"),
        )
        // No title after the blank line: the branch name
        assertEquals(9 to "some-branch", UpdateChanges.mergedPullRequest("Merge pull request #9 from someone/some-branch"))
        assertNull(UpdateChanges.mergedPullRequest("Merge branch 'main' into feature"))
        assertNull(UpdateChanges.mergedPullRequest("Fix timers"))
        assertEquals(12, UpdateChanges.squashedPullRequest("Fix timers (#12)\n\nbody"))
        assertEquals(0, UpdateChanges.squashedPullRequest("Fix timers"))
        assertTrue(UpdateChanges.isReleaseBump("Release 1.1.1"))
        assertTrue(UpdateChanges.isReleaseBump("Release v2.0"))
        assertTrue(!UpdateChanges.isReleaseBump("Release notes: markdown in the Updates sheet"))
    }

    @Test
    fun compareKeepsTheNewestThirty() {
        // 40 commits straight on main, each the parent of the next
        val items = (1..40).joinToString(",") { i ->
            item("%040x".format(i), if (i == 1) emptyList() else listOf("%040x".format(i - 1)), "c$i")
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
        // A stable release's notes: wrapped bullets joined, title line and marker gone, bold kept
        val stable = "Enhanced Glance 1.1.1.\n\n### Changed\n- **Developer options are hidden** until you\n  tap Version.\n\n<!-- build: 230 sha: ea0d44b -->"
        assertEquals(listOf("**Developer options are hidden** until you tap Version."), UpdateChanges.releaseNotes(stable))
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
