package dev.dawnofwar911.enhancedglance.smartspace.glance

import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget.FeatureType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlanceRankerTest {
    private fun card(id: String, score: Float, type: FeatureType = FeatureType.FEATURE_UNDEFINED) =
        SmartspaceTarget(id = id, score = score, featureType = type)

    @Test fun emptyClearsTheFront() {
        val ranker = GlanceRanker(currentId = "a")
        assertTrue(ranker.pick(emptyList()).isEmpty())
        assertNull(ranker.frontId)
    }

    @Test fun bestFirstThenByScore() {
        val ranker = GlanceRanker()
        val picked = ranker.pick(listOf(card("a", 1f), card("b", 3f), card("c", 2f)))
        assertEquals(listOf("b", "c", "a"), picked.map { it.id })
        assertEquals("b", ranker.frontId)
    }

    @Test fun frontCardStaysWithinTheMargin() {
        val ranker = GlanceRanker(currentId = "a")
        val picked = ranker.pick(listOf(card("a", 5f), card("b", 5.5f)))
        assertEquals("a", picked.first().id)
        // Lifted just above the best so a score-sorting view keeps it in front.
        assertEquals(5.51f, picked.first().score, 0.0001f)
        assertEquals("a", ranker.frontId)
    }

    @Test fun challengerBeyondTheMarginWins() {
        val ranker = GlanceRanker(currentId = "a")
        assertEquals("b", ranker.pick(listOf(card("a", 5f), card("b", 6f))).first().id)
    }

    @Test fun timerTakesOverStraightAway() {
        val ranker = GlanceRanker(currentId = "a")
        val picked = ranker.pick(listOf(card("a", 5f), card("t", 5.2f, FeatureType.FEATURE_TIMER)))
        assertEquals("t", picked.first().id)
    }

    @Test fun goneFrontCardIsReplaced() {
        val ranker = GlanceRanker(currentId = "gone")
        assertEquals("b", ranker.pick(listOf(card("a", 1f), card("b", 2f))).first().id)
    }
}
