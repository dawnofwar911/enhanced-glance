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

package dev.dawnofwar911.enhancedglance.smartspace.glance

import android.content.SharedPreferences

/**
 * One-time clean-up for the removed launcher host key (set_host_key, docs/LAUNCHER_API.md).
 *
 * Enhanced Glance used to accept a GLANCE_POST key handed over by a launcher (Origami) and keep it,
 * with its name and the "Use the launcher's key" switch, in the cards store ([GlanceCardStore.FILE]);
 * the trust answers for launchers the user allowed lived in their own file ([TRUST_FILE]). Posting
 * now takes only this app's own key, a trusted package or POST_GLANCE, so on the first start after
 * the upgrade those values are dropped. [KEY_PREFS_VERSION] records that it ran, so it runs once.
 */
internal object GlanceHostKeyMigration {
    /** The cards store's prefs version once the host key is gone. Absent = 1 (before). */
    const val VERSION = 2

    const val KEY_PREFS_VERSION = "prefs_version"

    /** What the host key left in the cards store: the key, its launcher's name, the switch. */
    val REMOVED_KEYS = listOf("host_key", "host_name", "use_host_key")

    /** GlanceHostTrust's file: allowed / denied launchers, the stored host package, a pending request. */
    const val TRUST_FILE = "glance_host_trust"

    /**
     * Clears the host key from [prefs] (the cards store) and calls [clearTrust] to delete
     * [TRUST_FILE], unless it already ran. Returns true when it ran now.
     */
    fun migrate(prefs: SharedPreferences, clearTrust: () -> Unit): Boolean {
        if (prefs.getInt(KEY_PREFS_VERSION, 1) >= VERSION) return false
        prefs.edit().apply {
            REMOVED_KEYS.forEach { remove(it) }
            putInt(KEY_PREFS_VERSION, VERSION)
        }.apply()
        runCatching(clearTrust)
        return true
    }
}
