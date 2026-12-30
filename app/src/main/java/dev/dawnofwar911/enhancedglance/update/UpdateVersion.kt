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
 * number into versionCode and the short sha into versionName ("0.1.0-<sha>"). A local build has
 * versionCode 1 and versionName "0.1.0-local", which counts as "unknown", so any nightly is offered.
 */
object UpdateVersion {
    /** A build: the CI run number (0 = unknown, a local build) and its short commit sha ("" = unknown). */
    data class BuildId(val build: Int, val sha: String) {
        val label: String get() = when {
            build > 0 && sha.isNotEmpty() -> "$build · $sha"
            build > 0 -> "$build"
            else -> "local"
        }
    }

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

    /** The installed build from BuildConfig: versionCode is the run number, versionName ends in the sha. */
    fun installed(versionCode: Int, versionName: String): BuildId {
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
