package com.arashsajjadi.vocabsprig.ui.session

import com.arashsajjadi.vocabsprig.learning.TierProbe

/**
 * Plain-language reading of a starting-point check. It describes these answers and where lessons will begin,
 * never the learner's English in general: the bands are uncalibrated word-frequency groups.
 */
data class PlacementSummary(val headline: String, val counts: String?, val notes: List<String>)

fun summarise(probe: TierProbe?): PlacementSummary {
    if (probe == null || probe.answered == 0) {
        return PlacementSummary("No questions were answered.", null, listOf(UNCHANGED))
    }
    val band = probe.suggestedBand()
    val wrong = probe.scored - probe.correct - probe.unknown
    val counts = listOfNotNull(
        "${probe.correct} right",
        wrong.takeIf { it > 0 }?.let { "$it wrong" },
        probe.unknown.takeIf { it > 0 }?.let { "$it “I don't know”" },
        probe.guessed.takeIf { it > 0 }?.let { "$it right but marked as a guess" },
        probe.skipped.takeIf { it > 0 }?.let { "$it skipped" },
        probe.assisted.takeIf { it > 0 }?.let { "$it answered with help" },
    ).joinToString(" · ")
    val notes = buildList {
        if (band == null) {
            add(
                if (probe.scored < TierProbe.MIN_SCORED) {
                    "A suggestion needs ${TierProbe.MIN_SCORED} answers that aren't skips or guesses."
                } else {
                    "Too many questions were skipped or guessed to suggest one."
                },
            )
            add("The level of new words stays as it was.")
        } else {
            add("This checked only recognising meanings. It is not a test score or an English level.")
            add("Words you picked are checked again on another day, without choices.")
        }
        if (probe.exhausted) {
            add("There were no more new words to ask, so the check was shorter.")
        } else if (!probe.finished && band != null) {
            add("You stopped early, so treat this as a first guess.")
        }
        if (probe.guessed + probe.skipped > 0) add("Guesses and skips don't count.")
        // A miss is a word the learner doesn't know yet. Lessons take such words first, if the goal includes them.
        if (wrong + probe.unknown > 0) add("Missed words that suit your goal are taught first.")
    }
    val headline = band?.let { "New words will start with ${range(it)}." } ?: "Not enough answers to suggest a starting point."
    return PlacementSummary(headline, counts, notes)
}

private fun range(band: Int): String = when (band) {
    TierProbe.MIN_BAND -> "common words"
    3 -> "fairly common words"
    4 -> "less common words"
    else -> "rare words"
}

private const val UNCHANGED = "The level of new words stays as it was."
