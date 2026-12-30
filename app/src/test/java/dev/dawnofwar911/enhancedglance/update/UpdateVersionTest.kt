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
}
