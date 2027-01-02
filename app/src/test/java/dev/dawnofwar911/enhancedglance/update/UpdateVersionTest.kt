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

import dev.dawnofwar911.enhancedglance.update.UpdateVersion.BuildId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateVersionTest {
    @Test
    fun parsesNightlyAssetNames() {
        assertEquals(BuildId(66, "34fdfd8"), UpdateVersion.parseAsset("EnhancedGlance-main-66-34fdfd8.apk"))
        assertEquals(BuildId(70, "abcdef1"), UpdateVersion.parseAsset("EnhancedGlance-feature-x-70-ABCDEF1.apk"))
        assertNull(UpdateVersion.parseAsset("EnhancedGlance-main-66.apk"))
        assertNull(UpdateVersion.parseAsset("Other-main-66-34fdfd8.apk"))
        assertNull(UpdateVersion.parseAsset("EnhancedGlance-main-66-34fdfd8.apk.idsig"))
        assertNull(UpdateVersion.parseAsset("EnhancedGlance-main-201-xyz1234.apk")) // not hex
    }

    @Test
    fun picksTheMainAsset() {
        assertEquals(
            "EnhancedGlance-main-66-34fdfd8.apk",
            UpdateVersion.pickAsset(listOf("notes.txt", "EnhancedGlance-pr-65-1234567.apk", "EnhancedGlance-main-66-34fdfd8.apk")),
        )
        assertEquals("EnhancedGlance-pr-65-1234567.apk", UpdateVersion.pickAsset(listOf("EnhancedGlance-pr-65-1234567.apk")))
        assertNull(UpdateVersion.pickAsset(listOf("notes.txt")))
    }

    @Test
    fun readsTheInstalledBuild() {
        assertEquals(BuildId(66, "34fdfd8"), UpdateVersion.installed(66, "0.1.0-34fdfd8"))
        assertEquals(BuildId(200, "abcdef1"), UpdateVersion.installed(200, "1.0.0-ABCDEF1")) // any case
        assertEquals(BuildId(0, ""), UpdateVersion.installed(1, "0.1.0-local"))
        assertEquals("local", UpdateVersion.installed(1, "0.1.0-local").label)
        assertEquals("66 · 34fdfd8", BuildId(66, "34fdfd8").label)
    }

    @Test
    fun newerMeansALaterRunOfADifferentCommit() {
        val installed = BuildId(66, "34fdfd8")
        assertTrue(UpdateVersion.isNewer(BuildId(70, "abcdef1"), installed))
        assertFalse(UpdateVersion.isNewer(BuildId(66, "34fdfd8"), installed))
        // same commit, longer sha
        assertFalse(UpdateVersion.isNewer(BuildId(70, "34fdfd8aa"), installed))
        // a newer pull request build is installed: an older nightly isn't offered
        assertFalse(UpdateVersion.isNewer(BuildId(64, "abcdef1"), installed))
        // a local build is offered any nightly
        assertTrue(UpdateVersion.isNewer(BuildId(64, "abcdef1"), BuildId(0, "")))
        assertFalse(UpdateVersion.isNewer(BuildId(64, ""), BuildId(0, "")))
    }

    @Test
    fun readsGitHubDigests() {
        val hex = "a".repeat(64)
        assertEquals(hex, UpdateVersion.sha256FromDigest("sha256:$hex"))
        assertEquals(hex, UpdateVersion.sha256FromDigest("SHA256:" + hex.uppercase()))
        assertNull(UpdateVersion.sha256FromDigest("sha1:abc"))
        assertNull(UpdateVersion.sha256FromDigest(null))
        assertNull(UpdateVersion.sha256FromDigest("sha256:xyz"))
    }

    @Test
    fun sizeLabels() {
        assertEquals("", UpdateVersion.sizeLabel(0))
        assertEquals("1 KB", UpdateVersion.sizeLabel(1000))
        assertEquals("7.5 MB", UpdateVersion.sizeLabel(7_864_320))
    }

    @Test
    fun channelDefaultsToStable() {
        // No stored choice: a fresh install, or an install from before channels existed.
        assertEquals(UpdateVersion.Channel.STABLE, UpdateVersion.Channel.fromKey(null))
        assertEquals(UpdateVersion.Channel.STABLE, UpdateVersion.Channel.fromKey("something-else"))
        assertEquals(UpdateVersion.Channel.STABLE, UpdateVersion.Channel.fromKey("stable"))
        assertEquals(UpdateVersion.Channel.NIGHTLY, UpdateVersion.Channel.fromKey("nightly"))
        for (c in UpdateVersion.Channel.entries) assertEquals(c, UpdateVersion.Channel.fromKey(c.key))
    }

    @Test
    fun recognisesStableReleases() {
        assertTrue(UpdateVersion.isStableRelease("v1.0.0", prerelease = false, draft = false))
        assertTrue(UpdateVersion.isStableRelease("v1.2", prerelease = false, draft = false))
        assertFalse(UpdateVersion.isStableRelease("v1.0.0", prerelease = true, draft = false))
        assertFalse(UpdateVersion.isStableRelease("v1.0.0", prerelease = false, draft = true))
        assertFalse(UpdateVersion.isStableRelease("glance-nightly", prerelease = false, draft = false))
        assertFalse(UpdateVersion.isStableRelease("1.0.0", prerelease = false, draft = false))
    }

    @Test
    fun readsTheStableAssetAndItsBuildMarker() {
        val names = listOf("notes.txt", "EnhancedGlance-main-246-abcdef1.apk", "EnhancedGlance-1.0.0.apk")
        assertEquals("EnhancedGlance-1.0.0.apk", UpdateVersion.pickStableAsset(names))
        assertNull(UpdateVersion.pickStableAsset(listOf("EnhancedGlance-main-246-abcdef1.apk")))
        val body = "Intro\n\n" + UpdateVersion.buildMarker(246, "ABCDEF1") + "\n## Highlights"
        val stable = UpdateVersion.parseStable("v1.0.0", "EnhancedGlance-1.0.0.apk", body)
        assertEquals(BuildId(246, "abcdef1", "1.0.0"), stable)
        assertEquals("1.0.0 · 246", stable!!.label)
        // No marker: the build can't be compared, so it is never offered.
        assertNull(UpdateVersion.parseStable("v1.0.0", "EnhancedGlance-1.0.0.apk", "Intro"))
        assertNull(UpdateVersion.parseStable("v1.0.0", "EnhancedGlance-1.0.0.apk", null))
        assertEquals("Intro\n\n\n## Highlights", UpdateVersion.stripBuildMarker(body))
    }

    @Test
    fun stableComparesByVersionCodeAndNeverOffersADowngrade() {
        val stable = BuildId(246, "abcdef1", "1.0.0")
        val stableCh = UpdateVersion.Channel.STABLE
        // An older build installed: the stable release is offered.
        assertEquals(UpdateVersion.Verdict.NEWER, UpdateVersion.verdict(stableCh, stable, BuildId(146, "1234567")))
        // The same build (the stable release is that main build): up to date.
        assertEquals(UpdateVersion.Verdict.UP_TO_DATE, UpdateVersion.verdict(stableCh, stable, BuildId(246, "abcdef1")))
        // A newer nightly installed: ahead of stable, nothing offered.
        assertEquals(UpdateVersion.Verdict.AHEAD_OF_STABLE, UpdateVersion.verdict(stableCh, stable, BuildId(250, "fedcba9")))
        // ...until a stable release passes it.
        assertEquals(UpdateVersion.Verdict.NEWER, UpdateVersion.verdict(stableCh, BuildId(260, "0a0a0a0", "1.1.0"), BuildId(250, "fedcba9")))
        // A local build takes any stable release.
        assertEquals(UpdateVersion.Verdict.NEWER, UpdateVersion.verdict(stableCh, stable, BuildId(0, "")))
    }

    @Test
    fun nightlyChannelKeepsTheNightlyRules() {
        val nightly = UpdateVersion.Channel.NIGHTLY
        assertEquals(UpdateVersion.Verdict.NEWER, UpdateVersion.verdict(nightly, BuildId(250, "fedcba9"), BuildId(246, "abcdef1")))
        assertEquals(UpdateVersion.Verdict.UP_TO_DATE, UpdateVersion.verdict(nightly, BuildId(246, "abcdef1"), BuildId(246, "abcdef1")))
        // Never a downgrade, and never "ahead of stable" on Nightly.
        assertEquals(UpdateVersion.Verdict.UP_TO_DATE, UpdateVersion.verdict(nightly, BuildId(240, "1111111"), BuildId(246, "abcdef1")))
    }

    @Test
    fun theDownloadedApkMustBeNewer() {
        val installed = BuildId(246, "abcdef1")
        assertTrue(UpdateVersion.installAllowed(247, installed))
        assertFalse(UpdateVersion.installAllowed(246, installed))
        assertFalse(UpdateVersion.installAllowed(200, installed))
        assertTrue(UpdateVersion.installAllowed(2, BuildId(0, "")))
    }

    @Test
    fun nightlyNamedFromAppVersion_updaterReadsOnlyTheSha() {
        // Nightlies are "<appVersion>-<sha>" (gradle.properties appVersion=1.1.0), no longer "1.0.0-<sha>".
        val nightly = UpdateVersion.installed(222, "1.1.0-B1C2D3E")
        assertEquals(BuildId(222, "b1c2d3e"), nightly)
        assertFalse(nightly.isStable)
        assertEquals("build 222 · b1c2d3e", nightly.display)
        assertEquals("1.1.0-B1C2D3E (222)", UpdateVersion.versionText(222, "1.1.0-B1C2D3E"))
        // A pre-release style appVersion with its own '-' still reads the sha after the last one.
        assertEquals("b1c2d3e", UpdateVersion.installed(222, "1.2.0-rc1-b1c2d3e").sha)
        assertEquals(BuildId(0, ""), UpdateVersion.installed(1, "1.1.0-local"))
        // The prefix changing between builds (1.0.0-... installed, 1.1.0-... offered) changes nothing.
        val old = UpdateVersion.installed(221, "1.0.0-a814867")
        assertTrue(UpdateVersion.isNewer(BuildId(222, "b1c2d3e"), old))
        assertFalse(UpdateVersion.isNewer(BuildId(221, "a814867"), UpdateVersion.installed(221, "1.1.0-a814867")))
        assertEquals(UpdateVersion.Verdict.NEWER, UpdateVersion.verdict(UpdateVersion.Channel.NIGHTLY, BuildId(222, "b1c2d3e"), old))
    }

    @Test
    fun stableReleaseInstalled() {
        val stable = UpdateVersion.installed(160, "1.0.0")
        assertEquals(BuildId(160, "", "1.0.0"), stable)
        assertTrue(stable.isStable)
        assertEquals("1.0.0", stable.display)
        assertEquals("1.0.0", UpdateVersion.versionText(160, "1.0.0"))
        // nightly and local builds keep the build number and commit
        val nightly = UpdateVersion.installed(151, "1.0.0-ddf3db9")
        assertFalse(nightly.isStable)
        assertEquals("build 151 · ddf3db9", nightly.display)
        assertEquals("1.0.0-ddf3db9 (151)", UpdateVersion.versionText(151, "1.0.0-ddf3db9"))
        assertEquals("local build", UpdateVersion.installed(1, "1.0.0-local").display)
        // versionCode 1 is a local build, even with a plain version
        assertEquals(BuildId(0, ""), UpdateVersion.installed(1, "1.0.0"))
        // the same stable release is up to date (no update loop), a later one is offered
        assertEquals(UpdateVersion.Verdict.UP_TO_DATE, UpdateVersion.verdict(UpdateVersion.Channel.STABLE, BuildId(160, "0a3fa09", "1.0.0"), stable))
        assertEquals(UpdateVersion.Verdict.NEWER, UpdateVersion.verdict(UpdateVersion.Channel.STABLE, BuildId(170, "abcdef1", "1.0.1"), stable))
        // on Nightly a later build is offered, an earlier one isn't
        assertEquals(UpdateVersion.Verdict.NEWER, UpdateVersion.verdict(UpdateVersion.Channel.NIGHTLY, BuildId(161, "abcdef1"), stable))
        assertEquals(UpdateVersion.Verdict.UP_TO_DATE, UpdateVersion.verdict(UpdateVersion.Channel.NIGHTLY, BuildId(159, "abcdef1"), stable))
        assertFalse(UpdateVersion.installAllowed(160, stable))
        assertTrue(UpdateVersion.installAllowed(161, stable))
    }

    @Test
    fun releasePageFollowsTheChannel() {
        val repo = "https://github.com/dawnofwar911/x"
        assertEquals("$repo/releases/latest", UpdateVersion.releasePage(UpdateVersion.Channel.STABLE, repo, "glance-nightly"))
        assertEquals("$repo/releases/tag/glance-nightly", UpdateVersion.releasePage(UpdateVersion.Channel.NIGHTLY, repo, "glance-nightly"))
    }
}
