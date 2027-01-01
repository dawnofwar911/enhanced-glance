/*
 * Copyright (c) 2027 dawnofwar911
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

import dev.dawnofwar911.enhancedglance.update.UpdateReleaseNotes.Block
import dev.dawnofwar911.enhancedglance.update.UpdateReleaseNotes.Span
import dev.dawnofwar911.enhancedglance.update.UpdateVersion.BuildId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateReleaseNotesTest {
    private val body111 = """
        Enhanced Glance 1.1.1.

        ### Changed
        - **Developer options are hidden until you ask for them**, as in Enhanced Feed: tap About &
          troubleshooting › **Version** seven times.

        ### Fixed
        - **Formula 1 results never linger**: at most 7 days.
        - **Nightly version name**: `1.1.0-abc1234`.

        <!-- build: 230 sha: ea0d44b -->
    """.trimIndent()

    @Test
    fun cleanDropsTheTitleLineAndTheBuildMarker() {
        val cleaned = UpdateReleaseNotes.clean(body111)
        assertEquals("### Changed", cleaned.lines().first())
        assertEquals("- **Nightly version name**: `1.1.0-abc1234`.", cleaned.lines().last())
        // Only a leading "Enhanced Glance x.y.z." line goes
        assertEquals("Enhanced Glance is great.", UpdateReleaseNotes.clean("Enhanced Glance is great."))
        assertEquals("- a", UpdateReleaseNotes.clean("\r\nEnhanced Glance 2.0\r\n\r\n- a\r\n<!-- build: 1 sha: abcdef1 -->"))
        assertEquals("", UpdateReleaseNotes.clean(null))
        // CI's build line on a nightly's notes goes too
        assertEquals("## What's new\n- a", UpdateReleaseNotes.clean("Build 219 from e28e6fb. Download the APK.\n\n## What's new\n- a"))
    }

    @Test
    fun parseJoinsWrappedBulletsUnderHeadings() {
        val blocks = UpdateReleaseNotes.parse(UpdateReleaseNotes.clean(body111))
        assertEquals(
            listOf(
                Block.Heading("Changed"),
                Block.Bullet("**Developer options are hidden until you ask for them**, as in Enhanced Feed: tap About & troubleshooting › **Version** seven times."),
                Block.Heading("Fixed"),
                Block.Bullet("**Formula 1 results never linger**: at most 7 days."),
                Block.Bullet("**Nightly version name**: `1.1.0-abc1234`."),
            ),
            blocks,
        )
    }

    @Test
    fun parseParagraphsNestedBulletsAndNumbers() {
        val blocks = UpdateReleaseNotes.parse("## Heading ##\nFirst line\nsecond line\n\n1. one\n   - nested\n### Empty\n## Also empty")
        assertEquals(
            listOf(Block.Heading("Heading"), Block.Paragraph("First line second line"), Block.Bullet("one"), Block.Bullet("nested", 1)),
            blocks,
        )
        // "No notes" and the headings left empty go
        assertEquals(emptyList<Block>(), UpdateReleaseNotes.parse("## What's new\n- No notes"))
    }

    @Test
    fun inlineBoldCodeAndLinks() {
        assertEquals(
            listOf(Span("Tap "), Span("Version", bold = true), Span(" in "), Span("About", bold = true), Span(" ("), Span("x", code = true), Span(")")),
            UpdateReleaseNotes.inline("Tap **Version** in __About__ (`x`)"),
        )
        assertEquals(listOf(Span("see the docs")), UpdateReleaseNotes.inline("see [the docs](https://example.com/a)"))
        // An unclosed marker stays as it is
        assertEquals(listOf(Span("2 ** 3")), UpdateReleaseNotes.inline("2 ** 3"))
    }

    private fun release(tag: String, build: Int, prerelease: Boolean = false) =
        """{"tag_name": "$tag", "prerelease": $prerelease, "draft": false, "published_at": "2027-01-01T15:19:00Z",
            "html_url": "https://github.com/o/r/releases/tag/$tag",
            "body": "Enhanced Glance ${tag.removePrefix("v")}.\n\n- change in $tag\n\n<!-- build: $build sha: abcdef1 -->"}"""

    private val releasesJson = "[" + listOf(
        release("glance-nightly", 233, prerelease = true),
        release("v1.1.1", 230),
        release("v1.1.0", 221),
        release("v1.0.1", 160),
        release("v1.0.0", 148),
    ).joinToString(",") + "]"

    @Test
    fun parseReleasesKeepsStableOnesNewestFirst() {
        val all = UpdateReleaseNotes.parseReleases(releasesJson)
        assertEquals(listOf("1.1.1", "1.1.0", "1.0.1", "1.0.0"), all.map { it.version })
        assertEquals(230, all[0].build)
        assertEquals(listOf(Block.Bullet("change in v1.1.1")), all[0].blocks)
        assertEquals("https://github.com/o/r/releases/tag/v1.1.1", all[0].url)
    }

    @Test
    fun releasesBetweenTwoStableReleases() {
        val all = UpdateReleaseNotes.parseReleases(releasesJson)
        val v111 = BuildId(230, "ea0d44b", "1.1.1")
        // 1.1.0 installed, 1.1.1 offered: just 1.1.1
        assertEquals(listOf("1.1.1"), UpdateReleaseNotes.between(all, UpdateVersion.installed(222, "1.1.0"), "1.1.0", v111).map { it.version })
        // 1.0.0 installed: every release since, newest first
        assertEquals(
            listOf("1.1.1", "1.1.0", "1.0.1"),
            UpdateReleaseNotes.between(all, UpdateVersion.installed(149, "1.0.0"), "1.0.0", v111).map { it.version },
        )
        // A nightly isn't a stable target
        assertEquals(emptyList<Any>(), UpdateReleaseNotes.between(all, UpdateVersion.installed(149, "1.0.0"), "1.0.0", BuildId(233, "abc1234")))
    }

    @Test
    fun releasesBetweenANightlyAndAStableRelease() {
        val all = UpdateReleaseNotes.parseReleases(releasesJson)
        val v111 = BuildId(230, "ea0d44b", "1.1.1")
        // A nightly named after 1.1.0 (built after it): 1.1.1
        assertEquals(listOf("1.1.1"), UpdateReleaseNotes.between(all, UpdateVersion.installed(225, "1.1.0-5a71c7e"), "1.1.0-5a71c7e", v111).map { it.version })
        // An old nightly still named "1.0.0-…" after 1.1.0 shipped: its build number leaves 1.1.0 out
        assertEquals(listOf("1.1.1"), UpdateReleaseNotes.between(all, UpdateVersion.installed(222, "1.0.0-a62b516"), "1.0.0-a62b516", v111).map { it.version })
        // Only the build number known (no versionName stored): releases built after it
        assertEquals(listOf("1.1.1", "1.1.0"), UpdateReleaseNotes.between(all, BuildId(200, ""), null, v111).map { it.version })
        // A local build: just the target
        assertEquals(listOf("1.1.1"), UpdateReleaseNotes.between(all, BuildId(0, ""), "1.1.0-local", v111).map { it.version })
    }

    @Test
    fun versionsAndBaseVersion() {
        assertEquals(1, UpdateReleaseNotes.compareVersions("1.10", "1.9"))
        assertEquals(0, UpdateReleaseNotes.compareVersions("1.1", "1.1.0"))
        assertEquals(-1, UpdateReleaseNotes.compareVersions("1.0.1", "1.1"))
        assertEquals("1.1.0", UpdateReleaseNotes.baseVersion(UpdateVersion.installed(225, "1.1.0-5a71c7e"), "1.1.0-5a71c7e"))
        assertEquals("1.1.1", UpdateReleaseNotes.baseVersion(UpdateVersion.installed(231, "1.1.1"), "1.1.1"))
        assertNull(UpdateReleaseNotes.baseVersion(BuildId(0, ""), "1.1.0-local"))
        assertNull(UpdateReleaseNotes.baseVersion(BuildId(200, ""), null))
    }
}
