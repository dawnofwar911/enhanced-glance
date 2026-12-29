package dev.dawnofwar911.enhancedglance.launcher

import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceButton
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceCast
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceHomeAssistant
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
