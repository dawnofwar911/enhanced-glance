/*
 * Copyright (C) 2026 dawnofwar911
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

package dev.dawnofwar911.enhancedglance

import dev.dawnofwar911.enhancedglance.update.UpdateVersion

/**
 * The pure rules behind the first-run setup and the "What's new" sheet (docs/SETTINGS.md): who
 * sees the setup by themselves, which of its steps show, and when a new build's notes pop up.
 * No Android calls, so they run in JVM unit tests (FirstRunTest).
 */
internal object FirstRun {

    /** What is known about this install when the settings open. */
    data class Install(
        /** The setup was finished or skipped before (or this install was marked as an existing one). */
        val setupDone: Boolean,
        /** The settings had been opened before this launch (Origami's pref_hasOpenedSettings). */
        val openedBefore: Boolean,
        /**
         * A card switch has a stored value, so someone set the cards up already. Only the switches
         * count: the app stores other values by itself (the last location, the front card).
         */
        val cardSwitchStored: Boolean,
    ) {
        /**
         * An install that was in use before the setup existed: it never gets the setup by itself.
         * A placed widget doesn't count, since a new user may add the widget before opening the app.
         */
        val existing: Boolean get() = openedBefore || cardSwitchStored
    }

    /** The stored keys that are card switches (Origami's enable_smartspace_* keys). */
    fun isCardSwitchKey(name: String): Boolean = name.startsWith("enable_smartspace_") && name != "enable_smartspace_onboarding"

    /** Whether the setup opens by itself: only on a fresh install that never finished or skipped it. */
    fun shouldShowSetup(install: Install): Boolean = !install.setupDone && !install.existing

    /** The setup's pages, in order. */
    enum class Step { WELCOME, PERMISSIONS, CARDS, FOLLOW, WIDGET }

    /**
     * The pages to show: the follow-ups (football teams, F1 drivers) only while one of those cards
     * is on, so turning a card on in the cards page adds the page after it.
     */
    fun steps(footballOn: Boolean, f1On: Boolean): List<Step> = buildList {
        add(Step.WELCOME)
        add(Step.PERMISSIONS)
        add(Step.CARDS)
        if (footballOn || f1On) add(Step.FOLLOW)
        add(Step.WIDGET)
    }

    /** What opens by itself after this launch ([afterUpdate]); never more than one sheet. */
    enum class AfterUpdate {
        /** Nothing: a fresh install, the same build as last time, a local build, or the switch is off. */
        NONE,

        /** A nightly, pull request or main build: the Updates sheet, the commits since the build last seen. */
        UPDATES,

        /**
         * A stable release whose bundled notes weren't seen yet: the Updates sheet with the GitHub
         * release notes of each stable release since the build last seen.
         */
        RELEASE_NOTES,
    }

    /**
     * What pops up after this launch. [lastSeenBuild] and [lastSeenVersion] are the versionCode and
     * versionName stored at the last launch (0 / null = never stored; an install from before the
     * versionName was kept has only the code), [lastSeenNotesKey] the key ([notesKey]) of the stable
     * release notes last shown. [current] is this build, [currentCode] and [currentVersion] its
     * versionCode and versionName, [currentNotesKey] the key of its bundled notes ("" = none).
     *
     * A fresh install stores its build without a sheet; an install from before What's new existed
     * ([existing]) gets one once. A nightly gets only the Updates sheet (the old release notes sheet
     * showed a stable release's or the previous nightly's notes); a stable release gets only the
     * release notes, and only when they differ from the ones last shown. A local build never pops up.
     */
    fun afterUpdate(
        lastSeenBuild: Int,
        lastSeenVersion: String?,
        lastSeenNotesKey: String?,
        current: UpdateVersion.BuildId,
        currentCode: Int,
        currentVersion: String,
        currentNotesKey: String,
        existing: Boolean,
        enabled: Boolean,
    ): AfterUpdate {
        if (!enabled) return AfterUpdate.NONE
        // A build of your own (versionCode 1, no commit) never pops up.
        if (!current.isStable && (current.build <= 0 || current.sha.isEmpty())) return AfterUpdate.NONE
        val updated = when {
            lastSeenBuild <= 0 && lastSeenVersion.isNullOrEmpty() -> existing
            !lastSeenVersion.isNullOrEmpty() -> lastSeenVersion.trim() != currentVersion.trim() && currentCode >= lastSeenBuild
            else -> currentCode > lastSeenBuild
        }
        if (!updated) return AfterUpdate.NONE
        if (!current.isStable) return AfterUpdate.UPDATES
        return if (currentNotesKey.isNotEmpty() && currentNotesKey != lastSeenNotesKey) AfterUpdate.RELEASE_NOTES else AfterUpdate.NONE
    }

    /** A short key for a set of release notes, to tell whether a stable release's notes changed; "" for none. */
    fun notesKey(notes: List<String>): String =
        if (notes.isEmpty()) "" else Integer.toHexString(notes.joinToString("\n").hashCode())

    /**
     * The build last seen, for the Updates sheet's range: its sha comes from the stored versionName
     * ("1.1.0-abc1234"); an install from before that was stored has only the build number (no range,
     * so the sheet shows this build's notes).
     */
    fun lastSeen(lastSeenBuild: Int, lastSeenVersion: String?): UpdateVersion.BuildId =
        if (lastSeenVersion.isNullOrEmpty()) {
            UpdateVersion.BuildId(lastSeenBuild.coerceAtLeast(0), "")
        } else {
            UpdateVersion.installed(lastSeenBuild, lastSeenVersion)
        }

    /**
     * The release notes bundled by CI (app/src/main/assets/release_notes.txt): one change per
     * line, "- " bullets stripped; blank lines and "#" comments (the placeholder a local build
     * keeps) dropped.
     */
    fun parseNotes(text: String): List<String> = text.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .map { it.replace(BULLET, "").trim() }
        .filter { it.isNotEmpty() }
        .toList()

    private val BULLET = Regex("""^[-*](\s+|$)""")

    /** Whether the home app asks for our launcher API permission (it can show the cards itself). */
    fun homeSupportsLauncherApi(requestedPermissions: Collection<String>?, readGlancePermission: String): Boolean =
        requestedPermissions?.any { it == readGlancePermission || it.endsWith(".permission.READ_GLANCE") } == true
}
