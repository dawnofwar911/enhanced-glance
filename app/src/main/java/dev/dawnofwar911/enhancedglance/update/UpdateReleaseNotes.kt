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

import org.json.JSONArray

/**
 * The Updates sheet's stable view: the GitHub release notes of each stable release between two
 * builds. A stable release's notes are its CHANGELOG section (release.yml), starting with an
 * "Enhanced Glance 1.1.1." line and ending with the hidden build marker; [clean] drops both, and
 * [parse] turns the rest into headings, bullets and paragraphs with **bold** and `code` kept for
 * [inline]. Which releases count ([between]): newer than the build you have (a stable version, or
 * the stable version a nightly is named after, "1.1.0-abc1234"), and no newer than the one offered
 * (or installed). Pure logic, no Android calls (UpdateReleaseNotesTest).
 */
object UpdateReleaseNotes {
    /** How many releases GitHub is asked for (newest first); more than enough between two builds. */
    const val PAGE = 20

    fun releasesUrl(owner: String, repo: String): String =
        "https://api.github.com/repos/$owner/$repo/releases?per_page=$PAGE"

    /** A stable release as the sheet shows it: version, publish date (ISO), page and its notes. */
    data class Release(
        val version: String,
        val build: Int,
        val date: String,
        val url: String,
        val blocks: List<Block>,
    )

    /** One piece of the notes: a heading, a bullet ([level] 0 or nested 1) or a paragraph. */
    sealed interface Block {
        val text: String

        data class Heading(override val text: String) : Block
        data class Bullet(override val text: String, val level: Int = 0) : Block
        data class Paragraph(override val text: String) : Block
    }

    /** A run of text: plain, **bold** or `code`. */
    data class Span(val text: String, val bold: Boolean = false, val code: Boolean = false)

    /** CI's "Build 219 from e28e6fb. Download the APK …" line at the top of a nightly's notes. */
    private val BUILD_LINE_RE = Regex("""^Build \d+ from [0-9a-fA-F]{7,40}\b""")
    private val COMMENT_RE = Regex("""<!--.*?-->""", RegexOption.DOT_MATCHES_ALL)
    private val TITLE_LINE_RE = Regex("""^Enhanced Glance v?\d+(\.\d+)*\.?$""")
    private val HEADING_RE = Regex("""^#{1,6}\s+(.*?)\s*#*\s*$""")
    private val BULLET_RE = Regex("""^(\s*)(?:[-*+]|\d+[.)])\s+(.*)$""")
    private val VERSION_RE = Regex("""^\d+(\.\d+)*$""")
    private val STABLE_TAG_RE = Regex("""^v(\d+(?:\.\d+)*)$""")

    /**
     * The notes without the hidden build marker (any HTML comment), CI's "Build N from sha" line and
     * the leading "Enhanced Glance 1.1.1." line, with Windows line ends made plain.
     */
    fun clean(body: String?): String {
        val text = COMMENT_RE.replace(body.orEmpty().replace("\r\n", "\n"), "")
            .lines().filterNot { BUILD_LINE_RE.containsMatchIn(it.trim()) }.joinToString("\n").trim()
        val lines = text.lines()
        val first = lines.indexOfFirst { it.isNotBlank() }
        if (first >= 0 && TITLE_LINE_RE.matches(lines[first].trim())) {
            return lines.drop(first + 1).joinToString("\n").trim()
        }
        return text
    }

    /**
     * Simple markdown to blocks: "#" headings, "-", "*", "+" or "1." bullets (indented two or more
     * spaces: nested), paragraphs. A wrapped line continues the bullet or paragraph before it; a
     * blank line ends it. Bullets saying "No notes" and headings with nothing under them are dropped.
     */
    fun parse(text: String): List<Block> {
        val out = ArrayList<Block>()
        var kind = 0 // 0 none, 1 bullet, 2 paragraph
        var level = 0
        val buf = StringBuilder()
        fun flush() {
            val t = buf.toString().trim()
            if (t.isNotEmpty() && !t.equals("No notes", ignoreCase = true)) out += if (kind == 1) Block.Bullet(t, level) else Block.Paragraph(t)
            buf.setLength(0)
            kind = 0
        }
        for (raw in text.lines()) {
            val line = raw.trimEnd()
            if (line.isBlank()) {
                flush()
                continue
            }
            val heading = HEADING_RE.matchEntire(line.trim())
            if (heading != null) {
                flush()
                heading.groupValues[1].trim().takeIf { it.isNotEmpty() }?.let { out += Block.Heading(it) }
                continue
            }
            val bullet = BULLET_RE.matchEntire(line)
            if (bullet != null) {
                flush()
                kind = 1
                level = if (bullet.groupValues[1].length >= 2) 1 else 0
                buf.append(bullet.groupValues[2].trim())
                continue
            }
            if (kind == 0) kind = 2
            if (buf.isNotEmpty()) buf.append(' ')
            buf.append(line.trim())
        }
        flush()
        // A heading with nothing under it (before the next heading or the end) is dropped
        return out.filterIndexed { i, b -> b !is Block.Heading || (out.getOrNull(i + 1)?.let { it !is Block.Heading } ?: false) }
    }

    /**
     * A line's runs: `**bold**` / `__bold__` and `` `code` ``; a link `[text](url)` keeps its text.
     * An unclosed marker is kept as it is.
     */
    fun inline(text: String): List<Span> {
        val plain = LINK_RE.replace(text) { it.groupValues[1] }
        val out = ArrayList<Span>()
        val buf = StringBuilder()
        var i = 0
        fun emit(span: Span) {
            if (buf.isNotEmpty()) {
                out += Span(buf.toString())
                buf.setLength(0)
            }
            if (span.text.isNotEmpty()) out += span
        }
        while (i < plain.length) {
            val two = if (i + 1 < plain.length) plain.substring(i, i + 2) else ""
            if (two == "**" || two == "__") {
                val end = plain.indexOf(two, i + 2)
                if (end > i + 2) {
                    emit(Span(plain.substring(i + 2, end), bold = true))
                    i = end + 2
                    continue
                }
            }
            if (plain[i] == '`') {
                val end = plain.indexOf('`', i + 1)
                if (end > i + 1) {
                    emit(Span(plain.substring(i + 1, end), code = true))
                    i = end + 1
                    continue
                }
            }
            buf.append(plain[i])
            i++
        }
        if (buf.isNotEmpty()) out += Span(buf.toString())
        return out
    }

    private val LINK_RE = Regex("""\[([^\]]+)]\((https?://[^)\s]+)\)""")

    /** -1, 0 or 1 comparing "1.1.0" and "1.10" part by part (a missing part is 0). */
    fun compareVersions(a: String, b: String): Int {
        val x = a.trim().split('.').map { it.toIntOrNull() ?: 0 }
        val y = b.trim().split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val c = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 })
            if (c != 0) return c.coerceIn(-1, 1)
        }
        return 0
    }

    /**
     * The stable version a build stands on: a stable release's own version, or the version a
     * nightly's name starts with ("1.1.0-abc1234" → "1.1.0", the latest stable release when it was
     * built); null when it isn't known (a local build, or no versionName stored).
     */
    fun baseVersion(build: UpdateVersion.BuildId, versionName: String?): String? {
        if (build.isStable) return build.version
        if (build.sha.isEmpty()) return null
        val prefix = versionName?.trim()?.substringBeforeLast('-', "").orEmpty()
        return prefix.takeIf { VERSION_RE.matches(it) }
    }

    /**
     * GitHub's releases list to the stable releases (v1.2.3 tags, published, not pre-releases, with a
     * build marker), newest first by version. Throws on JSON that isn't a list.
     */
    fun parseReleases(json: String): List<Release> {
        val list = JSONArray(json)
        val out = ArrayList<Release>()
        for (i in 0 until list.length()) {
            val r = list.optJSONObject(i) ?: continue
            val tag = r.optString("tag_name").trim()
            if (!UpdateVersion.isStableRelease(tag, r.optBoolean("prerelease"), r.optBoolean("draft"))) continue
            val version = STABLE_TAG_RE.matchEntire(tag)?.groupValues?.get(1) ?: continue
            val body = r.optString("body")
            val build = MARKER_BUILD_RE.find(body)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            out += Release(
                version = version,
                build = build,
                date = r.optString("published_at").ifEmpty { r.optString("created_at") },
                url = r.optString("html_url"),
                blocks = parse(clean(body)),
            )
        }
        return out.sortedWith { a, b -> compareVersions(b.version, a.version) }
    }

    private val MARKER_BUILD_RE = Regex("""<!--\s*build:\s*(\d+)\s+sha:""")

    /**
     * The releases between [from] (the build you have; [fromVersionName] its versionName) and [to]
     * (a stable release), newest first: no newer than [to], newer than [from]'s stable version when
     * known, and, when [from] is a nightly with a build number, built after it (a nightly named after
     * an old version, "1.0.0-abc1234" from before the name followed the releases, doesn't pull in
     * releases it already had). Just [to] when nothing else is left.
     */
    fun between(
        releases: List<Release>,
        from: UpdateVersion.BuildId,
        fromVersionName: String?,
        to: UpdateVersion.BuildId,
    ): List<Release> {
        if (!to.isStable) return emptyList()
        val base = baseVersion(from, fromVersionName)
        val picked = releases.filter { r ->
            compareVersions(r.version, to.version) <= 0 &&
                (base == null || compareVersions(r.version, base) > 0) &&
                (from.isStable || from.build <= 0 || r.build <= 0 || r.build > from.build) &&
                (base != null || from.build > 0 || compareVersions(r.version, to.version) == 0)
        }
        return picked.ifEmpty { releases.filter { compareVersions(it.version, to.version) == 0 } }
    }
}
