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
        assertEquals("0:01", GlanceTimers.formatRemaining(1))
        assertEquals("1:00", GlanceTimers.formatRemaining(59_001))
        assertEquals("1:01", GlanceTimers.formatRemaining(61_000))
        assertEquals("1:02:03", GlanceTimers.formatRemaining(3_723_000))
        assertEquals("0:00", GlanceTimers.formatRemaining(-5_000))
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
}
