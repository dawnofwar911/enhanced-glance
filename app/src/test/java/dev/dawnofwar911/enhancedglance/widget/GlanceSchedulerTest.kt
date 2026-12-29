package dev.dawnofwar911.enhancedglance.widget

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The one-off fetch is no longer pushed back by every redraw (GlanceScheduler.keepBooked). */
class GlanceSchedulerTest {
    private val now = 1_798_572_600_000L

    @Test
    fun anEarlierBookingStays() {
        // Booked for now + 20 s; a redraw asks for now + 60 s: keep the earlier one
        assertTrue(GlanceScheduler.keepBooked(now + 20_000L, now + 60_000L, now))
        assertTrue(GlanceScheduler.keepBooked(now + 60_000L, now + 60_000L, now))
    }

    @Test
    fun aLaterBookingIsReplaced() {
        assertFalse(GlanceScheduler.keepBooked(now + 90_000L, now + 30_000L, now))
    }

    @Test
    fun nothingBookedOrLongOverdueIsBookedAgain() {
        assertFalse(GlanceScheduler.keepBooked(0L, now + 30_000L, now))
        assertFalse(GlanceScheduler.keepBooked(now - 6 * 60_000L, now + 30_000L, now))
        assertTrue(GlanceScheduler.keepBooked(now - 60_000L, now + 30_000L, now))
    }
}
