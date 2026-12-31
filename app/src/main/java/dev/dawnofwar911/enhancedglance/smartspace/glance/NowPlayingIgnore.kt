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
 * name), or showing the same track (title and artist agree), are one playback.
 *
 * The card that gives the most control stands for them ([Controls.score]: Play/Pause counts more
 * than every other control together, then Next, Previous, seek, volume, Stop, choosing the output
 * and opening an app count one each); a tie goes to the card with more to show ([Card.richness]:
 * title, artist, artwork, album, device, progress), then to the old source order (Cast, then Home
 * Assistant, then the phone's own session). What the winner lacks (artwork, album, the device it
 * plays on, progress) is taken from the others ([Group.fill]), best first; its own controls stay.
 * Cards keep the order they came in. Pure logic, unit tested.
 */
object NowPlayingDedupe {

    /** POSTED: a TV's own report (GLANCE_POST kind:media); on a tie it wins, it knows what's on its screen. */
    enum class Source(val rank: Int) { PHONE(0), HOME_ASSISTANT(1), CAST(2), POSTED(3) }

    /** Play/Pause outweighs every other control together. */
    const val PLAY_PAUSE_WEIGHT = 8

    /** What a card's source lets you do with the playback. */
    data class Controls(
        val playPause: Boolean = false,
        val next: Boolean = false,
        val previous: Boolean = false,
        val seek: Boolean = false,
        val volume: Boolean = false,
        val stop: Boolean = false,
        /** Choosing where it plays (an input, a speaker group). */
        val output: Boolean = false,
        /** A tap opens the app or page that controls it. */
        val openApp: Boolean = false,
    ) {
        val score: Int =
            (if (playPause) PLAY_PAUSE_WEIGHT else 0) +
                listOf(next, previous, seek, volume, stop, output, openApp).count { it }
    }

    data class Card(
        val source: Source,
        /** The device it plays on, or null (the phone's local playback). */
        val device: String?,
        val title: String?,
        val artist: String?,
        val controls: Controls = Controls(),
        val hasArt: Boolean = false,
        val album: String? = null,
        val hasProgress: Boolean = false,
    ) {
        /** How much the card has to show, for a tie on controls. */
        val richness: Int =
            listOf(title, artist, album, device).count { !it.isNullOrBlank() } +
                (if (hasArt) 1 else 0) + (if (hasProgress) 1 else 0)
    }

    fun samePlayback(a: Card, b: Card): Boolean {
        val da = NowPlayingIgnore.key(a.device)
        val db = NowPlayingIgnore.key(b.device)
        if (da.isNotEmpty() && da == db) return true
        // Two different devices both named are two playbacks, even of the same track.
        if (da.isNotEmpty() && db.isNotEmpty()) return false
        return NowPlayingMatch.sameTrack(a.title, a.artist, b.title, b.artist)
    }

    /** Two named devices that differ: never one playback, unless the caller linked them. */
    private fun differentDevices(a: Card, b: Card): Boolean {
        val da = NowPlayingIgnore.key(a.device)
        val db = NowPlayingIgnore.key(b.device)
        return da.isNotEmpty() && db.isNotEmpty() && da != db
    }

    /** More control first, then more to show, then the source order. */
    val better: Comparator<Card> =
        compareBy<Card> { it.controls.score }.thenBy { it.richness }.thenBy { it.source.rank }

    /**
     * One playback: [winner] stands for [members] (the winner included, in the order they came).
     * [linked] are the members the caller said are the first card's playback.
     */
    data class Group(val winner: Int, val members: List<Int>, val linked: Set<Int> = emptySet()) {
        /** The others, best first: where missing details are taken from. */
        fun donors(cards: List<Card>): List<Int> =
            members.filter { it != winner }.sortedWith { a, b -> better.compare(cards[b], cards[a]) }

        /** Which other card gives the winner each detail it lacks (null: its own, or none has it). */
        fun fill(cards: List<Card>): Fill {
            val w = cards[winner]
            val donors = donors(cards)
            fun from(has: (Card) -> Boolean, pool: List<Int> = donors): Int? =
                if (has(w)) null else pool.firstOrNull { has(cards[it]) }
            return Fill(
                art = from({ it.hasArt }),
                album = from({ !it.album.isNullOrBlank() }),
                // A device only from a card known to be this playback (the phone's own session and
                // the speaker it casts to), never from one that just plays the same track.
                device = from({ !it.device.isNullOrBlank() }, donors.filter { it in linked }),
                progress = from({ it.hasProgress }),
            )
        }
    }

    /** The card indexes the winner takes each missing detail from. */
    data class Fill(val art: Int? = null, val album: Int? = null, val device: Int? = null, val progress: Int? = null) {
        val isEmpty: Boolean get() = art == null && album == null && device == null && progress == null
    }

    /**
     * The playbacks in [cards], ordered by their winner's place. [linkedToFirst] are cards the
     * caller knows are the same playback as cards[0] (the phone's session and the speakers it
     * casts to, a group and its member both included); they join it whatever they're named.
     * Every other card joins the first playback it matches a card of, as long as no card there is
     * a different named device; otherwise it starts its own.
     */
    fun groups(cards: List<Card>, linkedToFirst: Set<Int> = emptySet()): List<Group> {
        val members = mutableListOf<MutableList<Int>>()
        val linked = linkedToFirst.filter { it in 1 until cards.size }.toSet()
        if (cards.isNotEmpty()) members += (listOf(0) + linked.sorted()).toMutableList()
        for (i in cards.indices) {
            if (i == 0 || i in linked) continue
            val group = members.firstOrNull { g ->
                g.any { samePlayback(cards[it], cards[i]) } && g.none { differentDevices(cards[it], cards[i]) }
            }
            if (group != null) group += i else members += mutableListOf(i)
        }
        return members.map { g ->
            val sorted = g.sorted()
            val winner = sorted.reduce { best, i -> if (better.compare(cards[i], cards[best]) > 0) i else best }
            Group(winner, sorted, if (0 in sorted) linked else emptySet())
        }.sortedBy { it.winner }
    }

    /** The indexes of [cards] to keep, in order. */
    fun keep(cards: List<Card>, linkedToFirst: Set<Int> = emptySet()): List<Int> =
        groups(cards, linkedToFirst).map { it.winner }

    // --- each source's controls ---

    /** Cast MEDIA_STATUS supportedMediaCommands bits. */
    private const val CAST_SEEK = 2L
    private const val CAST_STREAM_VOLUME = 4L
    private const val CAST_STREAM_MUTE = 8L
    private const val CAST_QUEUE_NEXT = 64L
    private const val CAST_QUEUE_PREV = 128L
    private const val CAST_SKIP_FORWARD = 16L
    private const val CAST_SKIP_BACKWARD = 32L

    /** A Cast receiver: a media session takes Play/Pause and Stop; the rest as its commands say. */
    fun castControls(session: Boolean, canPlayPause: Boolean, commands: Long, opensApp: Boolean) = Controls(
        playPause = canPlayPause,
        next = session && commands and (CAST_QUEUE_NEXT or CAST_SKIP_FORWARD) != 0L,
        previous = session && commands and (CAST_QUEUE_PREV or CAST_SKIP_BACKWARD) != 0L,
        seek = session && commands and CAST_SEEK != 0L,
        volume = session && commands and (CAST_STREAM_VOLUME or CAST_STREAM_MUTE) != 0L,
        stop = session,
        openApp = opensApp,
    )

    /** Home Assistant media_player supported_features bits (MediaPlayerEntityFeature). */
    private const val HA_PAUSE = 1
    private const val HA_SEEK = 2
    private const val HA_VOLUME_SET = 4
    private const val HA_VOLUME_MUTE = 8
    private const val HA_PREVIOUS = 16
    private const val HA_NEXT = 32
    private const val HA_VOLUME_STEP = 1024
    private const val HA_SELECT_SOURCE = 2048
    private const val HA_STOP = 4096
    private const val HA_PLAY = 16384
    private const val HA_GROUPING = 524288

    fun homeAssistantControls(features: Int, opensApp: Boolean) = Controls(
        playPause = features and (HA_PAUSE or HA_PLAY) != 0,
        next = features and HA_NEXT != 0,
        previous = features and HA_PREVIOUS != 0,
        seek = features and HA_SEEK != 0,
        volume = features and (HA_VOLUME_SET or HA_VOLUME_MUTE or HA_VOLUME_STEP) != 0,
        stop = features and HA_STOP != 0,
        output = features and (HA_SELECT_SOURCE or HA_GROUPING) != 0,
        openApp = opensApp,
    )

    /** android.media.session.PlaybackState action bits. */
    private const val PHONE_STOP = 1L
    private const val PHONE_REWIND = 1L shl 3
    private const val PHONE_PREVIOUS = 1L shl 4
    private const val PHONE_NEXT = 1L shl 5
    private const val PHONE_FAST_FORWARD = 1L shl 6
    private const val PHONE_SEEK_TO = 1L shl 8

    /**
     * The phone's own session: Play/Pause as its card offers it ([canPlayPause]: sessions that
     * declare no actions are assumed to), the rest as its actions say; [volume] when the session
     * takes volume (a remote session whose volume isn't fixed).
     */
    fun phoneControls(actions: Long, canPlayPause: Boolean, volume: Boolean, opensApp: Boolean) = Controls(
        playPause = canPlayPause,
        next = actions and PHONE_NEXT != 0L,
        previous = actions and PHONE_PREVIOUS != 0L,
        seek = actions and (PHONE_SEEK_TO or PHONE_FAST_FORWARD or PHONE_REWIND) != 0L,
        volume = volume,
        stop = actions and PHONE_STOP != 0L,
        openApp = opensApp,
    )
}
