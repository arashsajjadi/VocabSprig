package com.arashsajjadi.vocabsprig.ui.session

import com.arashsajjadi.vocabsprig.learning.TierProbe

/** Plain-language reading of a short check. It describes these answers, not the learner's level in general. */
data class PlacementSummary(val strength: String?, val gap: String, val uncertainty: String, val themeId: String?)

/** Recognition is all the check measures, so nothing is said about using words. */
fun summarise(probe: TierProbe): PlacementSummary {
    val recognise = rate(probe.receptiveCorrect, probe.receptiveTotal)
    val strength = "Recognising what words mean.".takeIf { recognise >= STRONG }
    val gap = if (recognise < STRONG) {
        "Many words at this level are still new to you."
    } else {
        "Lessons will check whether you can also type the words you picked out."
    }
    val uncertainty = if (probe.finished) {
        "A rough estimate from ${probe.answered} questions. It measures recognising words, not using them."
    } else {
        "You stopped after ${probe.answered}, so treat this as a first guess."
    }
    return PlacementSummary(strength, gap, uncertainty, probe.missed.maxByOrNull { it.value }?.key)
}

private fun rate(correct: Int, total: Int): Double = if (total == 0) 0.0 else correct.toDouble() / total

private const val STRONG = 0.6
