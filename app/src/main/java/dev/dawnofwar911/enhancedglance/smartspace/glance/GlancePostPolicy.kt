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

import java.security.MessageDigest
import java.util.Locale

/**
 * Who may post through the open GLANCE_POST receiver, and as whom (pure, unit tested).
 *
 * - The launcher's host key (handed over with set_host_key by a launcher Enhanced Glance trusts:
 *   allowlisted by signing certificate, or approved by the user) is accepted even while "Allow
 *   apps to post" is off, as long as "Use the launcher's key" is on. Origami forwards the
 *   GLANCE_POST / GLANCE_REMOVE broadcasts sent to it (its Cards API: Tasker, Home Assistant)
 *   unchanged with its key, so those keep working with Enhanced Glance's defaults. The card's
 *   source is then [SOURCE_LAUNCHER].
 * - Everything else needs "Allow apps to post": this app's own key ([SOURCE_KEY]), or on
 *   Android 14+ a trusted package that shared its identity (the source is that package).
 * - Keys are compared in constant time, case-insensitively, after trimming.
 */
object GlancePostPolicy {
    /** Posted with the launcher's key (Origami's relay). */
    const val SOURCE_LAUNCHER = "launcher"

    /** Posted with this app's own key. */
    const val SOURCE_KEY = "key"

    /** Posted by an app holding POST_GLANCE (the permission receiver). */
    const val SOURCE_PERMISSION = "permission"

    /**
     * The source a broadcast posts as, or null when it is refused.
     * [sender] is the sending package when Android shared it (14+), else null.
     */
    fun accept(
        allowOpen: Boolean,
        key: String?,
        ownKey: String,
        hostKey: String,
        useHostKey: Boolean,
        sender: String?,
        trusted: Set<String>,
    ): String? {
        val k = key?.trim()?.takeIf { it.isNotEmpty() }
        if (k != null && useHostKey && hostKey.isNotBlank() && sameKey(k, hostKey)) return SOURCE_LAUNCHER
        if (!allowOpen) return null
        if (k != null && ownKey.isNotBlank() && sameKey(k, ownKey)) return SOURCE_KEY
        if (sender != null && sender in trusted) return sender
        return null
    }

    /** Constant-time, case-insensitive comparison of two keys. */
    fun sameKey(a: String, b: String): Boolean =
        MessageDigest.isEqual(a.trim().lowercase(Locale.ROOT).toByteArray(), b.trim().lowercase(Locale.ROOT).toByteArray())
}
