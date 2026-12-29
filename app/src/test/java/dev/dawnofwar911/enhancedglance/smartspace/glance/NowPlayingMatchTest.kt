package dev.dawnofwar911.enhancedglance.smartspace.glance

import dev.dawnofwar911.enhancedglance.smartspace.glance.NowPlayingMatch.Session
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NowPlayingMatchTest {

    @Test fun normalize() {
        assertEquals("kidsspeaker", NowPlayingMatch.normalize("Kids' Speaker!"))
        assertEquals("", NowPlayingMatch.normalize(null))
    }

    @Test fun sameTrack() {
        assertTrue(NowPlayingMatch.sameTrack("Song", "Artist", "song", "ARTIST"))
        assertTrue(NowPlayingMatch.sameTrack("Song", "Artist feat. Other", "Song", "Artist"))
        assertTrue(NowPlayingMatch.sameTrack("Song", null, "Song", "Artist"))
        assertFalse(NowPlayingMatch.sameTrack("Song", "Artist", "Other song", "Artist"))
        assertFalse(NowPlayingMatch.sameTrack("Song", "Artist", "Song", "Someone else"))
        assertFalse(NowPlayingMatch.sameTrack(null, null, "", null))
    }

    @Test fun sameTrackMatchesEvenWhenLocal() {
        val phone = Session("Song", "Artist")
        assertEquals("same track", NowPlayingMatch.why(phone, "Song", "Artist", "Spotify", "Kitchen", true, 2))
    }

    @Test fun localPlaybackOfAnotherTrackIsNotTheHousePlayer() {
        val phone = Session("Song", "Artist", remote = false)
        assertNull(NowPlayingMatch.why(phone, "Other", "Band", "Spotify", "Kitchen", true, 1))
    }

    @Test fun remoteSessionNamingTheCastApp() {
        val phone = Session("Relaxing Sounds", "Kids' Speaker", remote = true, apps = listOf("Spotify"))
        assertEquals("remote session names the cast app", NowPlayingMatch.why(phone, "Rain", null, "Spotify", "Lounge", true, 2))
    }

    @Test fun remoteSessionNamingTheDevice() {
        val phone = Session("Relaxing Sounds", "Kids' Speaker", remote = true)
        assertEquals("remote session names the device", NowPlayingMatch.why(phone, "Rain", null, null, "Kids' Speaker", false, 2))
    }

    @Test fun remoteSessionOfTheSamePackage() {
        val phone = Session("Something", null, packageName = "com.spotify.music", remote = true)
        assertEquals("remote session of the same package", NowPlayingMatch.why(phone, "Rain", null, "Spotify", "Kitchen", false, 2))
    }

    @Test fun remoteSessionAndTheOnlyDevicePlaying() {
        val phone = Session("Something", null, remote = true)
        assertEquals("remote session, only device playing", NowPlayingMatch.why(phone, "Rain", null, null, "Kitchen", true, 1))
        assertNull(NowPlayingMatch.why(phone, "Rain", null, null, "Kitchen", true, 2))
        assertNull(NowPlayingMatch.why(phone, "Rain", null, null, "Kitchen", false, 1))
    }
}
