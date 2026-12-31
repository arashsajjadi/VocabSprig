package com.arashsajjadi.vocabsprig.learning

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AuditTest {
    private fun candidate(id: String, pool: AuditPool, topic: String = "water", vararg channels: Channel) =
        AuditCandidate(id, pool, topic, 3, channels.associateWith { "$id-$it" })

    @Test
    fun itIsDueAWeekAfterTheLastOneOrTheFirstStudyDay() {
        assertEquals(false, Audit.isDue(today = 100, lastAuditDay = null, firstStudyDay = null))
        assertEquals(false, Audit.isDue(today = 100, lastAuditDay = null, firstStudyDay = 94))
        assertEquals(true, Audit.isDue(today = 100, lastAuditDay = null, firstStudyDay = 93))
        assertEquals(false, Audit.isDue(today = 100, lastAuditDay = 95, firstStudyDay = 10))
    }

    @Test
    fun onlyRetainedAndPreviouslyKnownWordsAreAudited() {
        assertEquals(AuditPool.RETAINED, Audit.pool(SenseState("a", lifecycle = Lifecycle.RETAINED, instructedAtMs = 1)))
        assertEquals(AuditPool.KNOWN_BEFORE, Audit.pool(SenseState("b", origin = Origin.PREVIOUSLY_KNOWN)))
        assertEquals(null, Audit.pool(SenseState("c", origin = Origin.NEW, instructedAtMs = 1, lifecycle = Lifecycle.LEARNING)))
    }

    @Test
    fun theSampleTakesTurnsBetweenPoolsChannelsAndTopics() {
        val both = arrayOf(Channel.PRODUCTIVE, Channel.RECEPTIVE)
        val retained = (1..30).map { candidate("r$it", AuditPool.RETAINED, if (it <= 27) "water" else "law", *both) }
        val known = (1..3).map { candidate("k$it", AuditPool.KNOWN_BEFORE, "water", *both) }
        val sample = Audit.sample(retained + known, seed = 5)
        assertEquals(Audit.SIZE, sample.size)
        assertEquals("one question per word", sample.size, sample.map { it.first.senseId }.toSet().size)
        assertEquals("every known word is small group", 3, sample.count { it.first.pool == AuditPool.KNOWN_BEFORE })
        assertTrue("both channels", sample.map { it.second }.toSet().size == 2)
        assertTrue("the rare topic is not crowded out", sample.count { it.first.topic == "law" } >= 2)
        assertEquals(sample, Audit.sample((retained + known).reversed(), seed = 5))
        assertEquals(30, Audit.eligible(retained)["RETAINED PRODUCTIVE"])
    }
}
