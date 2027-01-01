package com.arashsajjadi.vocabsprig.learning

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    private fun TierProbe.answer(outcome: ProbeOutcome, domain: String = "d") = record(outcome, receptive.band, domain)

    @Test
    fun theCheckClimbsAfterTwoSuccessesAndStepsDownAfterAMiss() {
        var probe = TierProbe().answer(ProbeOutcome.CORRECT)
        assertEquals("one success moves nothing", 3, probe.receptive.band)
        probe = probe.answer(ProbeOutcome.CORRECT)
        assertEquals(4, probe.receptive.band)
        probe = probe.answer(ProbeOutcome.DONT_KNOW)
        assertEquals("not knowing is a miss", 3, probe.receptive.band)
        probe = probe.answer(ProbeOutcome.WRONG)
        assertEquals(2, probe.receptive.band)
        probe = probe.answer(ProbeOutcome.WRONG)
        assertEquals("never below the easiest screened band", TierProbe.MIN_BAND, probe.receptive.band)
        assertEquals(listOf(5, 2, 1), listOf(probe.scored, probe.correct, probe.unknown))
    }

    @Test
    fun skipsGuessesAndHelpAreCountedButAreNotEvidence() {
        val before = TierProbe().answer(ProbeOutcome.CORRECT)
        for (outcome in listOf(ProbeOutcome.SKIPPED, ProbeOutcome.GUESSED, ProbeOutcome.ASSISTED)) {
            val after = before.answer(outcome, "other")
            assertEquals(outcome.name, before.receptive to before.history, after.receptive to after.history)
            assertEquals(before.domains, after.domains)
            assertEquals(before.answered + 1, after.answered)
        }
        val all = before.answer(ProbeOutcome.SKIPPED).answer(ProbeOutcome.GUESSED).answer(ProbeOutcome.ASSISTED)
        assertEquals(listOf(1, 1, 1), listOf(all.skipped, all.guessed, all.assisted))
    }

    @Test
    fun tooLittleEvidenceSuggestsNoStartingPoint() {
        assertNull("an immediate exit", TierProbe().suggestedBand())
        var skipping = TierProbe()
        while (!skipping.finished) skipping = skipping.answer(ProbeOutcome.SKIPPED)
        assertEquals(TierProbe.MAX_PROMPTS, skipping.skipped)
        assertNull("all skips", skipping.suggestedBand())
        val lucky = (1..4).fold(TierProbe().answer(ProbeOutcome.CORRECT)) { probe, _ -> probe.answer(ProbeOutcome.SKIPPED) }
        assertNull("one lucky answer", lucky.suggestedBand())
        assertNull("five answers", TierProbe(history = List(5) { 5 to true }).suggestedBand())
    }

    @Test
    fun aBandThatWasMostlySkippedIsNotPassed() {
        fun TierProbe.times(count: Int, outcome: ProbeOutcome, band: Int) =
            (1..count).fold(this) { probe, i -> probe.record(outcome, band, "$band-$outcome-$i") }

        // Two right in band 5 out of seven asked: only the two the learner knew were answered.
        val probe = TierProbe().times(4, ProbeOutcome.CORRECT, 3)
            .times(2, ProbeOutcome.CORRECT, 5).times(5, ProbeOutcome.SKIPPED, 5)
        assertEquals(3, probe.suggestedBand())
        // A band marked mostly as guesses is no better known.
        assertEquals(3, probe.times(3, ProbeOutcome.CORRECT, 4).times(4, ProbeOutcome.GUESSED, 4).suggestedBand())
        val skippedEverywhere = TierProbe().times(6, ProbeOutcome.CORRECT, 4).times(7, ProbeOutcome.SKIPPED, 4)
        assertNull("no band can be judged", skippedEverywhere.suggestedBand())
        assertEquals("half answered is enough", 4, skippedEverywhere.times(1, ProbeOutcome.CORRECT, 4).suggestedBand())
    }

    @Test
    fun theSuggestionIsTheHardestBandPassedElseTheEasiest() {
        val probe = TierProbe(history = listOf(2 to true, 2 to true, 3 to true, 3 to true, 4 to true, 4 to true, 4 to false, 5 to true))
        assertEquals("one answer in band 5 is not enough", 4, probe.suggestedBand())
        val none = TierProbe(history = listOf(3 to false, 2 to false, 2 to false, 2 to true, 2 to false, 2 to false))
        assertEquals(TierProbe.MIN_BAND, none.suggestedBand())
    }

    @Test
    fun aConsistentLearnerFinishesWithinTheLimitsNearTheirBand() {
        repeat(40) { seed ->
            val ability = TierProbe.MIN_BAND + Random(seed).nextInt(TierProbe.MAX_BAND - TierProbe.MIN_BAND + 1)
            var probe = TierProbe()
            var i = 0
            while (!probe.finished) {
                val outcome = if (probe.receptive.band <= ability) ProbeOutcome.CORRECT else ProbeOutcome.DONT_KNOW
                probe = probe.answer(outcome, "domain${i++ % 8}")
            }
            assertTrue(probe.answered in TierProbe.MIN_PROMPTS..TierProbe.MAX_PROMPTS)
            assertTrue("seed $seed: ${probe.suggestedBand()} vs $ability", abs(probe.suggestedBand()!! - ability) <= 1)
        }
    }
}
