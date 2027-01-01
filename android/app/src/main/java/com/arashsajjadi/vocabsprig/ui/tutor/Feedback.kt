package com.arashsajjadi.vocabsprig.ui.tutor

import com.arashsajjadi.vocabsprig.tutor.Assessment
import com.arashsajjadi.vocabsprig.tutor.Evaluation
import com.arashsajjadi.vocabsprig.tutor.Outcome
import com.arashsajjadi.vocabsprig.tutor.Verdict
import com.arashsajjadi.vocabsprig.tutor.WordClass
import com.arashsajjadi.vocabsprig.tutor.WordFacts

/** Turns a checked record into the few lines the learner reads. */
object Feedback {
    /** What the learner is asked to write, also given to the model as the task. */
    fun objective(word: WordFacts): String {
        val name = "\u201C${word.lemma}\u201D"
        return when (val pos = word.pos) {
            "noun", "verb" -> "Write your own sentence with $name as a $pos."
            "adjective", "adverb" -> "Write your own sentence with $name as an $pos."
            "phrasal verb" -> "Write your own sentence with the phrasal verb $name."
            else -> "Write your own sentence that uses $name."
        }
    }

    fun describe(assessment: Assessment, word: WordFacts?): String = when (assessment) {
        is Assessment.MissingTarget -> assessment.verb?.let {
            "You wrote \"$it\", but not the whole phrase \"${assessment.word.lemma}\". Try again with the full phrase."
        } ?: "Your sentence doesn't use \"${assessment.word.lemma}\" yet. Try again and include it."
        is Assessment.TooLong ->
            "That is too long to check at once. Check one paragraph at a time, up to ${assessment.limit} characters."
        is Assessment.Judged -> describe(assessment.evaluation, word)
        is Assessment.Unresolved -> listOfNotNull(
            "I couldn't check this reliably, so there is no verdict.",
            word?.example?.let { "Compare with this example: $it" },
        ).joinToString("\n\n")
        Assessment.Unavailable -> listOfNotNull(
            "No sentence checker is in use, so this sentence isn't judged.",
            word?.example?.let { "Compare with this example: $it" },
        ).joinToString("\n\n")
    }

    fun outcome(e: Evaluation, word: WordFacts?): Outcome =
        Verdict.of(e, Verdict.expectedClass(word?.pos), targeted = word != null)

    /** One or two points, the corrected sentence when there is one, and nothing else. */
    fun describe(e: Evaluation, word: WordFacts?): String {
        val expected = Verdict.expectedClass(word?.pos)
        val name = word?.let { "\u201C${it.lemma}\u201D" }.orEmpty()
        val example = word?.example?.let { "Example: $it" }
        val lines = when (outcome(e, word)) {
            Outcome.CORRECT -> listOfNotNull("Correct.", e.optionalImprovement?.let { "Also natural: $it" })
            Outcome.OTHER_CLASS -> listOfNotNull(
                "Your sentence is correct, but you used $name as ${named(e.usedAs)}. " +
                    "Try using it as ${named(checkNotNull(expected))}.",
                e.optionalImprovement?.let { "For example: $it" } ?: example,
            )
            Outcome.OTHER_MEANING -> listOfNotNull(
                "Your sentence is correct, but $name has another meaning here." +
                    (word?.meaning?.let { " Try this meaning: $it" } ?: ""),
                example,
            )
            Outcome.NEEDS_CHANGE -> listOfNotNull(
                "$name doesn't fit this sentence.".takeIf { e.correctedSentence == null && word != null },
                e.explanation,
                e.correctedSentence?.let { "Corrected: $it" } ?: example,
                if (Verdict.otherClass(e.usedAs, expected)) {
                    "Also, $name is ${named(e.usedAs)} here; the task asks for ${named(checkNotNull(expected))}."
                } else {
                    null
                },
            )
            Outcome.UNSURE -> listOfNotNull(
                "I'm not sure about this one, so I'm not marking it.",
                e.optionalImprovement?.let { "One possibility: $it" },
            )
        }
        return lines.joinToString("\n\n")
    }

    private fun named(used: WordClass): String = when (used) {
        WordClass.ADJECTIVE, WordClass.ADVERB -> "an ${used.name.lowercase()}"
        else -> "a ${used.name.lowercase()}"
    }
}
