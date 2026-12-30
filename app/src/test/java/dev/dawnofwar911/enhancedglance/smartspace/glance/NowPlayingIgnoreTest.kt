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

import dev.dawnofwar911.enhancedglance.smartspace.glance.NowPlayingDedupe.Card
import dev.dawnofwar911.enhancedglance.smartspace.glance.NowPlayingDedupe.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NowPlayingIgnoreTest {

    private val kids = NowPlayingIgnore.Rule(ids = setOf("cast:abc123"), names = setOf("Kids' Speaker"))

    // --- ignore matching ---

    @Test fun castPlayerIgnoredById() {
        assertTrue(kids.ignores("cast:abc123", "Something else"))
    }

    @Test fun anySourceIgnoredByNameCaseAndApostropheInsensitive() {
        assertTrue(kids.ignores("media_player.kids", "kids speaker"))
        assertTrue(kids.ignores(null, "KIDS’ SPEAKER"))
        assertTrue(kids.ignores("cast:other", "Kids-Speaker"))
        assertFalse(kids.ignores("cast:other", "Kitchen speaker"))
        assertFalse(kids.ignores(null, null))
    }

    @Test fun nameOnlyEntryFromSharedControls() {
        val rule = NowPlayingIgnore.Rule(ids = setOf(NowPlayingIgnore.nameId("Bedroom Mini")))
        assertTrue(rule.ignoresName("bedroom mini"))
        assertTrue(rule.ignores("cast:anything", "Bedroom  Mini"))
        assertFalse(rule.isEmpty)
    }

    @Test fun sharedControlsSessionNamingTheDeviceAsArtist() {
        // The reported bug: "Now playing · Shared controls — Relaxing Sounds — Kids' Speaker".
        assertEquals(
            "kidsspeaker",
            kids.ignoredSessionDevice(remote = true, remoteDevice = null, names = listOf("Kids' Speaker", null)),
        )
    }

    @Test fun remoteDeviceExtraAloneIsEnough() {
        assertEquals("kidsspeaker", kids.ignoredSessionDevice(remote = false, remoteDevice = "Kids Speaker", names = emptyList()))
    }

    @Test fun subTextContainingTheDevice() {
        assertEquals(
            "kidsspeaker",
            kids.ignoredSessionDevice(remote = true, remoteDevice = null, names = listOf("Rain", "Playing on Kids' Speaker")),
        )
    }

    @Test fun localSessionWithAMatchingArtistIsNotHidden() {
        assertNull(kids.ignoredSessionDevice(remote = false, remoteDevice = null, names = listOf("Kids Speaker")))
    }

    @Test fun shortNamesOnlyMatchExactly() {
        val rule = NowPlayingIgnore.Rule(names = setOf("TV"))
        assertNull(rule.ignoredSessionDevice(remote = true, remoteDevice = null, names = listOf("TV Soundtracks")))
        assertEquals("tv", rule.ignoredSessionDevice(remote = true, remoteDevice = null, names = listOf("T.V.")))
    }

    @Test fun otherRemoteSessionsAreKept() {
        assertNull(kids.ignoredSessionDevice(remote = true, remoteDevice = "Kitchen", names = listOf("Some Artist")))
        assertNull(NowPlayingIgnore.Rule().ignoredSessionDevice(true, "Kids' Speaker", listOf("Kids' Speaker")))
    }

    // --- the stored names ---

    @Test fun namesAfterDialogAddsTickedAndDropsUnticked() {
        val after = NowPlayingIgnore.namesAfterDialog(
            old = setOf("Kids' Speaker", "Garage"),
            listed = listOf("Kids Speaker", "Kitchen", "Lounge TV"),
            selected = listOf("Lounge TV"),
        )
        // Garage wasn't listed this time, so it stays; the unticked speaker goes.
        assertEquals(setOf("Garage", "Lounge TV"), after)
    }

    @Test fun missingNamesOfIgnoredDevicesSeenNow() {
        val missing = NowPlayingIgnore.missingNames(
            ignoredIds = setOf("cast:abc123", "media_player.lounge"),
            names = setOf("Lounge"),
            discovered = listOf("cast:abc123" to "Kids' Speaker", "media_player.lounge" to "lounge", "cast:zzz" to "Kitchen"),
        )
        assertEquals(setOf("Kids' Speaker"), missing)
    }

    @Test fun sharedOnlyListsSpeakersNoOtherSourceHas() {
        val shared = NowPlayingIgnore.sharedOnly(listOf("Kids' Speaker", "Bedroom Mini", "bedroom mini"), listOf("Kids Speaker", "Kitchen"))
        assertEquals(listOf("name:Bedroom Mini" to "Bedroom Mini"), shared)
    }

    // --- one card per playback: the most control wins ---

    private val playPauseOnly = NowPlayingDedupe.Controls(playPause = true)
    private val full = NowPlayingDedupe.Controls(playPause = true, next = true, previous = true, seek = true, volume = true)

    @Test fun sameDeviceFromTwoSourcesKeepsTheOneWithPlayPause() {
        val cards = listOf(
            Card(Source.PHONE, "Kids' Speaker", "Relaxing Sounds", "Kids' Speaker"),
            Card(Source.CAST, "Kids Speaker", "Rain", null, controls = playPauseOnly),
        )
        assertEquals(listOf(1), NowPlayingDedupe.keep(cards))
    }

    @Test fun playPauseOutweighsEveryOtherControlTogether() {
        val everythingButPlayPause = NowPlayingDedupe.Controls(
            next = true, previous = true, seek = true, volume = true, stop = true, output = true, openApp = true,
        )
        assertTrue(playPauseOnly.score > everythingButPlayPause.score)
        val cards = listOf(
            Card(Source.CAST, "Lounge", "Song", "Band", controls = everythingButPlayPause),
            Card(Source.PHONE, "Lounge", "Song", "Band", controls = playPauseOnly),
        )
        assertEquals(listOf(1), NowPlayingDedupe.keep(cards))
    }

    @Test fun theCardWithMoreControlsBeatsTheOldSourceOrder() {
        // Alex: "always pick the one out of the options that gives the most control".
        val cards = listOf(
            Card(Source.PHONE, "Lounge", "Song", "Band", controls = full),
            Card(Source.HOME_ASSISTANT, "lounge", "Song", "Band", controls = playPauseOnly.copy(next = true)),
            Card(Source.CAST, "Lounge", "Song", "Band", controls = playPauseOnly),
        )
        assertEquals(listOf(0), NowPlayingDedupe.keep(cards))
    }

    @Test fun tieOnControlsGoesToTheRicherCard() {
        val cards = listOf(
            Card(Source.CAST, "Lounge", "Song", null, controls = playPauseOnly),
            Card(Source.PHONE, "Lounge", "Song", "Band", controls = playPauseOnly, hasArt = true, album = "Album"),
        )
        assertEquals(listOf(1), NowPlayingDedupe.keep(cards))
    }

    @Test fun fullTieFallsBackToCastThenHomeAssistantThenPhone() {
        val cards = listOf(
            Card(Source.PHONE, "Lounge", "Song", "Band", controls = playPauseOnly),
            Card(Source.HOME_ASSISTANT, "lounge", "Song", "Band", controls = playPauseOnly),
            Card(Source.CAST, "Lounge", "Song", "Band", controls = playPauseOnly),
        )
        assertEquals(listOf(2), NowPlayingDedupe.keep(cards))
        assertEquals(listOf(1), NowPlayingDedupe.keep(cards.take(2)))
    }

    @Test fun sourceControlsReadFromEachSourcesBits() {
        // HA: PAUSE | NEXT | PREVIOUS | VOLUME_SET | STOP | PLAY | SELECT_SOURCE
        val ha = NowPlayingDedupe.homeAssistantControls(1 or 32 or 16 or 4 or 4096 or 16384 or 2048, opensApp = true)
        assertEquals(NowPlayingDedupe.Controls(true, true, true, false, true, true, true, true), ha)
        assertEquals(NowPlayingDedupe.PLAY_PAUSE_WEIGHT + 6, ha.score)
        // Cast: PAUSE | SEEK | STREAM_VOLUME | QUEUE_NEXT; a media session also takes Stop.
        val cast = NowPlayingDedupe.castControls(session = true, canPlayPause = true, commands = 1L or 2L or 4L or 64L, opensApp = false)
        assertEquals(NowPlayingDedupe.Controls(playPause = true, next = true, seek = true, volume = true, stop = true), cast)
        assertEquals(NowPlayingDedupe.Controls(), NowPlayingDedupe.castControls(false, false, 255L, false))
        // Phone: PAUSE | PREVIOUS | NEXT | SEEK_TO
        val phone = NowPlayingDedupe.phoneControls((1L shl 1) or (1L shl 4) or (1L shl 5) or (1L shl 8), canPlayPause = true, volume = true, opensApp = true)
        assertEquals(NowPlayingDedupe.Controls(playPause = true, next = true, previous = true, seek = true, volume = true, openApp = true), phone)
    }

    // --- merging the losers' details ---

    @Test fun winnerTakesMissingArtAlbumAndProgressFromTheOthersBestFirst() {
        val cards = listOf(
            Card(Source.PHONE, "Kitchen", "Song", "Band", controls = full, hasArt = false),
            Card(Source.HOME_ASSISTANT, "Kitchen", "Song", "Band", controls = playPauseOnly, album = "HA album", hasProgress = true),
            Card(Source.CAST, "Kitchen", "Song", "Band", controls = playPauseOnly.copy(next = true), hasArt = true, album = "Cast album"),
        )
        val g = NowPlayingDedupe.groups(cards).single()
        assertEquals(0, g.winner)
        // The Cast card has more control than the Home Assistant one, so it gives first.
        assertEquals(listOf(2, 1), g.donors(cards))
        assertEquals(NowPlayingDedupe.Fill(art = 2, album = 2, device = null, progress = 1), g.fill(cards))
    }

    @Test fun winnerKeepsItsOwnDetails() {
        val cards = listOf(
            Card(Source.CAST, "Kitchen", "Song", "Band", controls = full, hasArt = true, album = "Mine", hasProgress = true),
            Card(Source.PHONE, "Kitchen", "Song", "Band", controls = playPauseOnly, hasArt = true, album = "Other", hasProgress = true),
        )
        val g = NowPlayingDedupe.groups(cards).single()
        assertEquals(0, g.winner)
        assertTrue(g.fill(cards).isEmpty)
    }

    @Test fun phoneWinnerTakesTheDeviceOnlyFromALinkedSpeaker() {
        val phone = Card(Source.PHONE, null, "Song", "Band", controls = full)
        val castSameTrack = Card(Source.CAST, "Kitchen", "song", "band", controls = playPauseOnly, hasArt = true)
        // Same track only: one playback, but nothing says the phone plays on the Kitchen speaker.
        val unlinked = NowPlayingDedupe.groups(listOf(phone, castSameTrack)).single()
        assertEquals(0, unlinked.winner)
        assertEquals(NowPlayingDedupe.Fill(art = 1), unlinked.fill(listOf(phone, castSameTrack)))
        // Linked (the phone casts to it): the card says where it plays.
        val linked = NowPlayingDedupe.groups(listOf(phone, castSameTrack), linkedToFirst = setOf(1)).single()
        assertEquals(NowPlayingDedupe.Fill(art = 1, device = 1), linked.fill(listOf(phone, castSameTrack)))
    }

    @Test fun linkedGroupAndSpeakerBothJoinThePhone() {
        // A cast group and its speaker can both be the phone's playback, though named differently.
        val cards = listOf(
            Card(Source.PHONE, "Kitchen", "Relaxing Sounds", "Kitchen", controls = playPauseOnly),
            Card(Source.CAST, "Downstairs", "Rain", null, controls = full),
            Card(Source.CAST, "Kitchen", "Rain", null, controls = playPauseOnly),
            Card(Source.HOME_ASSISTANT, "Bedroom", "Film", null, controls = playPauseOnly),
        )
        val groups = NowPlayingDedupe.groups(cards, linkedToFirst = setOf(1, 2))
        assertEquals(listOf(listOf(0, 1, 2), listOf(3)), groups.map { it.members })
        assertEquals(listOf(1, 3), groups.map { it.winner })
    }

    @Test fun sameTrackWithoutADeviceIsOnePlayback() {
        val cards = listOf(
            Card(Source.PHONE, null, "Song", "Band", controls = playPauseOnly),
            Card(Source.CAST, "Kitchen", "song", "BAND", controls = playPauseOnly),
        )
        assertEquals(listOf(1), NowPlayingDedupe.keep(cards))
    }

    @Test fun sameTrackOnTwoNamedDevicesIsTwoPlaybacks() {
        val cards = listOf(
            Card(Source.CAST, "Kitchen", "Song", "Band", controls = playPauseOnly),
            Card(Source.CAST, "Bedroom", "Song", "Band", controls = playPauseOnly),
        )
        assertEquals(listOf(0, 1), NowPlayingDedupe.keep(cards))
    }

    @Test fun aLocalTrackNeverChainsTwoNamedDevicesTogether() {
        val cards = listOf(
            Card(Source.PHONE, null, "Song", "Band", controls = full),
            Card(Source.CAST, "Kitchen", "Song", "Band", controls = playPauseOnly),
            Card(Source.CAST, "Bedroom", "Song", "Band", controls = playPauseOnly),
        )
        assertEquals(listOf(0, 2), NowPlayingDedupe.keep(cards))
    }

    @Test fun differentPlaybacksAreAllKeptInOrder() {
        val cards = listOf(
            Card(Source.PHONE, null, "Podcast", "Host", controls = playPauseOnly),
            Card(Source.CAST, "Kitchen", "Song", "Band", controls = playPauseOnly),
            Card(Source.HOME_ASSISTANT, "Lounge TV", "Film", null),
        )
        assertEquals(listOf(0, 1, 2), NowPlayingDedupe.keep(cards))
    }

    @Test fun neverTwoCardsForOneDevice() {
        val cards = listOf(
            Card(Source.CAST, "Kitchen", "Song", "Band"),
            Card(Source.HOME_ASSISTANT, "Kitchen", "Other", null, controls = full),
            Card(Source.PHONE, "kitchen", "Relaxing Sounds", "Kitchen", controls = playPauseOnly),
        )
        assertEquals(listOf(1), NowPlayingDedupe.keep(cards))
    }
}
