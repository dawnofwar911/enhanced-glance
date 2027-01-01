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

/**
 * The in-app updater's pure logic (ported from Origami's NightlyBuildsRepository companion):
 * which build is installed, which build an asset of the rolling nightly release is, and whether
 * that one is newer. No Android calls, so it runs in JVM unit tests (UpdateVersionTest).
 *
 * CI names each APK `EnhancedGlance-<branch>-<build number>-<short sha>.apk` (build number = run number + BUILD_NUMBER_OFFSET) and bakes the same run
 * number into versionCode and the short sha into versionName ("<appVersion>-<sha>", appVersion from gradle.properties, e.g. "1.1.0-abc1234";
 * earlier builds read "1.0.0-<sha>" or "0.1.0-<sha>": only the sha after the last "-" counts). A local build has
 * versionCode 1 and versionName "<appVersion>-local", which counts as "unknown", so any nightly is offered.
 * A stable release (release.yml, built on its v1.2.3 tag) has versionName exactly "1.2.3", no sha, and
 * its own build number as versionCode; the app shows it as "1.2.3" with no build number or commit.
 */
object UpdateVersion {
    /** A build: the CI run number (0 = unknown, a local build) and its short commit sha ("" = unknown). */
    data class BuildId(val build: Int, val sha: String, val version: String = "") {
        val label: String get() = when {
            version.isNotEmpty() && build > 0 -> "$version · $build"
            build > 0 && sha.isNotEmpty() -> "$build · $sha"
            build > 0 -> "$build"
            else -> "local"
        }

        /** A stable release ("1.0.0"), not a nightly, pull request or local build. */
        val isStable: Boolean get() = version.isNotEmpty()

        /**
         * As the app shows it: "1.0.0" for a stable release (no build number or commit), "build 151 ·
         * abc1234" for a nightly, "local build" for a build of your own.
         */
        val display: String get() = when {
            version.isNotEmpty() -> version
            build > 0 && sha.isNotEmpty() -> "build $build · $sha"
            build > 0 -> "build $build"
            else -> "local build"
        }
    }

    private val STABLE_VERSION_RE = Regex("""^\d+(\.\d+)*$""")

    private val ASSET_RE = Regex("""^EnhancedGlance-(.+)-(\d+)-([0-9a-fA-F]{7,40})\.apk$""")
    private val SHA_RE = Regex("""^[0-9a-fA-F]{7,40}$""")

    /** The build an asset name stands for, or null when it isn't one of ours. */
    fun parseAsset(name: String): BuildId? {
        val m = ASSET_RE.matchEntire(name.trim()) ?: return null
        val build = m.groupValues[2].toIntOrNull() ?: return null
        return BuildId(build, m.groupValues[3].lowercase())
    }

    /** The main-branch APK among a release's assets (a branch build only when there is no main one). */
    fun pickAsset(names: List<String>): String? {
        val ours = names.filter { parseAsset(it) != null }
        return ours.firstOrNull { ASSET_RE.matchEntire(it)?.groupValues?.get(1) == "main" } ?: ours.firstOrNull()
    }

    /**
     * The installed build from BuildConfig: versionCode is the build number, versionName ends in the
     * sha, or is just the version ("1.0.0") for a stable release.
     */
    fun installed(versionCode: Int, versionName: String): BuildId {
        // A stable release: no sha, its versionCode is its build number (1 would be a local build).
        val plain = versionName.trim()
        if (STABLE_VERSION_RE.matches(plain) && versionCode > 1) return BuildId(versionCode, "", plain)
        val sha = versionName.substringAfterLast('-', "").takeIf { SHA_RE.matches(it) }?.lowercase().orEmpty()
        // CI always has a sha; versionCode 1 without one is a local build.
        val build = if (sha.isEmpty()) 0 else versionCode.coerceAtLeast(0)
        return BuildId(build, sha)
    }

    /**
     * Newer only when it is a different commit and, for a CI build, a later run of the same
     * workflow (pull request builds share the run numbers, so a newer PR build installed is not
     * offered an older nightly). An unknown (local) installed build is offered any other commit.
     */
    fun isNewer(latest: BuildId, installed: BuildId): Boolean {
        if (latest.sha.isEmpty()) return false
        val a = latest.sha.lowercase()
        val b = installed.sha.lowercase()
        val sameCommit = b.isNotEmpty() && (a.startsWith(b) || b.startsWith(a))
        if (sameCommit) return false
        return installed.build == 0 || latest.build > installed.build
    }

    /** About's Version row: "1.0.0" for a stable release, "1.1.0-abc1234 (151)" for any other build. */
    fun versionText(versionCode: Int, versionName: String): String =
        if (installed(versionCode, versionName).isStable) versionName.trim() else "$versionName ($versionCode)"

    /**
     * About › Updates › Latest release / Latest nightly build: the GitHub page of [channel]'s newest
     * build ([repoUrl] is https://github.com/owner/repo).
     */
    fun releasePage(channel: Channel, repoUrl: String, nightlyTag: String): String = when (channel) {
        Channel.STABLE -> "$repoUrl/releases/latest"
        Channel.NIGHTLY -> "$repoUrl/releases/tag/$nightlyTag"
    }

    /** Where updates come from (Settings › About › Updates › Update channel). */
    enum class Channel(val key: String) {
        /** The latest v* GitHub release that isn't a pre-release (GitHub's releases/latest). */
        STABLE("stable"),

        /** The rolling glance-nightly pre-release: a build of every merge to main. */
        NIGHTLY("nightly"),
        ;

        companion object {
            /** A stored choice; none yet (a fresh install, or one from before channels) is Stable. */
            fun fromKey(key: String?): Channel = entries.firstOrNull { it.key == key } ?: STABLE
        }
    }

    /** What a check found, compared with the installed build. */
    enum class Verdict { NEWER, UP_TO_DATE, AHEAD_OF_STABLE }

    private val STABLE_TAG_RE = Regex("""^v\d+(\.\d+)*$""")
    private val STABLE_ASSET_RE = Regex("""^EnhancedGlance-(\d+(?:\.\d+)*)\.apk$""")
    private val BUILD_MARKER_RE = Regex("""<!--\s*build:\s*(\d+)\s+sha:\s*([0-9a-fA-F]{7,40})\s*-->""")

    /** A stable release: a v1.2.3 tag, published, not a pre-release (the rolling nightly is one). */
    fun isStableRelease(tag: String, prerelease: Boolean, draft: Boolean): Boolean =
        !prerelease && !draft && STABLE_TAG_RE.matches(tag.trim())

    /** The stable release's APK, `EnhancedGlance-<version>.apk`. */
    fun pickStableAsset(names: List<String>): String? = names.firstOrNull { STABLE_ASSET_RE.matches(it.trim()) }

    /**
     * A stable release's build: the APK's name carries only the version, so its build number
     * (versionCode) and commit come from the hidden marker in the release notes,
     * `<!-- build: 246 sha: 1a2b3c4 -->` ([buildMarker]). Null without one: a stable release whose
     * build can't be compared is never offered.
     */
    fun parseStable(tag: String, assetName: String, body: String?): BuildId? {
        val m = BUILD_MARKER_RE.find(body.orEmpty()) ?: return null
        val build = m.groupValues[1].toIntOrNull()?.takeIf { it > 0 } ?: return null
        val version = STABLE_ASSET_RE.matchEntire(assetName.trim())?.groupValues?.get(1)
            ?: tag.trim().removePrefix("v")
        return BuildId(build, m.groupValues[2].lowercase(), version)
    }

    /** The hidden line a stable release's notes carry for [parseStable]. */
    fun buildMarker(build: Int, sha: String): String = "<!-- build: $build sha: ${sha.lowercase()} -->"

    /** Release notes without the build marker (What's new shows them). */
    fun stripBuildMarker(body: String?): String = BUILD_MARKER_RE.replace(body.orEmpty(), "").trim()

    /**
     * Compares by build number (versionCode) and never offers a downgrade. Stable: a later build is
     * newer, the same build is up to date, and an installed build later than the stable release (a
     * newer nightly) is ahead of it, so nothing is offered until a stable release passes it.
     * Nightly: [isNewer]. An unknown (local) installed build is offered either channel's build.
     */
    fun verdict(channel: Channel, latest: BuildId, installed: BuildId): Verdict = when (channel) {
        Channel.NIGHTLY -> if (isNewer(latest, installed)) Verdict.NEWER else Verdict.UP_TO_DATE
        Channel.STABLE -> when {
            latest.build <= 0 -> Verdict.UP_TO_DATE
            installed.build == 0 || latest.build > installed.build -> Verdict.NEWER
            latest.build == installed.build -> Verdict.UP_TO_DATE
            else -> Verdict.AHEAD_OF_STABLE
        }
    }

    /** The downloaded APK's versionCode must be above the installed build's (never a downgrade). */
    fun installAllowed(apkVersionCode: Long, installed: BuildId): Boolean =
        installed.build == 0 || apkVersionCode > installed.build

    /** "sha256:abc…" (GitHub's release asset digest) to the lowercase hex, or null. */
    fun sha256FromDigest(digest: String?): String? {
        val d = digest?.trim().orEmpty()
        if (!d.startsWith("sha256:", ignoreCase = true)) return null
        val hex = d.substringAfter(':').lowercase()
        return hex.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
    }

    /** "7.4 MB" for a byte count; blank for an unknown size. */
    fun sizeLabel(bytes: Long): String = when {
        bytes <= 0 -> ""
        bytes < 1024 * 1024 -> "${(bytes + 1023) / 1024} KB"
        else -> String.format(java.util.Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
    }
}
