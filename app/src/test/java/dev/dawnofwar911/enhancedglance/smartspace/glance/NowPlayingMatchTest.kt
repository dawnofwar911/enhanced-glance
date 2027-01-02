package dev.dawnofwar911.enhancedglance.smartspace.glance

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * One card per playback: [NowPlayingMatch.sameTrack] and [NowPlayingMatch.why] are one row per case
 * in app/src/test/resources/cases/now_playing_match.json (a bug fix adds a row there).
 */
class NowPlayingMatchTest {

    @Test fun normalize() {
        assertEquals("kidsspeaker", NowPlayingMatch.normalize("Kids' Speaker!"))
        assertEquals("", NowPlayingMatch.normalize(null))
    }

    @Test fun cases() = RegressionCases.check(
        "now_playing_match.json",
        "sameTrack" to RegressionCases::sameTrack,
        "why" to RegressionCases::why,
    )
}
