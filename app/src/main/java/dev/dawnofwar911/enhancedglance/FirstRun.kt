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

    /**
     * Whether "What's new" pops up after this launch. [lastSeen] is the build whose notes were last
     * shown or skipped (0 = never stored), [current] this build (versionCode). A fresh install
     * stores its build without a sheet; an install from before the sheet existed ([existing]) gets
     * the sheet once; a local build (versionCode 1, no notes) never pops up.
     */
    fun shouldShowWhatsNew(lastSeen: Int, current: Int, existing: Boolean, hasNotes: Boolean): Boolean {
        if (!hasNotes || current <= 1) return false
        if (lastSeen <= 0) return existing
        return current > lastSeen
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
