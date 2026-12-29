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

import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceCast.Command.NEXT
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceCast.Command.PAUSE
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceCast.Command.PLAY
import dev.dawnofwar911.enhancedglance.smartspace.glance.PhoneMediaRules.ACTION_PAUSE
import dev.dawnofwar911.enhancedglance.smartspace.glance.PhoneMediaRules.ACTION_PLAY
import dev.dawnofwar911.enhancedglance.smartspace.glance.PhoneMediaRules.ACTION_PLAY_PAUSE
import dev.dawnofwar911.enhancedglance.smartspace.glance.PhoneMediaRules.ACTION_SKIP_TO_NEXT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Origami PR #33 (2858ab5, ce9b20e): the phone Now Playing card's buttons and paused-keep window. */
class PhoneMediaRulesTest {

    @Test fun actionBitsMatchPlaybackState() {
        // android.media.session.PlaybackState values.
        assertEquals(2L, ACTION_PAUSE)
        assertEquals(4L, ACTION_PLAY)
        assertEquals(32L, ACTION_SKIP_TO_NEXT)
        assertEquals(512L, ACTION_PLAY_PAUSE)
    }

    @Test fun noDeclaredActionsShowsPlayPauseButNotNext() {
        assertEquals(listOf(PAUSE), PhoneMediaRules.buttons(playingNow = true, actions = 0L))
        assertEquals(listOf(PLAY), PhoneMediaRules.buttons(playingNow = false, actions = 0L))
    }

    @Test fun playingWithSkipShowsPauseAndNext() {
        assertEquals(listOf(PAUSE, NEXT), PhoneMediaRules.buttons(true, ACTION_PAUSE or ACTION_PLAY or ACTION_SKIP_TO_NEXT))
        assertEquals(listOf(PAUSE, NEXT), PhoneMediaRules.buttons(true, ACTION_PLAY_PAUSE or ACTION_SKIP_TO_NEXT))
    }

    @Test fun nextOnlyWhilePlaying() {
        assertEquals(listOf(PLAY), PhoneMediaRules.buttons(false, ACTION_PLAY or ACTION_SKIP_TO_NEXT))
    }

    @Test fun playPauseFollowsTheStateTheSessionDeclares() {
        // Playing but can only play: no Pause button (Next still, it can skip).
        assertEquals(listOf(NEXT), PhoneMediaRules.buttons(true, ACTION_PLAY or ACTION_SKIP_TO_NEXT))
        // Paused but can only pause: nothing.
        assertEquals(emptyList<GlanceCast.Command>(), PhoneMediaRules.buttons(false, ACTION_PAUSE))
        assertTrue(PhoneMediaRules.canPlayPause(ACTION_PLAY_PAUSE, playingNow = false))
        assertTrue(PhoneMediaRules.canPlayPause(ACTION_PLAY_PAUSE, playingNow = true))
        assertFalse(PhoneMediaRules.canSkipNext(0L))
    }

    @Test fun pausedKeepsOneMinute() {
        assertEquals(60_000L, PhoneMediaRules.PAUSED_KEEP_MS)
        val first = PhoneMediaRules.pausedKeep(pausedSince = 0L, now = 1_000L)
        assertEquals(1_000L, first.pausedSince)
        assertEquals(60_000L, first.leftMs)
        assertTrue(first.keeps)

        val later = PhoneMediaRules.pausedKeep(first.pausedSince, now = 31_000L)
        assertEquals(1_000L, later.pausedSince)
        assertEquals(30_000L, later.leftMs)
        assertTrue(later.keeps)
    }

    @Test fun pausedCardClearsAtExpiryAndStaysCleared() {
        val atExpiry = PhoneMediaRules.pausedKeep(pausedSince = 1_000L, now = 61_000L)
        assertFalse(atExpiry.keeps)
        // The pause start is kept, so the same pause doesn't bring the card back.
        assertEquals(1_000L, atExpiry.pausedSince)
        assertFalse(PhoneMediaRules.pausedKeep(atExpiry.pausedSince, now = 120_000L).keeps)
    }

    // Origami NowPlayingProvider.getSmartspaceTarget (main f28c0d7): artist, else notification app
    // name, else the session package's label.
    @Test fun subtitleIsTheArtistWhenThereIsOne() {
        var labelRead = false
        assertEquals("Artist", PhoneMediaRules.subtitle("Artist", "Spotify") { labelRead = true; "Spotify label" })
        assertFalse("package label read only when needed", labelRead)
    }

    @Test fun subtitleFallsBackToTheNotificationAppName() {
        assertEquals("Spotify", PhoneMediaRules.subtitle(null, "Spotify") { "Spotify label" })
        assertEquals("Spotify", PhoneMediaRules.subtitle("", "Spotify") { "Spotify label" })
    }

    @Test fun subtitleFallsBackToThePackageLabelWithNoArtistAndNoNotificationName() {
        assertEquals("BBC Sounds", PhoneMediaRules.subtitle(null, null) { "BBC Sounds" })
        assertEquals("BBC Sounds", PhoneMediaRules.subtitle("", null) { "BBC Sounds" })
        // Origami's getAppName gives the package name when the package has no label.
        assertEquals("com.example.player", PhoneMediaRules.subtitle(null, null) { "com.example.player" })
    }

    @Test fun subtitleTreatsABlankNotificationNameOrArtistAsNone() {
        // Origami PR #38's ask: never an empty line where the app's label would do.
        assertEquals("BBC Sounds", PhoneMediaRules.subtitle(null, "") { "BBC Sounds" })
        assertEquals("BBC Sounds", PhoneMediaRules.subtitle("  ", " ") { "BBC Sounds" })
        assertEquals("Spotify", PhoneMediaRules.subtitle(" ", "Spotify") { "BBC Sounds" })
    }

    // The house (Cast / Home Assistant) cards: the app's label stands in for a missing artist.
    @Test fun houseDetailIsTheArtistWhenThereIsOne() {
        assertEquals("Artist", PhoneMediaRules.houseDetail("Track", "Artist", "Spotify"))
    }

    @Test fun houseDetailFallsBackToTheAppWithNoArtist() {
        assertEquals("Spotify", PhoneMediaRules.houseDetail("Track", null, "Spotify"))
        assertEquals("Spotify", PhoneMediaRules.houseDetail("Track", "", "Spotify"))
        assertEquals("Spotify", PhoneMediaRules.houseDetail("Track", " ", "Spotify", statusText = "Casting"))
        assertNull(PhoneMediaRules.houseDetail("Track", null, null))
        assertNull(PhoneMediaRules.houseDetail("Track", null, ""))
    }

    @Test fun houseDetailWithNoTitleIsOnlyAStatusThatSaysMore() {
        // The app is the title then (Netflix on a TV): never repeat it underneath.
        assertNull(PhoneMediaRules.houseDetail(null, null, "Netflix"))
        assertNull(PhoneMediaRules.houseDetail(null, null, "Netflix", statusText = "Netflix"))
        assertEquals("Stranger Things", PhoneMediaRules.houseDetail(null, null, "Netflix", statusText = "Stranger Things"))
        assertNull(PhoneMediaRules.houseDetail(null, "Artist", "Netflix"))
    }

    @Test fun houseSubtitleOrder() {
        assertEquals("Spotify · on Kitchen", PhoneMediaRules.houseSubtitle("Spotify", "on Kitchen", merged = false))
        assertEquals("on Kitchen · Spotify", PhoneMediaRules.houseSubtitle("Spotify", "on Kitchen", merged = true))
        assertEquals("on Kitchen", PhoneMediaRules.houseSubtitle(null, "on Kitchen", merged = false))
    }
}
