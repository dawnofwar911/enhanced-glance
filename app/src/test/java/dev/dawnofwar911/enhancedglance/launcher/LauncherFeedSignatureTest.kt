package dev.dawnofwar911.enhancedglance.launcher

import android.graphics.drawable.Icon
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBold
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceButton
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.mockito.Mockito.mock

class LauncherFeedSignatureTest {
    private val sun = mock(Icon::class.java)
    private val cloud = mock(Icon::class.java)
    private val sunAgain = mock(Icon::class.java)
    private val art = mock(Icon::class.java)

    // What each icon shows: sunAgain is a new Icon object with the same picture as sun.
    private val keys = mapOf(sun to "r:weather:1", sunAgain to "r:weather:1", cloud to "r:weather:2", art to "b:96x96:42")
    private fun sig(vararg targets: SmartspaceTarget) = LauncherFeed.signatureOf(targets.toList()) { keys.getValue(it) }

    private fun weather(icon: Icon?) = SmartspaceTarget(
        id = "weather",
        headerAction = SmartspaceAction(id = "w", icon = icon, title = "12°"),
        featureType = SmartspaceTarget.FeatureType.FEATURE_WEATHER,
    )

    private fun posted(button: GlanceButton) = SmartspaceTarget(
        id = "posted",
        headerAction = SmartspaceAction(id = "p", title = "Doorbell"),
        featureType = SmartspaceTarget.FeatureType.FEATURE_UNDEFINED,
        glanceButtons = listOf(button),
    )

    @Test fun iconChangeAtTheSameTemperature() {
        assertNotEquals(sig(weather(sun)), sig(weather(cloud)))
        assertNotEquals(sig(weather(null)), sig(weather(sun)))
    }

    @Test fun samePictureInANewIconIsNoChange() {
        assertEquals(sig(weather(sun)), sig(weather(sunAgain)))
    }

    @Test fun albumArtReplacingThePlaceholder() {
        fun np(visuals: List<Icon>) = SmartspaceTarget(
            id = "np",
            headerAction = SmartspaceAction(id = "m", title = "Song"),
            featureType = SmartspaceTarget.FeatureType.FEATURE_MEDIA,
            bold = GlanceBold.Info(headline = "Song", visuals = visuals),
        )
        assertNotEquals(sig(np(listOf(sun))), sig(np(listOf(art))))
    }

    @Test fun buttonUrlAndConfirm() {
        val base = GlanceButton("Open", "https://a", false)
        assertNotEquals(sig(posted(base)), sig(posted(base.copy(url = "https://b"))))
        assertNotEquals(sig(posted(base)), sig(posted(base.copy(confirm = true))))
        assertEquals(sig(posted(base)), sig(posted(base.copy())))
    }
}
