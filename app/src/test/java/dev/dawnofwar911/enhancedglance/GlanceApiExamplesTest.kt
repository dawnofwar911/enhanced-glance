package dev.dawnofwar911.enhancedglance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlanceApiExamplesTest {
    @Test fun taskerTargetsThisApp() {
        assertEquals(
            "am broadcast -p dev.dawnofwar911.enhancedglance -a dev.dawnofwar911.enhancedglance.action.GLANCE_POST " +
                "--es id test --es title \"Hello from Tasker\" --es priority high --es expires_in_s 300 --es key k7mq",
            GlanceApiExamples.tasker("dev.dawnofwar911.enhancedglance", "k7mq"),
        )
    }

    @Test fun homeAssistantTargetsThisApp() {
        val yaml = GlanceApiExamples.homeAssistant("dev.dawnofwar911.enhancedglance", "k7mq")
        assertTrue(yaml.startsWith("action: notify.mobile_app_YOUR_PHONE\n"))
        assertTrue("intent_package_name: dev.dawnofwar911.enhancedglance\n" in yaml)
        assertTrue("intent_action: dev.dawnofwar911.enhancedglance.action.GLANCE_POST\n" in yaml)
        assertTrue(yaml.trimEnd().endsWith("key:k7mq"))
    }
}
