package dev.dawnofwar911.enhancedglance.smartspace.glance

import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceTimers.State
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceTimers.Timer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlanceTimersTest {
    private val now = 1_000_000_000L

    @Test fun formatRemaining() {
        assertEquals("0:00", GlanceTimers.formatRemaining(0))
        assertEquals("0:00", GlanceTimers.formatRemaining(1))
        assertEquals("0:00", GlanceTimers.formatRemaining(999))
        assertEquals("0:01", GlanceTimers.formatRemaining(1_000))
        assertEquals("0:59", GlanceTimers.formatRemaining(59_999))
        assertEquals("1:00", GlanceTimers.formatRemaining(60_000))
        assertEquals("1:01", GlanceTimers.formatRemaining(61_000))
        assertEquals("1:02:03", GlanceTimers.formatRemaining(3_723_000))
        assertEquals("1:02:02", GlanceTimers.formatRemaining(3_722_999))
        assertEquals("0:00", GlanceTimers.formatRemaining(-5_000))
    }

    /**
     * android.widget.Chronometer counting down shows `(base - now) / 1000` whole seconds (rounded
     * down), as Samsung Clock's Now Bar / heads-up do. The card must show the same at every moment.
     */
    @Test fun matchesAChronometerCountingDown() {
        fun chronometerText(base: Long, elapsedNow: Long): String {
            val seconds = (base - elapsedNow) / 1000 // Chronometer.updateText, count-down branch
            return "%d:%02d".format(seconds / 60, seconds % 60)
        }
        val elapsedNow = 50_000_000L
        val clocks = GlanceTimers.Clocks(wall = now, elapsed = elapsedNow)
        val base = elapsedNow + 758_400L // 12:38.4 left: Samsung shows 12:38
        val endsAt = GlanceTimers.endFromChronometerBase(base, clocks)
        for (step in 0L..3_000L step 50L) {
            assertEquals(
                "at +${step}ms",
                chronometerText(base, elapsedNow + step),
                GlanceTimers.formatRemaining(endsAt - (now + step)),
            )
        }
        assertEquals("12:38", GlanceTimers.formatRemaining(endsAt - now))
    }

    @Test fun chronometerBaseRoundTrips() {
        val clocks = GlanceTimers.Clocks(wall = 1_767_220_000_000L, elapsed = 123_456_789L)
        val endsAt = 1_767_220_758_400L
        val base = GlanceTimers.chronometerBaseFor(endsAt, clocks)
        assertEquals(123_456_789L + 758_400L, base)
        assertEquals(endsAt, GlanceTimers.endFromChronometerBase(base, clocks))
        // Read later with a fresh pair (both clocks moved on together): the same end.
        val later = GlanceTimers.Clocks(clocks.wall + 4_321L, clocks.elapsed + 4_321L)
        assertEquals(endsAt, GlanceTimers.endFromChronometerBase(base, later))
    }

    /**
     * A wall time read before slow work and an elapsed time read after it put the end early by
     * however long the work took: why every conversion reads its own [GlanceTimers.Clocks].
     */
    @Test fun staleWallClockShiftsTheEnd() {
        val elapsedBefore = 9_000_000L
        val base = elapsedBefore + 600_000L
        val fresh = GlanceTimers.endFromChronometerBase(base, GlanceTimers.Clocks(now + 300L, elapsedBefore + 300L))
        val stale = GlanceTimers.endFromChronometerBase(base, GlanceTimers.Clocks(now, elapsedBefore + 300L))
        assertEquals(now + 600_000L, fresh)
        assertEquals(fresh - 300L, stale)
    }

    @Test fun shownSeconds() {
        assertEquals(0L, GlanceTimers.shownSeconds(-1))
        assertEquals(0L, GlanceTimers.shownSeconds(999))
        assertEquals(758L, GlanceTimers.shownSeconds(758_999))
        assertEquals(759L, GlanceTimers.shownSeconds(759_000))
    }

    @Test fun states() {
        assertEquals(State.Running(5_000), GlanceTimers.stateOf(Timer("a", null, now + 5_000), now))
        assertEquals(State.Ringing, GlanceTimers.stateOf(Timer("a", null, now - 1_000), now))
        assertNull(GlanceTimers.stateOf(Timer("a", null, now - GlanceTimers.RINGING_GRACE_MS), now))
        assertEquals(State.Paused(3_000), GlanceTimers.stateOf(Timer("a", null, null, pausedRemaining = 3_000), now))
        assertNull(GlanceTimers.stateOf(Timer("a", null, null, pausedRemaining = 0), now))
        assertNull(GlanceTimers.stateOf(Timer("a", null, null), now))
    }

    @Test fun mostUrgent() {
        val running = Timer("run", null, now + 60_000)
        val sooner = Timer("soon", null, now + 10_000)
        val ringing = Timer("ring", null, now - 1_000)
        val paused = Timer("pause", null, null, pausedRemaining = 1_000)
        assertEquals("ring", GlanceTimers.mostUrgent(listOf(running, paused, ringing, sooner), now)?.key)
        assertEquals("soon", GlanceTimers.mostUrgent(listOf(running, paused, sooner), now)?.key)
        assertEquals("pause", GlanceTimers.mostUrgent(listOf(paused), now)?.key)
        assertNull(GlanceTimers.mostUrgent(emptyList(), now))
    }

    @Test fun delayToNextSecond() {
        assertEquals(505L, GlanceTimers.delayToNextSecond(Timer("a", null, now + 2_500), now))
        assertEquals(1_005L, GlanceTimers.delayToNextSecond(Timer("a", null, now + 2_000), now))
        assertEquals(1_000L, GlanceTimers.delayToNextSecond(Timer("a", null, null), now))
        assertEquals(1_000L, GlanceTimers.delayToNextSecond(Timer("a", null, now - 1), now))
    }

    @Test fun sameTimer() {
        assertTrue(GlanceTimers.isSameTimer(1_000, 3_500))
        assertFalse(GlanceTimers.isSameTimer(1_000, 5_000))
        assertFalse(GlanceTimers.isSameTimer(null, 1_000))
    }

    @Test fun dedupeKeepsTheSpeakersCopy() {
        data class Item(val name: String, val endsAt: Long?, val speaker: Boolean)
        val phone = Item("phone", now + 60_000, false)
        val speaker = Item("kitchen", now + 61_000, true)
        val other = Item("phone2", now + 600_000, false)
        val notTimer = Item("weather", null, false)
        val kept = GlanceTimers.dedupe(listOf(phone, speaker, other, notTimer), { it.endsAt }, { it.speaker })
        assertEquals(listOf("kitchen", "phone2", "weather"), kept.map { it.name })
    }

    @Test fun chronometerFormat() {
        assertEquals("Timer · %s left", GlanceTimers.chronometerFormat { "Timer · $it left" })
        assertEquals("50%% · %s", GlanceTimers.chronometerFormat { "50% · $it" })
    }

    @Test fun aRingingTimerStaysRingingWhileItsAppSaysSo() {
        val t = 10_000_000L
        val ringing = GlanceTimers.Timer("k", null, endsAt = t - 20 * 60_000L, ringing = true)
        // Past the 10 min grace a chronometer-only timer gets, but the app still shows it ringing
        assertEquals(GlanceTimers.State.Ringing, GlanceTimers.stateOf(ringing, t))
        assertNull(GlanceTimers.stateOf(ringing.copy(ringing = false), t))
        assertNull(GlanceTimers.stateOf(ringing, t + GlanceTimers.RINGING_HOLD_MS))
        // Ringing comes first among timers
        val running = GlanceTimers.Timer("r", null, endsAt = t + 60_000L)
        assertEquals(ringing, GlanceTimers.mostUrgent(listOf(running, ringing), t))
    }
}
