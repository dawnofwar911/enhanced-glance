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
 * newest first, merge commits included, at most [MAX_COMMITS].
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

    /** One commit card: the first line of the message, its first body line, author, commit, date. */
    data class Commit(
        val sha: String,
        val title: String,
        val detail: String,
        val author: String,
        val date: String,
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
    }

    sealed interface Result {
        /** Newest first; [total] is how many commits GitHub counted (more than shown when over [MAX_COMMITS]). */
        data class Commits(val commits: List<Commit>, val total: Int) : Result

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
     * The compare answer as cards, newest first (GitHub lists oldest first), at most [MAX_COMMITS].
     * Throws on JSON that isn't a compare answer.
     */
    fun parseCompare(json: String): Result.Commits {
        val root = JSONObject(json)
        val list = root.getJSONArray("commits")
        val commits = ArrayList<Commit>(list.length())
        for (i in 0 until list.length()) {
            val c = list.optJSONObject(i) ?: continue
            val sha = c.optString("sha")
            val detailObj = c.optJSONObject("commit") ?: continue
            val message = detailObj.optString("message")
            val gitAuthor = detailObj.optJSONObject("author")
            // Origami shows the git author's name; fall back to the GitHub login
            val author = gitAuthor?.optString("name").orEmpty().ifEmpty {
                c.optJSONObject("author")?.optString("login").orEmpty()
            }
            commits += Commit(
                sha = sha,
                title = title(message),
                detail = detail(message),
                author = author,
                date = gitAuthor?.optString("date").orEmpty(),
            )
        }
        val total = root.optInt("total_commits", commits.size).coerceAtLeast(commits.size)
        return Result.Commits(commits.asReversed().take(MAX_COMMITS), total)
    }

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
     * The release notes' bullets ("- Title (#12)") without the build line, the heading or the
     * hidden build marker; any other non-blank line when there are no bullets. "No notes" is none.
     */
    fun releaseNotes(body: String?): List<String> {
        val lines = UpdateVersion.stripBuildMarker(body).lines().map { it.trim() }.filter { it.isNotEmpty() }
        val bullets = lines.filter { it.startsWith("- ") || it.startsWith("* ") }.map { it.drop(2).trim() }
        val picked = bullets.ifEmpty {
            lines.filterNot { it.startsWith("#") || BUILD_LINE_RE.containsMatchIn(it) }
        }
        return picked.filterNot { it.equals("No notes", ignoreCase = true) || it.isEmpty() }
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
