package dev.dawnofwar911.enhancedglance.smartspace.glance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** The local minute ticker (GlanceFootballClock): ESPN's minute moving on between fetches. */
class GlanceFootballClockTest {

    private val kickOff = 1_798_572_600_000L // 29 Dec 2026 19:30 GMT
    private val minute = 60_000L
    private val second = 1_000L

    private fun live(
        clockSeconds: Double?,
        clock: String?,
        period: Int = 1,
        status: String = "STATUS_FIRST_HALF",
        state: GlanceFootball.State = GlanceFootball.State.LIVE,
    ) = GlanceFootball.Match(
        id = "401879186",
        kickOff = kickOff,
        leagueSlug = "eng.1",
        competition = "Premier League",
        home = GlanceFootball.Side("367", "Spurs", "1"),
        away = GlanceFootball.Side("331", "Brighton", "0"),
        state = state,
        clock = clock,
        clockSeconds = clockSeconds,
        period = period,
        statusName = status,
    )

    private fun text(match: GlanceFootball.Match, anchor: GlanceFootballClock.Anchor?, at: Long) =
        GlanceFootballClock.text(match, anchor, at)

    @Test
    fun wholeMinuteClockTicksAMinuteAfterItWasSeen() {
        // ESPN at 19:47:48: clock 1080.0, "18'" (a whole-minute clock has just turned)
        val seenAt = kickOff + 17 * minute + 48 * second
        val m = live(1080.0, "18'")
        val anchor = GlanceFootballClock.anchor(m, seenAt)!!
        assertEquals(18, anchor.minute)
        assertEquals("18'", text(m, anchor, seenAt))
        assertEquals("18'", text(m, anchor, seenAt + 59 * second))
        assertEquals("19'", text(m, anchor, seenAt + 60 * second))
        assertEquals("20'", text(m, anchor, seenAt + 2 * minute))
        assertEquals(seenAt + minute, GlanceFootballClock.nextTick(anchor, seenAt))
    }

    @Test
    fun secondsClockTicksWhenTheMinuteEnds() {
        // Commentary: 335.0 is "6'", 35 s into the 6th minute; the 7th starts 25 s later
        val seenAt = kickOff + 5 * minute + 40 * second
        val m = live(335.0, "6'")
        val anchor = GlanceFootballClock.anchor(m, seenAt)!!
        assertEquals("6'", text(m, anchor, seenAt + 24 * second))
        assertEquals("7'", text(m, anchor, seenAt + 25 * second))
        assertEquals(seenAt + 25 * second, GlanceFootballClock.nextTick(anchor, seenAt))
    }

    @Test
    fun screenshotCaseShowsFiveMinutesNotTwo() {
        // 29 Dec 2026: the last fetch said 2' (about 19:31:30) and nothing came after it; at
        // 19:35 the card read "Live · 2'". With the ticker it reads 5'.
        val seenAt = kickOff + 90 * second
        val m = live(120.0, "2'")
        val anchor = GlanceFootballClock.anchor(m, seenAt)!!
        assertEquals("5'", text(m, anchor, kickOff + 5 * minute))
    }

    @Test
    fun stopsTickingThreeMinutesPastTheFeed() {
        val seenAt = kickOff + 17 * minute
        val m = live(1080.0, "18'")
        val anchor = GlanceFootballClock.anchor(m, seenAt)!!
        assertEquals(18 + GlanceFootballClock.MAX_AHEAD_MINUTES, GlanceFootballClock.minuteAt(anchor, seenAt + 30 * minute))
        assertNull(GlanceFootballClock.nextTick(anchor, seenAt + 30 * minute))
        assertNotNull(GlanceFootballClock.nextTick(anchor, seenAt + 2 * minute))
    }

    @Test
    fun refineKeepsAnAnchorTheFeedConfirms() {
        val first = kickOff + 13 * minute + 31 * second
        val old = GlanceFootballClock.anchor(live(840.0, "14'"), first)!!
        // 25 s later the feed still says 14': the earlier anchor knows better when 14' began
        val againAt = first + 25 * second
        val again = GlanceFootballClock.anchor(live(840.0, "14'"), againAt)!!
        val kept = GlanceFootballClock.refine(old, again, againAt)
        assertEquals(old.startedAt, kept.startedAt)
        // 63 s after the first fetch the feed says 15': still what the old anchor predicts, and it may tick further
        val laterAt = first + 63 * second
        val later = GlanceFootballClock.anchor(live(900.0, "15'"), laterAt)!!
        val extended = GlanceFootballClock.refine(kept, later, laterAt)
        assertEquals(old.startedAt, extended.startedAt)
        assertEquals(15 + GlanceFootballClock.MAX_AHEAD_MINUTES, extended.maxMinute)
    }

    @Test
    fun refineTakesTheFeedWhenItDisagrees() {
        val first = kickOff + 13 * minute
        val old = GlanceFootballClock.anchor(live(840.0, "14'"), first)!!
        val atNext = first + 25 * second
        val jumped = GlanceFootballClock.anchor(live(1020.0, "17'"), atNext)!!
        assertSame(jumped, GlanceFootballClock.refine(old, jumped, atNext))
        // A new period never keeps the old anchor
        val second = GlanceFootballClock.anchor(live(2760.0, "46'", period = 2, status = "STATUS_SECOND_HALF"), atNext)!!
        assertSame(second, GlanceFootballClock.refine(old, second, atNext))
    }

    @Test
    fun halfTimeDoesNotTick() {
        val m = live(2700.0, "HT", status = "STATUS_HALFTIME")
        assertNull(GlanceFootballClock.anchor(m, kickOff + 50 * minute))
        assertEquals("HT", text(m, null, kickOff + 60 * minute))
    }

    @Test
    fun notLiveDoesNotTick() {
        assertNull(GlanceFootballClock.anchor(live(5400.0, "FT", status = "STATUS_FULL_TIME", state = GlanceFootball.State.POST), kickOff))
        assertNull(GlanceFootballClock.anchor(live(0.0, "0'", status = "STATUS_SCHEDULED", state = GlanceFootball.State.PRE), kickOff))
    }

    @Test
    fun addedTimeIsWrittenTheEspnWay() {
        assertEquals("45'+2'", GlanceFootballClock.label(47, 1))
        assertEquals("45'", GlanceFootballClock.label(45, 1))
        assertEquals("90'+4'", GlanceFootballClock.label(94, 2))
        assertEquals("105'+1'", GlanceFootballClock.label(106, 3))
        assertEquals("120'+3'", GlanceFootballClock.label(123, 4))
        assertEquals("67'", GlanceFootballClock.label(67, 2))
    }

    @Test
    fun firstHalfTicksIntoAddedTime() {
        val seenAt = kickOff + 45 * minute
        val m = live(2700.0, "45'")
        val anchor = GlanceFootballClock.anchor(m, seenAt)!!
        assertEquals("45'+1'", text(m, anchor, seenAt + minute))
    }

    @Test
    fun displayClockWinsWhenTheFeedHoldsItsClock() {
        // Added time with the clock held at 2700.0 but displayClock "45'+2'"
        val anchor = GlanceFootballClock.anchor(live(2700.0, "45'+2'"), kickOff + 48 * minute)!!
        assertEquals(47, anchor.minute)
        assertEquals("45'+2'", GlanceFootballClock.label(anchor.minute, anchor.period))
    }

    @Test
    fun summaryWithoutAClockUsesItsText() {
        // ESPN's summary header has displayClock but no clock field
        val m = live(null, "23'")
        val seenAt = kickOff + 22 * minute
        val anchor = GlanceFootballClock.anchor(m, seenAt)!!
        assertEquals(23, anchor.minute)
        assertEquals("24'", text(m, anchor, seenAt + minute))
    }

    @Test
    fun minuteOfReadsDisplayClocks() {
        assertEquals(67, GlanceFootballClock.minuteOf("67'"))
        assertEquals(47, GlanceFootballClock.minuteOf("45'+2'"))
        assertEquals(93, GlanceFootballClock.minuteOf("90'+3'"))
        assertNull(GlanceFootballClock.minuteOf("HT"))
        assertNull(GlanceFootballClock.minuteOf("FT"))
        assertNull(GlanceFootballClock.minuteOf("0'"))
        assertNull(GlanceFootballClock.minuteOf(null))
    }
}
