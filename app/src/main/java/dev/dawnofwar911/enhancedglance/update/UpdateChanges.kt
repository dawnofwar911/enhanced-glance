/*
 * Copyright (c) 2024, Lawnchair
 * Copyright (c) 2026 dawnofwar911 (Origami / Enhanced Glance changes)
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

import java.time.Instant
import java.util.concurrent.TimeUnit
import org.json.JSONObject

/**
 * The commits between the installed build and the offered one, for the Updates sheet
 * ([UpdatesSheet]). Ported from Origami's updater, itself Lawnchair's (dawnofwar911/origami @
 * 619582e1: ui/preferences/about/ChangesDialog.kt for the card text and the age, GithubService.kt
 * `compareCommits` and NightlyBuildsRepository `getCommitsSinceCurrentVersion` for the range):
 * GitHub's public compare API, `repos/{owner}/{repo}/compare/{base}...{head}` with no token,
 * newest first, at most [MAX_COMMITS]: one card per merged pull request (titled with the pull
 * request's title) and per commit made straight on main; branch commits and release pull requests
 * are left out ([parseCompare]). A stable release offered shows release notes instead
 * ([UpdateReleaseNotes], [Result.Releases]).
 *
 * The range: a nightly compares the installed build's commit (the sha in versionName) with the
 * offered nightly's (the sha in its asset name); a stable release compares tags (`v1.0.0...v1.1.0`),
 * or the installed nightly's commit with the offered tag. When there is no range (a local build)
 * or GitHub can't answer (rate limit, offline, unknown commit) the sheet shows the build numbers and
 * the release notes instead ([Result.Fallback]). Pure logic, no Android calls (UpdateChangesTest).
 */
object UpdateChanges {
    /** Origami's MAX_FALLBACK_COMMITS. */
    const val MAX_COMMITS = 30

    /**
     * One card: a merged pull request (its title, [pr] its number, [sha] the merge commit) or a
     * commit made straight on main (its first line, [pr] 0). [detail] is the commit's first body
     * line, empty for a pull request (the merge message only repeats the title).
     */
    data class Commit(
        val sha: String,
        val title: String,
        val detail: String,
        val author: String,
        val date: String,
        val pr: Int = 0,
    ) {
        val shortSha: String get() = sha.take(7)
    }

    /** Why the sheet shows release notes instead of commits. */
    enum class Why {
        RATE_LIMITED,
        OFFLINE,
        UNAVAILABLE,

        /** The installed build is one of your own: no commit to compare. */
        NO_RANGE,

        /** After an update: the build updated from isn't known (stored before its versionName was kept). */
        NO_PREVIOUS,

        /** GitHub didn't answer within [SHEET_WAIT_MS], so the sheet opened with the notes (the answer is cached when it comes). */
        SLOW,
    }

    /**
     * How long a tap on Download and install (or the after-update sheet) waits for the changes
     * before the sheet opens anyway with the release notes: the sheet opens already filled, so it
     * rises once to its final height instead of opening short with a spinner and jumping up.
     */
    const val SHEET_WAIT_MS = 3_000L

    sealed interface Result {
        /**
         * Newest first; [total] is how many cards there are (more than shown when over [MAX_COMMITS]).
         * [versionOnly]: GitHub listed commits but they only bump the version (no cards; the sheet
         * says "Nothing to list").
         */
        data class Commits(val commits: List<Commit>, val total: Int, val versionOnly: Boolean = false) : Result

        /**
         * A stable release offered or installed: the GitHub release notes of each stable release
         * between the two builds, newest first ([UpdateReleaseNotes]).
         */
        data class Releases(val releases: List<UpdateReleaseNotes.Release>) : Result

        /** No commit list: the offered build's release notes (bullets), possibly none. */
        data class Fallback(val why: Why, val notes: List<String>) : Result
    }

    /** The compare range (base to head), or null when the installed build has no commit or tag to compare. */
    data class Range(val base: String, val head: String) {
        /** A file name for the cached answer: the range, safe for any file system. */
        val cacheKey: String get() = "$base...$head".replace(Regex("[^A-Za-z0-9._-]"), "_")
    }

    /**
     * Nightly: installed sha ... offered sha. Stable release offered: installed tag (`v1.0.0`, a
     * stable install) or installed sha (a nightly install) ... the offered tag.
     */
    fun range(installed: UpdateVersion.BuildId, latest: UpdateVersion.BuildId): Range? {
        val base = when {
            installed.isStable -> "v${installed.version}"
            else -> installed.sha
        }
        val head = when {
            latest.isStable -> "v${latest.version}"
            else -> latest.sha
        }
        if (base.isEmpty() || head.isEmpty() || base.equals(head, ignoreCase = true)) return null
        return Range(base, head)
    }

    fun compareUrl(owner: String, repo: String, range: Range): String =
        "https://api.github.com/repos/$owner/$repo/compare/${range.base}...${range.head}"

    /** GitHub's commit page for a card's tap. */
    fun commitUrl(owner: String, repo: String, sha: String): String = "https://github.com/$owner/$repo/commit/$sha"

    /**
     * The compare answer as cards, newest first (GitHub lists oldest first), at most [MAX_COMMITS]:
     * one card per pull request merged into main, titled with the pull request's title (the merge
     * commit's message after the blank line), and one per commit made straight on main (its first
     * line). The pull requests' own branch commits are left out: only commits on main's first-parent
     * line from the newest commit count, so a branch's "fix typo" never shows. Release bumps
     * ("Release 1.1.1", the version bump before a tag, as a pull request or a commit) are left out
     * too; when nothing else is left the answer is [Result.Commits.versionOnly].
     * [Result.Commits.total] is the number of cards. Throws on JSON that isn't a compare answer.
     */
    fun parseCompare(json: String): Result.Commits {
        val root = JSONObject(json)
        val list = root.getJSONArray("commits")
        data class Raw(val sha: String, val parents: List<String>, val message: String, val author: String, val date: String)
        val raws = ArrayList<Raw>(list.length())
        for (i in 0 until list.length()) {
            val c = list.optJSONObject(i) ?: continue
            val detailObj = c.optJSONObject("commit") ?: continue
            val gitAuthor = detailObj.optJSONObject("author")
            val parentsJson = c.optJSONArray("parents")
            val parents = (0 until (parentsJson?.length() ?: 0)).mapNotNull { parentsJson?.optJSONObject(it)?.optString("sha")?.takeIf(String::isNotEmpty) }
            raws += Raw(
                sha = c.optString("sha"),
                parents = parents,
                message = detailObj.optString("message"),
                // Origami shows the git author's name; fall back to the GitHub login
                author = gitAuthor?.optString("name").orEmpty().ifEmpty { c.optJSONObject("author")?.optString("login").orEmpty() },
                date = gitAuthor?.optString("date").orEmpty(),
            )
        }
        // Main's line: from the newest commit (the one no other listed commit has as a parent), follow
        // first parents while they are in the list.
        val bySha = raws.associateBy { it.sha }
        val parentOfSomething = raws.flatMap { it.parents }.toSet()
        val head = raws.lastOrNull { it.sha !in parentOfSomething } ?: raws.lastOrNull()
        val mainLine = LinkedHashSet<String>()
        var at = head
        while (at != null && mainLine.add(at.sha)) at = at.parents.firstOrNull()?.let { bySha[it] }
        val cards = raws.filter { it.sha in mainLine }.map { r ->
            val merge = mergedPullRequest(r.message)
            if (merge != null) {
                Commit(sha = r.sha, title = merge.second, detail = "", author = r.author, date = r.date, pr = merge.first)
            } else {
                Commit(sha = r.sha, title = title(r.message), detail = detail(r.message), author = r.author, date = r.date, pr = squashedPullRequest(r.message))
            }
        }
        val kept = cards.filterNot { isReleaseBump(it.title) }
        return Result.Commits(kept.asReversed().take(MAX_COMMITS), kept.size, versionOnly = kept.isEmpty() && cards.isNotEmpty())
    }

    private val MERGE_PR_RE = Regex("""^Merge pull request #(\d+) from \S+""")
    private val SQUASH_PR_RE = Regex("""\(#(\d+)\)\s*$""")
    private val RELEASE_PR_RE = Regex("""^(Release|Bump version to|Version) v?\d+(\.\d+)+\.?$""", RegexOption.IGNORE_CASE)

    /**
     * A GitHub merge commit ("Merge pull request #54 from owner/branch", a blank line, the pull
     * request's title): its number and title (the branch name when the title is missing), else null.
     */
    fun mergedPullRequest(message: String): Pair<Int, String>? {
        val first = message.substringBefore('\n').trim()
        val m = MERGE_PR_RE.find(first) ?: return null
        val number = m.groupValues[1].toIntOrNull() ?: return null
        val prTitle = detail(message).ifEmpty { first.substringAfter(" from ").substringAfter('/').ifEmpty { first } }
        return number to prTitle.take(100)
    }

    /** A squash-merged pull request's number from its title ("Fix timers (#12)"), else 0. */
    fun squashedPullRequest(message: String): Int =
        SQUASH_PR_RE.find(title(message))?.groupValues?.get(1)?.toIntOrNull() ?: 0

    /** A release bump's title: "Release 1.1.1" (the version bump merged before a tag). */
    fun isReleaseBump(title: String): Boolean = RELEASE_PR_RE.matches(title.trim())

    /** GitHub's page for a card's tap: the pull request, or the commit for a commit on main. */
    fun cardUrl(owner: String, repo: String, commit: Commit): String =
        if (commit.pr > 0) "https://github.com/$owner/$repo/pull/${commit.pr}" else commitUrl(owner, repo, commit.sha)

    /** The first line of a commit message (Origami: up to 100 characters). */
    fun title(message: String): String = message.substringBefore('\n').trim().take(100)

    /** The first non-blank line after the title, or "" (shown in grey under the meta line). */
    fun detail(message: String): String =
        message.substringAfter('\n', "").lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty().take(200)

    /** Why a failed compare falls back: 403/429 is GitHub's rate limit, no HTTP answer is offline. */
    fun whyFor(httpCode: Int?): Why = when (httpCode) {
        null -> Why.OFFLINE
        403, 429 -> Why.RATE_LIMITED
        else -> Why.UNAVAILABLE
    }

    /**
     * When to try GitHub again after a rate limit: its `x-ratelimit-reset` (Unix seconds), else
     * `retry-after` (seconds), else a minute from [nowMs].
     */
    fun retryAt(nowMs: Long, resetHeader: String?, retryAfterHeader: String?): Long {
        resetHeader?.trim()?.toLongOrNull()?.takeIf { it > 0 }?.let { return it * 1000 }
        retryAfterHeader?.trim()?.toLongOrNull()?.takeIf { it > 0 }?.let { return nowMs + it * 1000 }
        return nowMs + TimeUnit.MINUTES.toMillis(1)
    }

    /**
     * The release notes' bullets ("- Title (#12)", a wrapped bullet joined into one line) without
     * the build line, the headings, the "Enhanced Glance 1.1.1." line or the hidden build marker; the
     * other lines when there are no bullets. "No notes" is none. Markdown emphasis stays in (the sheet
     * draws it, [UpdateReleaseNotes.inline]).
     */
    fun releaseNotes(body: String?): List<String> {
        val blocks = UpdateReleaseNotes.parse(UpdateReleaseNotes.clean(body))
        val bullets = blocks.filterIsInstance<UpdateReleaseNotes.Block.Bullet>().map { it.text }
        val picked = bullets.ifEmpty {
            blocks.filterIsInstance<UpdateReleaseNotes.Block.Paragraph>().map { it.text }.filterNot { BUILD_LINE_RE.containsMatchIn(it) }
        }
        return picked.map { it.trim() }.filterNot { it.equals("No notes", ignoreCase = true) || it.isEmpty() }
    }

    private val BUILD_LINE_RE = Regex("""^Build \d+ from [0-9a-fA-F]{7,40}\b""")

    /** The sheet's line under "Updates": what is installed and what is offered. */
    data class Header(val versions: Boolean, val from: String, val to: String)

    /**
     * Both stable: versions ("1.0.0 → 1.1.0"). Otherwise build numbers ("Build #390 → #394"), the
     * offered stable release by its version; an empty [Header.from] is a local build.
     */
    fun header(installed: UpdateVersion.BuildId, latest: UpdateVersion.BuildId): Header = when {
        installed.isStable && latest.isStable -> Header(true, installed.version, latest.version)
        else -> Header(
            versions = false,
            from = if (installed.build > 0) "#${installed.build}" else "",
            to = if (latest.isStable) latest.version else "#${latest.build}",
        )
    }

    /** Units of a commit's age, as Origami's ChangesDialog counts them ("8m", "3h", "2d"). */
    enum class AgeUnit { JUST_NOW, MINUTES, HOURS, DAYS, WEEKS, MONTHS, YEARS }

    data class Age(val unit: AgeUnit, val count: Long)

    /** How long ago [iso] was at [nowMs]; null when it can't be read (the sheet then shows the date). */
    fun age(nowMs: Long, iso: String): Age? {
        val then = runCatching { Instant.parse(iso).toEpochMilli() }.getOrNull() ?: return null
        val diff = (nowMs - then).coerceAtLeast(0)
        val days = TimeUnit.MILLISECONDS.toDays(diff)
        return when {
            diff < TimeUnit.MINUTES.toMillis(1) -> Age(AgeUnit.JUST_NOW, 0)
            diff < TimeUnit.HOURS.toMillis(1) -> Age(AgeUnit.MINUTES, TimeUnit.MILLISECONDS.toMinutes(diff))
            diff < TimeUnit.DAYS.toMillis(1) -> Age(AgeUnit.HOURS, TimeUnit.MILLISECONDS.toHours(diff))
            days < 7 -> Age(AgeUnit.DAYS, days)
            days < 30 -> Age(AgeUnit.WEEKS, days / 7)
            days < 365 -> Age(AgeUnit.MONTHS, days / 30)
            else -> Age(AgeUnit.YEARS, days / 365)
        }
    }
}
