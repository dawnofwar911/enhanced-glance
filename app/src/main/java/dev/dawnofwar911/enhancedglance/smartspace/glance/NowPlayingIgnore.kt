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

/**
 * Now playing › Devices to ignore, applied to every source a Now Playing card can come from:
 *
 * - the phone's own media sessions (MediaListener), including the remote-control sessions Android
 *   and Google Play services post for a speaker ("Shared controls", PLAYBACK_TYPE_REMOTE), which
 *   name the device in the notification's `android.mediaRemoteDevice`, its sub text, or the
 *   session's artist / subtitle;
 * - Google Cast receivers found on the Wi-Fi (GlanceCast), by `cast:<id>`;
 * - Home Assistant media players (GlanceHomeAssistant), by entity id.
 *
 * The stored list keeps ids ("cast:…", "media_player.…", or [NAME_PREFIX] + name for a speaker
 * only seen through shared controls) plus the display names of every ignored entry, so a device
 * ignored through one source is hidden when it turns up through another under the same name
 * (compared case- and punctuation-insensitively: "Kid's Speaker" = "kids speaker").
 *
 * Pure logic (no Android types) so it can be unit tested.
 */
object NowPlayingIgnore {

    /** Prefix on an ignored entry that is only a name (a speaker seen through shared controls). */
    const val NAME_PREFIX = "name:"

    /** Shorter ignored names only match a session's text exactly, never inside a longer line. */
    private const val MIN_CONTAINED_KEY = 6

    /** The comparison key of a device name. */
    fun key(name: CharSequence?): String = NowPlayingMatch.normalize(name)

    /** The id of an ignore entry for a device only known by [name]. */
    fun nameId(name: String): String = NAME_PREFIX + name.trim()

    data class Rule(val ids: Set<String> = emptySet(), val names: Set<String> = emptySet()) {
        /** Every ignored name's key: the stored names and the names in [NAME_PREFIX] ids. */
        val keys: Set<String> =
            (names + ids.filter { it.startsWith(NAME_PREFIX) }.map { it.removePrefix(NAME_PREFIX) })
                .map { key(it) }.filter { it.isNotEmpty() }.toSet()

        val isEmpty: Boolean get() = ids.isEmpty() && keys.isEmpty()

        fun ignoresName(name: CharSequence?): Boolean = key(name).let { it.isNotEmpty() && it in keys }

        /** A house player (Cast or Home Assistant): by its id, else by its name. */
        fun ignores(id: String?, name: CharSequence?): Boolean = (id != null && id in ids) || ignoresName(name)

        /**
         * The ignored name a phone media session is playing on, or null. [remoteDevice] is the
         * device the notification says it plays on (android.mediaRemoteDevice, or the name the
         * caller read as the shared-controls device): it alone is enough. Other [names] the
         * session gives (artist, sub text, subtitle, album) only count for remote playback, so a
         * song on the phone by a band called like a speaker is never hidden.
         */
        fun ignoredSessionDevice(remote: Boolean, remoteDevice: CharSequence?, names: List<CharSequence?>): String? {
            if (keys.isEmpty()) return null
            val device = key(remoteDevice)
            if (device.isNotEmpty() && device in keys) return device
            if (!remote && device.isEmpty()) return null
            for (n in names) {
                val k = key(n)
                if (k.isEmpty()) continue
                if (k in keys) return k
                keys.firstOrNull { it.length >= MIN_CONTAINED_KEY && k.contains(it) }?.let { return it }
            }
            return null
        }
    }

    /**
     * The stored names after the Devices to ignore dialog: [old] names minus every name the
     * dialog listed ([listed]), plus the names of the entries ticked ([selected]). Names the dialog
     * didn't list (a device not seen this time) stay as they were.
     */
    fun namesAfterDialog(old: Set<String>, listed: Collection<String>, selected: Collection<String>): Set<String> {
        val listedKeys = listed.map { key(it) }.toSet()
        val kept = old.filterNot { key(it) in listedKeys }
        return (kept + selected.map { it.trim() }.filter { key(it).isNotEmpty() })
            .distinctBy { key(it) }.toSet()
    }

    /** Names to add to the stored names: ignored [discovered] entries (id to name) whose name is missing. */
    fun missingNames(ignoredIds: Set<String>, names: Set<String>, discovered: List<Pair<String, String>>): Set<String> {
        val have = names.map { key(it) }.toSet()
        return discovered.filter { (id, name) -> id in ignoredIds && key(name).isNotEmpty() && key(name) !in have }
            .map { it.second }.distinctBy { key(it) }.toSet()
    }

    /**
     * Speakers seen only through shared controls, to list in the dialog: [seen] names that no
     * Cast or Home Assistant entry already lists under the same name, as (id, name).
     */
    fun sharedOnly(seen: Collection<String>, listedNames: Collection<String>): List<Pair<String, String>> {
        val listed = listedNames.map { key(it) }.toSet()
        return seen.filter { key(it).isNotEmpty() && key(it) !in listed }
            .distinctBy { key(it) }
            .map { nameId(it) to it.trim() }
    }
}

/**
 * One Now Playing card per playback, whichever sources report it: cards for the same device (by
 * name), or showing the same track (title and artist agree), are one playback, and the richest
 * card stands for them (one with Play/Pause buttons first, then Cast, then Home Assistant, then the
 * phone's own session), keeping the order the cards came in. Pure logic, unit tested.
 */
object NowPlayingDedupe {

    enum class Source(val rank: Int) { PHONE(0), HOME_ASSISTANT(1), CAST(2) }

    data class Card(
        val source: Source,
        /** The device it plays on, or null (the phone's local playback). */
        val device: String?,
        val title: String?,
        val artist: String?,
        val buttons: Boolean,
    )

    fun samePlayback(a: Card, b: Card): Boolean {
        val da = NowPlayingIgnore.key(a.device)
        val db = NowPlayingIgnore.key(b.device)
        if (da.isNotEmpty() && da == db) return true
        // Two different devices both named are two playbacks, even of the same track.
        if (da.isNotEmpty() && db.isNotEmpty()) return false
        return NowPlayingMatch.sameTrack(a.title, a.artist, b.title, b.artist)
    }

    private val richer = compareBy<Card> { it.buttons }.thenBy { it.source.rank }

    /** The indexes of [cards] to keep, in order. */
    fun keep(cards: List<Card>): List<Int> {
        val dropped = BooleanArray(cards.size)
        for (i in cards.indices) {
            if (dropped[i]) continue
            for (j in i + 1 until cards.size) {
                if (dropped[j] || !samePlayback(cards[i], cards[j])) continue
                if (richer.compare(cards[j], cards[i]) > 0) {
                    dropped[i] = true
                    break
                } else {
                    dropped[j] = true
                }
            }
        }
        return cards.indices.filterNot { dropped[it] }
    }
}
