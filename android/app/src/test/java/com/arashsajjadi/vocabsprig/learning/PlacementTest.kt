package com.arashsajjadi.vocabsprig.learning

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.exp
import kotlin.random.Random

class PlacementTest {
    /** Independent reference: the same posterior integrated with Simpson's rule on a finer, wider grid. */
    private fun reference(responses: List<Pair<Double, Boolean>>): Double {
        val n = 4000
        val from = -8.0
        val h = 16.0 / n
        var numerator = 0.0
        var denominator = 0.0
        for (i in 0..n) {
            val theta = from + i * h
            var density = exp(-0.5 * theta * theta)
            for ((b, correct) in responses) {
                val p = 1.0 / (1.0 + exp(b - theta))
                density *= if (correct) p else 1 - p
            }
            val weight = if (i == 0 || i == n) 1 else if (i % 2 == 1) 4 else 2
            numerator += weight * theta * density
            denominator += weight * density
        }
        return numerator / denominator
    }

    @Test
    fun expectedAPosterioriMatchesIndependentIntegration() {
        val random = Random(5)
        repeat(20) {
            val responses = List(1 + random.nextInt(25)) { random.nextDouble(-2.5, 2.5) to random.nextBoolean() }
            assertEquals(reference(responses), Rasch.estimate(responses).mean, 2e-3)
        }
    }

    @Test
    fun extremePatternsStayFiniteAndUncertaintyShrinksWithEvidence() {
        val allRight = Rasch.estimate(List(30) { 0.0 to true })
        val allWrong = Rasch.estimate(List(30) { 0.0 to false })
        assertTrue(allRight.mean in 1.0..6.0)
        assertEquals(allRight.mean, -allWrong.mean, 1e-9)
        val none = Rasch.estimate(emptyList())
        assertEquals(0.0, none.mean, 1e-9)
        assertTrue(Rasch.estimate(List(20) { 0.0 to (it % 2 == 0) }).sd < none.sd)
    }

    @Test
    fun selectionPrefersInformativeItemsBelowQuotaAndIsReproducible() {
        val items = listOf("a" to -3.0, "b" to 0.1, "c" to 0.0, "d" to 2.9, "e" to -0.1)
        val pick = { seed: Int, asked: Map<String, Int> ->
            Rasch.next(0.0, items, { it.second }, { it.first }, asked, quota = 1, random = Random(seed))
        }
        assertEquals(pick(9, emptyMap()), pick(9, emptyMap()))
        val chosen = (1..50).map { pick(it, emptyMap())!!.first }.toSet()
        assertEquals(setOf("b", "c", "e"), chosen) // Only the three most informative are ever asked.
        assertTrue(pick(1, mapOf("b" to 1, "c" to 1, "e" to 1))!!.first in setOf("a", "d"))
        assertNotNull(pick(1, items.associate { it.first to 1 })) // Quotas never leave nothing to ask.
    }

    @Test
    fun stoppingNeedsEnoughDomainsOrTheBurdenCap() {
        val sharp = Rasch.Estimate(0.0, 0.3)
        assertTrue(!Rasch.finished(sharp, answered = 14, domainsCovered = 3, minItems = 12, maxItems = 30))
        assertTrue(Rasch.finished(sharp, answered = 14, domainsCovered = 6, minItems = 12, maxItems = 30))
        assertTrue(Rasch.finished(Rasch.Estimate(0.0, 1.0), answered = 30, domainsCovered = 2, minItems = 12, maxItems = 30))
    }

    @Test
    fun eachChannelClimbsAfterTwoSuccessesAndStepsDownAfterAFailure() {
        var probe = TierProbe()
        probe = probe.record(Channel.RECEPTIVE, AnswerResult.CORRECT, "a")
        probe = probe.record(Channel.PRODUCTIVE, AnswerResult.CORRECT, "b")
        assertEquals("one success in each channel moves neither", 3 to 3, probe.receptive.band to probe.productive.band)
        probe = probe.record(Channel.RECEPTIVE, AnswerResult.CORRECT, "c")
        assertEquals(4 to 3, probe.receptive.band to probe.productive.band)
        probe = probe.record(Channel.PRODUCTIVE, AnswerResult.DONT_KNOW, "d")
        assertEquals(4 to 2, probe.receptive.band to probe.productive.band)
        val skipped = probe.record(Channel.RECEPTIVE, AnswerResult.SKIPPED, "d")
        assertEquals(probe.history, skipped.history)
        assertEquals(probe.answered + 1, skipped.answered)
        val helped = probe.record(Channel.RECEPTIVE, AnswerResult.CORRECT, "e", assisted = true)
        assertEquals("help shows nothing about the level", probe.receptive to probe.history, helped.receptive to helped.history)
        assertEquals(probe.answered + 1, helped.answered)
    }

    @Test
    fun theProbeFinishesBetweenTwelveAndThirtyPrompts() {
        repeat(20) { seed ->
            val random = Random(seed)
            val ability = 1 + random.nextInt(5)
            var probe = TierProbe()
            var i = 0
            while (!probe.finished) {
                val channel = if (i % 2 == 0) Channel.RECEPTIVE else Channel.PRODUCTIVE
                val knows = probe.tier(channel).band <= ability
                probe = probe.record(
                    channel,
                    if (knows) AnswerResult.CORRECT else AnswerResult.INCORRECT,
                    "domain${i % 8}",
                )
                i++
            }
            assertTrue(probe.answered in TierProbe.MIN_PROMPTS..TierProbe.MAX_PROMPTS)
            assertTrue("seed $seed: ${probe.estimatedBand()} vs $ability", abs(probe.estimatedBand() - ability) <= 1)
        }
    }

    @Test
    fun oneLuckyAnswerDoesNotRaiseTheLevel() {
        val probe = TierProbe(history = listOf(2 to true, 2 to true, 3 to true, 3 to true, 4 to true))
        assertEquals(3, probe.estimatedBand())
        assertEquals(1, TierProbe(history = listOf(2 to false, 1 to false)).estimatedBand())
    }
}
