package com.arashsajjadi.vocabsprig.ui.tutor

import com.arashsajjadi.vocabsprig.tutor.Assessment
import com.arashsajjadi.vocabsprig.tutor.Evaluation
import com.arashsajjadi.vocabsprig.tutor.Formality
import com.arashsajjadi.vocabsprig.tutor.Judgement
import com.arashsajjadi.vocabsprig.tutor.Naturalness
import com.arashsajjadi.vocabsprig.tutor.WordFacts

/** Turns a checked record into the few lines the learner reads. */
object Feedback {
    fun describe(assessment: Assessment, word: WordFacts?): String = when (assessment) {
        is Assessment.MissingTarget -> assessment.verb?.let {
            "You wrote \"$it\", but not the whole phrase \"${assessment.word.lemma}\". Try again with the full phrase."
        } ?: "Your sentence doesn't use \"${assessment.word.lemma}\" yet. Try again and include it."
        is Assessment.TooLong ->
            "That is too long to check at once. Check one paragraph at a time, up to ${assessment.limit} characters."
        is Assessment.Judged -> describe(assessment.evaluation)
        is Assessment.Unresolved -> listOfNotNull(
            "I couldn't check this reliably, so there is no verdict.",
            word?.example?.let { "Compare with this example from your word list: $it" },
        ).joinToString("\n\n")
        Assessment.Unavailable -> "No tutor model is ready."
    }

    /** A correct sentence gets a short confirmation; a change is shown with its reason. */
    fun describe(e: Evaluation): String {
        val unsure = e.grammar == Judgement.UNCERTAIN || e.targetUsage == Judgement.UNCERTAIN
        val lines = mutableListOf<String>()
        when {
            e.correctionRequired -> {
                lines += "One change needed."
                e.correctedSentence?.let { lines += it }
                lines += e.explanation
                lines += details(e)
            }
            unsure -> {
                lines += "I'm not sure about this one."
                lines += e.explanation
            }
            else -> lines += "Correct."
        }
        e.optionalImprovement?.let { lines += "Optional: $it" }
        return lines.joinToString("\n")
    }

    private fun details(e: Evaluation): String = listOfNotNull(
        judgement("Grammar", e.grammar),
        judgement("Word use", e.targetUsage),
        e.naturalness.takeIf { it != Naturalness.UNCERTAIN }?.let { "Naturalness: ${it.name.lowercase()}" },
        e.register.takeIf { it != Formality.UNCERTAIN && it != Formality.NOT_APPLICABLE }
            ?.let { "Register: ${it.name.lowercase()}" },
    ).joinToString(" · ")

    private fun judgement(name: String, value: Judgement): String? = when (value) {
        Judgement.CORRECT -> "$name: fine"
        Judgement.INCORRECT -> "$name: to fix"
        Judgement.UNCERTAIN -> "$name: unsure"
        Judgement.NOT_APPLICABLE -> null
    }
}
