package dev.dawnofwar911.enhancedglance.launcher

import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceButton
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceCast
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceHomeAssistant
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceTimers
import dev.dawnofwar911.enhancedglance.smartspace.glance.TimerActions
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBold
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceSubtitle
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import dev.dawnofwar911.enhancedglance.smartspace.model.fittableSubtitle
import dev.dawnofwar911.enhancedglance.smartspace.model.shownSubtitle
import dev.dawnofwar911.enhancedglance.smartspace.model.withSubtitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlanceBundlesTest {
    private fun media(command: GlanceCast.Command) =
        GlanceButton(label = command.name, url = null, confirm = false, media = GlanceButton.MediaCall("com.spotify.music", command))

    @Test fun buttonIdsAreStableAndUnique() {
        val posted = listOf(GlanceButton("Open", "https://a", false), GlanceButton("Delete", "https://b", true))
        assertEquals(listOf("button.action1", "button.action2"), GlanceBundles.buttonIds(posted))
        val house = listOf(
            media(GlanceCast.Command.PAUSE),
            media(GlanceCast.Command.PAUSE),
            GlanceButton("Next", null, false, cast = GlanceCast.Call("cast-1", GlanceCast.Command.NEXT)),
            GlanceButton("Play", null, false, homeAssistant = GlanceHomeAssistant.Call("media_player.kitchen", "media_play_pause")),
        )
        assertEquals(
            listOf("button.media.pause", "button.media.pause.2", "button.cast.next", "button.ha.media_play_pause"),
            GlanceBundles.buttonIds(house),
        )
        // A clock app's timer buttons: by role, whatever the app calls them
        fun timer(role: TimerActions.Role, i: Int) = GlanceButton(
            label = role.name,
            url = null,
            confirm = false,
            timer = GlanceButton.TimerCall("0|com.sec.android.app.clockpackage|1|null|10000", role, i, role.name),
        )
        assertEquals(
            listOf("button.timer.stop", "button.timer.restart"),
            GlanceBundles.buttonIds(listOf(timer(TimerActions.Role.STOP, 0), timer(TimerActions.Role.RESTART, 1))),
        )
    }

    @Test fun findButtonById() {
        val play = media(GlanceCast.Command.PLAY)
        val next = media(GlanceCast.Command.NEXT)
        val target = SmartspaceTarget(id = "np", featureType = SmartspaceTarget.FeatureType.FEATURE_MEDIA, glanceButtons = listOf(play, next))
        assertEquals(next, GlanceBundles.findButton(target, "button.media.next"))
        assertEquals(play, GlanceBundles.findButton(target, "button.media.play"))
        assertNull(GlanceBundles.findButton(target, "button.media.pause"))
        assertNull(GlanceBundles.findButton(target, "button:0"))
    }

    // ---- Header countdown (titleFormat + countdownEndsAt, LAUNCHER_API section 4) ----

    @Test fun headerCountdownWhileRunning() {
        val format = GlanceTimers.chronometerFormat { "Timer · $it left" }
        assertEquals("Timer · %s left", format)
        assertEquals(format to 5_000L, GlanceBundles.headerCountdown(format, 5_000L, null, now = 1_000L))
        // The bold end is the fallback when the header has none (paused timers send -1)
        assertEquals(format to 9_000L, GlanceBundles.headerCountdown(format, -1L, 9_000L, now = 1_000L))
    }

    @Test fun headerCountdownAbsentWhenNotRunning() {
        val format = "Timer · %s left"
        assertNull(GlanceBundles.headerCountdown(null, 5_000L, 5_000L, now = 1_000L))
        assertNull(GlanceBundles.headerCountdown(format, -1L, null, now = 1_000L))
        assertNull(GlanceBundles.headerCountdown(format, 1_000L, null, now = 1_000L))
        assertNull(GlanceBundles.headerCountdown(format, 500L, null, now = 1_000L))
    }

    @Test fun countdownFormatIsSafeForStringFormat() {
        val format = GlanceTimers.chronometerFormat { "100% sure · $it" }
        assertEquals("100%% sure · %s", format)
        assertTrue(GlanceBundles.isCountdownFormat(format))
        assertEquals("100% sure · 4:32", GlanceBundles.countdownTitle(format, 272_000L))
        assertFalse(GlanceBundles.isCountdownFormat("no placeholder"))
        assertFalse(GlanceBundles.isCountdownFormat("%s and %s"))
        assertFalse(GlanceBundles.isCountdownFormat("%d left"))
        assertFalse(GlanceBundles.isCountdownFormat("50% %s"))
        assertNull(GlanceBundles.headerCountdown("%s and %s", 5_000L, null, now = 1_000L))
    }

    @Test fun countdownTitleTicks() {
        val format = "Timer · %s left"
        // Rounded down like a Chronometer (and Samsung Clock's chip): 272.8 s left reads 4:32.
        assertEquals("Timer · 4:32 left", GlanceBundles.countdownTitle(format, 272_800L))
        assertEquals("Timer · 4:31 left", GlanceBundles.countdownTitle(format, 271_200L))
        assertEquals("Timer · 1:00:00 left", GlanceBundles.countdownTitle(format, 3_600_000L))
        assertEquals("Timer · 0:00 left", GlanceBundles.countdownTitle(format, -5L))
    }

    private fun warning(bold: GlanceBold.Info? = null) = SmartspaceTarget(
        id = "w",
        headerAction = SmartspaceAction(id = "wa", title = "Yellow warning · Snow from Fri 3 am").withSubtitle(
            listOf(GlanceSubtitle.part("Sample Region", priority = GlanceSubtitle.LOW), GlanceSubtitle.part("+1 more")),
        ),
        featureType = SmartspaceTarget.FeatureType.FEATURE_SEVERE_WEATHER_ALERT,
        bold = bold,
    )

    @Test fun titleRestIsWhatThe2RowLayoutPutsBeforeTheSubtitle() {
        assertEquals("Snow from Fri 3 am", GlanceBundles.titleRest(warning()))
        // A source's own headline or support: the subtitle isn't put after the title's rest
        assertNull(GlanceBundles.titleRest(warning(GlanceBold.Info(headline = "Yellow warning"))))
    }

    @Test fun subtitlePartsStayInStepWithTheSubtitle() {
        val header = warning().headerAction!!
        assertEquals("Sample Region · +1 more", header.subtitle)
        assertEquals(2, header.fittableSubtitle?.size)
        // The low part may be dropped, so the wide panel's dedupe doesn't count it as shown
        assertEquals("+1 more", header.shownSubtitle)
        // A subtitle rewritten afterwards loses its parts
        assertNull(header.copy(subtitle = "Something else").fittableSubtitle)
        assertNull(SmartspaceAction(id = "x", title = "t").withSubtitle(emptyList()).subtitle)
    }
}
