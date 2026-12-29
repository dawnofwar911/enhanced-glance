package dev.dawnofwar911.enhancedglance.smartspace.glance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ESPN live parsing, against responses captured during Spurs v Brighton on 29 Dec 2026 (trimmed
 * to the fields the parser reads; app/src/test/resources/football/). org.json is the real
 * library here (testImplementation), not the Android stub.
 */
class GlanceFootballParseTest {

    private fun fixture(name: String): String =
        requireNotNull(javaClass.classLoader?.getResourceAsStream("football/$name")) { "missing $name" }
            .bufferedReader().use { it.readText() }

    private val kickOff = 1_798_572_600_000L // 19:30 GMT

    @Test
    fun scoreboardGivesScoreClockPeriodAndStatus() {
        val m = GlanceFootball.parseScoreboard(fixture("scoreboard_live.json"), "401879186")
        assertNotNull(m)
        m!!
        assertEquals(GlanceFootball.State.LIVE, m.state)
        assertEquals(kickOff, m.kickOff)
        assertEquals("eng.1", m.leagueSlug)
        assertEquals("367", m.home.teamId)
        assertEquals("Spurs", m.home.name)
        assertEquals("1", m.home.score)
        assertEquals("0", m.away.score)
        assertEquals("24'", m.clock)
        assertEquals(1440.0, m.clockSeconds!!, 0.0)
        assertEquals(1, m.period)
        assertEquals("STATUS_IN_PROGRESS", m.statusName)
        assertTrue(GlanceFootballClock.ticks(m))
    }

    @Test
    fun scoreboardIgnoresOtherMatches() {
        assertNull(GlanceFootball.parseScoreboard(fixture("scoreboard_live.json"), "999"))
    }

    @Test
    fun summaryHeaderReadsLikeAnEvent() {
        val m = GlanceFootball.parseSummary(fixture("summary_live.json"))
        assertNotNull(m)
        m!!
        assertEquals("401879186", m.id)
        assertEquals(GlanceFootball.State.LIVE, m.state)
        assertEquals("1", m.home.score)
        assertEquals("0", m.away.score)
        assertEquals("23'", m.clock)
        // The summary has no status.clock; the ticker reads its displayClock instead.
        assertNull(m.clockSeconds)
        assertEquals("STATUS_FIRST_HALF", m.statusName)
        assertEquals("eng.1", m.leagueSlug)
        assertEquals(23, GlanceFootballClock.anchor(m, kickOff + 22 * 60_000L)?.minute)
    }

    @Test
    fun teamPageHasMovedOnDuringTheMatch() {
        // The root cause the old code hit: mid-match the team page's nextEvent is the NEXT fixture.
        val m = GlanceFootball.parseTeam(fixture("team_during_live.json"))
        assertNotNull(m)
        assertNotEquals("401879186", m!!.id)
        assertEquals(GlanceFootball.State.PRE, m.state)
    }

    @Test
    fun urls() {
        assertEquals(
            "https://site.api.espn.com/apis/site/v2/sports/soccer/eng.1/scoreboard?dates=20261229",
            GlanceFootball.scoreboardUrl("eng.1", kickOff),
        )
        assertEquals(
            "https://site.api.espn.com/apis/site/v2/sports/soccer/eng.1/summary?event=401879186",
            GlanceFootball.summaryUrl("eng.1", "401879186"),
        )
    }

    @Test
    fun keepScoresWhenTheFeedDropsThem() {
        val before = GlanceFootball.parseScoreboard(fixture("scoreboard_live.json"), "401879186")!!
        val blank = before.copy(home = before.home.copy(score = null), away = before.away.copy(score = null), clock = "25'")
        val kept = GlanceFootball.keepScores(before, blank)
        assertEquals("1", kept.home.score)
        assertEquals("0", kept.away.score)
        assertEquals("25'", kept.clock)
        // A real change wins
        val goal = before.copy(away = before.away.copy(score = "1"))
        assertEquals("1", GlanceFootball.keepScores(before, goal).away.score)
        // Nothing to keep from
        assertNull(GlanceFootball.keepScores(null, blank).home.score)
    }

    @Test
    fun liveWindowRunsFromFiveMinutesBeforeToFiveAfterFullTime() {
        val pre = GlanceFootball.parseScoreboard(fixture("scoreboard_live.json"), "401879186")!!
            .copy(state = GlanceFootball.State.PRE)
        assertFalse(GlanceFootball.isLiveWindow(pre, kickOff - 6 * 60_000L, null))
        assertTrue(GlanceFootball.isLiveWindow(pre, kickOff - 4 * 60_000L, null))
        val post = pre.copy(state = GlanceFootball.State.POST)
        val fullTime = kickOff + 112 * 60_000L
        assertTrue(GlanceFootball.isLiveWindow(post, fullTime + 4 * 60_000L, fullTime))
        assertFalse(GlanceFootball.isLiveWindow(post, fullTime + 6 * 60_000L, fullTime))
        assertFalse(GlanceFootball.isLiveWindow(post, fullTime, null))
    }
}
