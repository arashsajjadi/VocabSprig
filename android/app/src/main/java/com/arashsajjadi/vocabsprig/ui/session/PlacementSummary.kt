package com.arashsajjadi.vocabsprig.ui.session

import com.arashsajjadi.vocabsprig.learning.TierProbe

/** Plain-language reading of a short check. It describes these answers, not the learner's level in general. */
data class PlacementSummary(val strength: String?, val gap: String, val uncertainty: String, val themeId: String?)

fun summarise(probe: TierProbe): PlacementSummary {
    val recognise = rate(probe.receptiveCorrect, probe.receptiveTotal)
    val recall = rate(probe.productiveCorrect, probe.productiveTotal)
    val strength = when {
        recognise >= STRONG && recognise >= recall -> "Recognising what words mean."
        recall >= STRONG -> "Recalling words from memory."
        else -> null
    }
    val gap = when {
        recognise - recall > DIFFERENCE -> "Recalling words is harder for you than recognising them, so practice will ask you to type them."
        recognise < STRONG && recall < STRONG -> "Many words at this level are still new to you."
        else -> "No clear difference between recognising and recalling."
    }
    val uncertainty = if (probe.finished) {
        "A rough estimate from ${probe.answered} questions. Lessons check new words first and skip those you know."
    } else {
        "You stopped after ${probe.answered}, so treat this as a first guess."
    }
    return PlacementSummary(strength, gap, uncertainty, probe.missed.maxByOrNull { it.value }?.key)
}

private fun rate(correct: Int, total: Int): Double = if (total == 0) 0.0 else correct.toDouble() / total

private const val STRONG = 0.6
private const val DIFFERENCE = 0.15
