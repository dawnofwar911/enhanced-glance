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

import dev.dawnofwar911.enhancedglance.smartspace.glance.TvMedia.Show
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A TV's own Now Playing report (GLANCE_POST kind:media) and the idle-session rules. */
class TvMediaTest {

    private val min = 60_000L
    private val keep = 10 * min

    private fun tv(state: String, app: String? = null, title: String? = null, volume: Double? = null, since: Long? = null, source: String? = null) =
        PostedMedia(device = "Den TV", state = state, app = app, appId = app, title = title, volume = volume, since = since, source = source)

    @Test fun knownPackagesGetTheirNames() {
        assertEquals("Netflix", TvMedia.appLabel(tv("on", "com.netflix.ninja")))
        assertEquals("YouTube", TvMedia.appLabel(tv("on", "com.google.android.youtube.tv")))
        assertEquals("Prime Video", TvMedia.appLabel(tv("on", "com.amazon.amazonvideo.livingroom")))
        assertEquals("Live TV", TvMedia.appLabel(tv("on", "com.sony.dtv.tvinput.dvbtuner")))
    }

    @Test fun senderNamesWinAndUnknownPackagesAreTidied() {
        assertEquals("YouTube", TvMedia.appLabel(PostedMedia(app = "YouTube", appId = "com.google.android.youtube.tv")))
        assertEquals("Phone Label", TvMedia.appLabel(tv("on", "com.example.thing")) { "Phone Label" })
        assertEquals("Thing", TvMedia.appLabel(tv("on", "com.example.thing.androidtv")))
        assertNull(TvMedia.appLabel(tv("on", "com.google.android.tv.remote.service")))
    }

    @Test fun homeScreensAndScreensaversAreIdle() {
        assertTrue(TvMedia.isHomeScreen(tv("on", "com.google.android.apps.tv.launcherx")))
        assertTrue(TvMedia.isHomeScreen(tv("on", "com.google.android.tvlauncher")))
        assertTrue(TvMedia.isHomeScreen(tv("on", "com.google.android.backdrop")))
        assertFalse(TvMedia.isHomeScreen(tv("on", "com.netflix.ninja")))
        assertEquals(Show.IDLE, TvMedia.show(tv("on", "com.google.android.apps.tv.launcherx"), 0, 0))
    }

    @Test fun onWithAnAppShowsAndOffRulesOutEverything() {
        assertEquals(Show.SHOW, TvMedia.show(tv("on", "com.netflix.ninja", volume = 0.0), 0, 5 * 60 * min))
        assertEquals(Show.OFF, TvMedia.show(tv("off"), 0, 0))
        assertEquals(Show.OFF, TvMedia.show(tv("unavailable"), 0, 0))
        assertEquals(Show.IDLE, TvMedia.show(tv("idle", "YouTube"), 0, 0))
        // On with nothing to name (the remote service, no input): nothing to show.
        assertEquals(Show.IDLE, TvMedia.show(tv("on", "com.google.android.tv.remote.service"), 0, 0))
        assertEquals(Show.SHOW, TvMedia.show(tv("on", "com.google.android.tv.remote.service", source = "HDMI 1"), 0, 0))
    }

    @Test fun pausedShowsForTheIdleTimeUnlessQuiet() {
        val p = tv("paused", "Spotify", title = "Episode 18", volume = 0.3, since = 1_000L)
        assertEquals(Show.SHOW, TvMedia.show(p, 5_000L, 1_000L + keep, keep))
        assertEquals(Show.IDLE, TvMedia.show(p, 5_000L, 1_000L + keep + 1, keep))
        assertEquals(1_000L + keep + 1, TvMedia.staleAt(p, 5_000L, keep))
        // Paused at volume 0: a session left behind.
        assertEquals(Show.IDLE, TvMedia.show(p.copy(volume = 0.0), 5_000L, 5_000L, keep))
        assertEquals(Show.IDLE, TvMedia.show(p.copy(muted = true), 5_000L, 5_000L, keep))
        assertNull(TvMedia.staleAt(tv("on", "Netflix"), 0L, keep))
    }

    @Test fun headlineAndDetail() {
        val live = tv("on", "com.sony.dtv.tvinput.dvbtuner", source = "TV")
        assertEquals("Live TV", TvMedia.headline(live, TvMedia.appLabel(live)))
        assertEquals("TV", TvMedia.detail(live, TvMedia.appLabel(live)))
        val yt = PostedMedia(state = "playing", app = "YouTube", title = "A video")
        assertEquals("A video", TvMedia.headline(yt, "YouTube"))
        assertEquals("YouTube", TvMedia.detail(yt, "YouTube"))
        val hdmi = tv("on", source = "HDMI 2")
        assertEquals("HDMI 2", TvMedia.headline(hdmi, null))
        assertNull(TvMedia.detail(hdmi, null))
    }

    @Test fun devicesAndAppsMatchLoosely() {
        assertTrue(TvMedia.sameDevice("Den TV", "Den TV 3"))
        assertTrue(TvMedia.sameDevice("Den TV", "den tv television"))
        assertFalse(TvMedia.sameDevice("Den TV", "Hall TV"))
        assertFalse(TvMedia.sameDevice(null, "Den TV"))
        assertTrue(TvMedia.sameApp("YouTube", "YouTube TV"))
        assertFalse(TvMedia.sameApp("Netflix", "Spotify"))
    }

    @Test fun theTvsReportRulesOutLeftoverSessions() {
        assertTrue(TvMedia.rulesOut(Show.OFF, null, "Spotify", otherPlaying = true))
        assertTrue(TvMedia.rulesOut(Show.IDLE, null, "Spotify", otherPlaying = false))
        assertFalse(TvMedia.rulesOut(Show.IDLE, null, "YouTube", otherPlaying = true))
        // Live TV on screen, a paused podcast left on the Cast receiver: gone.
        assertTrue(TvMedia.rulesOut(Show.SHOW, "Live TV", "Spotify", otherPlaying = false))
        // Same app paused: one playback, kept (merged).
        assertFalse(TvMedia.rulesOut(Show.SHOW, "Spotify", "Spotify", otherPlaying = false))
        assertFalse(TvMedia.rulesOut(Show.SHOW, "Live TV", "YouTube", otherPlaying = true))
    }

    @Test fun castSessionFoundPausedIsNotFresh() {
        assertEquals(0L, IdleSessions.castPausedSince(null, "PAUSED", null, 99L))
        assertEquals(0L, IdleSessions.castPausedSince("IDLE", "PAUSED", null, 99L))
        assertEquals(99L, IdleSessions.castPausedSince("PLAYING", "PAUSED", null, 99L))
        assertEquals(50L, IdleSessions.castPausedSince("PAUSED", "PAUSED", 50L, 99L))
        assertNull(IdleSessions.castPausedSince("PAUSED", "PLAYING", 50L, 99L))
        assertFalse(IdleSessions.keepPaused(0L, quiet = false, now = 99L * min, keepMs = keep))
        assertTrue(IdleSessions.keepPaused(99L * min - keep, quiet = false, now = 99L * min, keepMs = keep))
        assertFalse(IdleSessions.keepPaused(99L * min, quiet = true, now = 99L * min, keepMs = keep))
    }

    @Test fun remoteSessionsLeftBehind() {
        assertTrue(IdleSessions.volumeZero(0, 100))
        assertFalse(IdleSessions.volumeZero(0, 0))
        assertFalse(IdleSessions.volumeZero(null, 100))
        // Paused at volume 0 on another device.
        assertTrue(IdleSessions.remoteStale(true, false, true, true, 0f, null, keep))
        assertFalse(IdleSessions.remoteStale(true, false, true, false, 0f, null, keep))
        // "Playing" but not moving for the idle time.
        assertTrue(IdleSessions.remoteStale(true, true, false, false, 0f, keep, keep))
        assertTrue(IdleSessions.remoteStale(true, true, false, true, 1f, keep, keep))
        assertFalse(IdleSessions.remoteStale(true, true, false, false, 1f, keep * 6, keep))
        assertFalse(IdleSessions.remoteStale(true, true, false, true, 1f, keep - 1, keep))
        // The phone's own playback is never judged.
        assertFalse(IdleSessions.remoteStale(false, false, true, true, 0f, keep * 6, keep))
    }

    @Test fun idleSettingIsClamped() {
        assertEquals(2 * min, TvMedia.idleMsFor(0))
        assertEquals(60 * min, TvMedia.idleMsFor(600))
        assertEquals(10 * min, TvMedia.idleMsFor(TvMedia.DEFAULT_IDLE_MINUTES))
    }
}
