package com.arashsajjadi.vocabsprig.ui

import com.arashsajjadi.vocabsprig.learning.ProbeOutcome
import com.arashsajjadi.vocabsprig.learning.TierProbe
import com.arashsajjadi.vocabsprig.ui.session.summarise
import org.junit.Assert.assertEquals
import org.junit.Test

/** What the result of a starting-point check says. */
class PlacementSummaryTest {
    private fun probe(vararg outcomes: ProbeOutcome) =
        outcomes.foldIndexed(TierProbe()) { index, probe, outcome -> probe.record(outcome, 3, "topic$index") }

    @Test
    fun tooFewAnswersSaysWhatASuggestionNeedsAndWhatAMissDoes() {
        val summary = summarise(probe(ProbeOutcome.CORRECT, ProbeOutcome.DONT_KNOW, ProbeOutcome.SKIPPED))
        assertEquals("Not enough answers to suggest a starting point.", summary.headline)
        assertEquals(
            listOf(
                "A suggestion needs 6 answers that aren't skips or guesses.",
                "The level of new words stays as it was.",
                "Guesses and skips don't count.",
                "Missed words that suit your goal are taught first.",
            ),
            summary.notes,
        )
    }

    @Test
    fun enoughAnswersInBandsThatWereMostlySkippedSaysThatInstead() {
        val outcomes = List(6) { ProbeOutcome.CORRECT } + List(7) { ProbeOutcome.SKIPPED }
        val all = outcomes.foldIndexed(TierProbe()) { index, probe, outcome -> probe.record(outcome, 3, "topic$index") }
        assertEquals("Too many questions were skipped or guessed to suggest one.", summarise(all).notes.first())
    }
}
