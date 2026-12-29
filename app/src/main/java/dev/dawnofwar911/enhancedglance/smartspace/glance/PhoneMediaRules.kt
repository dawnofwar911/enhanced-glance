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
 * The phone's own Now Playing card (Origami PR #33, commits 2858ab5 and ce9b20e on
 * fold/review-fixes): which buttons it shows and how long a paused session keeps its card.
 * Origami keeps this inline in MediaListener.java and NowPlayingProvider.kt; Enhanced Glance
 * lifts it out as pure logic (no Android types) so it can be unit tested. The rules are Origami's.
 */
object PhoneMediaRules {

    /**
     * Fold: how long a session the user paused keeps its card (with a Play button), so pausing
     * from the Glance doesn't make the card vanish under the finger. (Origami MediaListener.java
     * PAUSED_KEEP_MS, 1 minute since ce9b20e; it was 10.)
     */
    const val PAUSED_KEEP_MS = 60_000L

    // android.media.session.PlaybackState's action bits (same values), so this stays Android-free.
    const val ACTION_PAUSE = 1L shl 1
    const val ACTION_PLAY = 1L shl 2
    const val ACTION_SKIP_TO_NEXT = 1L shl 5
    const val ACTION_PLAY_PAUSE = 1L shl 9

    /** Fold: the session can play or pause (sessions that declare no actions are assumed to). */
    fun canPlayPause(actions: Long, playingNow: Boolean): Boolean {
        if (actions == 0L) return true
        val wanted = if (playingNow) ACTION_PAUSE or ACTION_PLAY_PAUSE else ACTION_PLAY or ACTION_PLAY_PAUSE
        return actions and wanted != 0L
    }

    /** Fold: the session supports skipping to the next track. */
    fun canSkipNext(actions: Long): Boolean = actions and ACTION_SKIP_TO_NEXT != 0L

    /**
     * Fold: Play/Pause (its label follows the playback state) and Next (only while playing and when
     * the session can skip), as Origami's NowPlayingProvider.phoneButtons.
     */
    fun buttons(playingNow: Boolean, actions: Long): List<GlanceCast.Command> = buildList {
        if (canPlayPause(actions, playingNow)) add(if (playingNow) GlanceCast.Command.PAUSE else GlanceCast.Command.PLAY)
        if (playingNow && canSkipNext(actions)) add(GlanceCast.Command.NEXT)
    }

    /**
     * The paused-keep window, as Origami's MediaListener.updateTracking: [pausedSince] is when the
     * shown session was first seen paused (0 when it wasn't yet). Returns the pause start to keep
     * and how long the card has left; the card stays only while [Keep.leftMs] > 0. Once it runs out
     * the start is kept (not reset), so the same pause never brings the card back.
     */
    fun pausedKeep(pausedSince: Long, now: Long, keepMs: Long = PAUSED_KEEP_MS): Keep {
        val since = if (pausedSince == 0L) now else pausedSince
        return Keep(since, keepMs - (now - since))
    }

    data class Keep(val pausedSince: Long, val leftMs: Long) {
        val keeps: Boolean get() = leftMs > 0
    }

    /**
     * The phone card's subtitle, as Origami's NowPlayingProvider.getSmartspaceTarget (main f28c0d7):
     * the artist when it isn't empty, else the notification's app name ([notificationAppName], its
     * substitute app name when allowed; null when there is no notification or it can't be read),
     * else the label of the session's own package ([packageLabel], read only when needed; the
     * package name when it has no label). Origami: `artist?.takeIf { it.isNotEmpty() }
     * ?: sbn?.getAppName(context) ?: context.getAppName(tracking.packageName)`. Enhanced Glance
     * (2026-12-29, Origami PR #38's ask): a blank artist or notification name counts as none, so
     * the card never shows an empty line where the app's label would do.
     */
    fun subtitle(artist: CharSequence?, notificationAppName: CharSequence?, packageLabel: () -> CharSequence): CharSequence =
        artist?.takeIf { it.isNotBlank() } ?: notificationAppName?.takeIf { it.isNotBlank() } ?: packageLabel()

    /**
     * The house (Cast / Home Assistant) Now Playing card's line under the title, before "on
     * <device>": with a track title, its artist, else the app's name (Spotify on a speaker with no
     * artist, a podcast app) so the app's label stands in as on the phone's card; with no title
     * (the app is the title: Netflix on a TV) only a [statusText] that says more than the app's
     * name. Null when there is nothing to add.
     */
    fun houseDetail(title: String?, artist: String?, app: String?, statusText: String? = null): String? =
        if (title != null) {
            artist?.takeIf { it.isNotBlank() } ?: app?.takeIf { it.isNotBlank() }
        } else {
            statusText?.takeIf { it.isNotBlank() && NowPlayingMatch.normalize(it) != NowPlayingMatch.normalize(app) }
        }

    /**
     * The house card's subtitle: [detail] then [on] ("on Kitchen speaker"), or the device first
     * when the card stands for the phone's own playback ([merged]), so it isn't cut off.
     */
    fun houseSubtitle(detail: String?, on: String, merged: Boolean, separator: String = " · "): String =
        (if (merged) listOfNotNull(on, detail) else listOfNotNull(detail, on)).joinToString(separator)
}
