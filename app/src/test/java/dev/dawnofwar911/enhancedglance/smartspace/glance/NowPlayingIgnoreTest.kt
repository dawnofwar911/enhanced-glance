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

    // --- one card per playback ---

    @Test fun sameDeviceFromTwoSourcesKeepsTheOneWithButtons() {
        val cards = listOf(
            Card(Source.PHONE, "Kids' Speaker", "Relaxing Sounds", "Kids' Speaker", buttons = false),
            Card(Source.CAST, "Kids Speaker", "Rain", null, buttons = true),
        )
        assertEquals(listOf(1), NowPlayingDedupe.keep(cards))
    }

    @Test fun withButtonsOnBothCastBeatsHomeAssistantBeatsPhone() {
        val cards = listOf(
            Card(Source.PHONE, "Lounge", "Song", "Band", buttons = true),
            Card(Source.HOME_ASSISTANT, "lounge", "Song", "Band", buttons = true),
            Card(Source.CAST, "Lounge", "Song", "Band", buttons = true),
        )
        assertEquals(listOf(2), NowPlayingDedupe.keep(cards))
        // Buttons first: a Home Assistant card with buttons beats a phone card without.
        assertEquals(listOf(1), NowPlayingDedupe.keep(listOf(cards[0].copy(buttons = false), cards[1])))
    }

    @Test fun sameTrackWithoutADeviceIsOnePlayback() {
        val cards = listOf(
            Card(Source.PHONE, null, "Song", "Band", buttons = true),
            Card(Source.CAST, "Kitchen", "song", "BAND", buttons = true),
        )
        assertEquals(listOf(1), NowPlayingDedupe.keep(cards))
    }

    @Test fun sameTrackOnTwoNamedDevicesIsTwoPlaybacks() {
        val cards = listOf(
            Card(Source.CAST, "Kitchen", "Song", "Band", buttons = true),
            Card(Source.CAST, "Bedroom", "Song", "Band", buttons = true),
        )
        assertEquals(listOf(0, 1), NowPlayingDedupe.keep(cards))
    }

    @Test fun differentPlaybacksAreAllKeptInOrder() {
        val cards = listOf(
            Card(Source.PHONE, null, "Podcast", "Host", buttons = true),
            Card(Source.CAST, "Kitchen", "Song", "Band", buttons = true),
            Card(Source.HOME_ASSISTANT, "Lounge TV", "Film", null, buttons = false),
        )
        assertEquals(listOf(0, 1, 2), NowPlayingDedupe.keep(cards))
    }

    @Test fun neverTwoCardsForOneDevice() {
        val cards = listOf(
            Card(Source.CAST, "Kitchen", "Song", "Band", buttons = false),
            Card(Source.HOME_ASSISTANT, "Kitchen", "Other", null, buttons = true),
            Card(Source.PHONE, "kitchen", "Relaxing Sounds", "Kitchen", buttons = true),
        )
        val kept = NowPlayingDedupe.keep(cards)
        assertEquals(1, kept.size)
        assertEquals(1, kept.single())
    }
}
