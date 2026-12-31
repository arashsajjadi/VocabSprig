package com.arashsajjadi.vocabsprig.data.sources

import com.arashsajjadi.vocabsprig.exercises.ExercisePayload
import com.arashsajjadi.vocabsprig.exercises.ExerciseType

data class PersonalQuestion(
    val id: String,
    val type: ExerciseType,
    val partition: String,
    val family: String,
    val payload: ExercisePayload,
)

/**
 * Recall questions for the learner's own reviewed entry, built only from their words. A delayed check needs a
 * second sentence that was never practised; without one there is no delayed check, so the word cannot be
 * counted as retained on a repeated question.
 */
object PersonalExercises {

    fun of(entryId: String, lemma: String, gloss: String?, example: String?, checkExample: String?): List<PersonalQuestion> {
        val meaning = gloss?.trim()?.takeIf { it.isNotEmpty() } ?: return emptyList()
        val forms = forms(lemma)
        val definition = Terms.mask(meaning, forms)
        val targets = listOf(entryId)
        val out = mutableListOf<PersonalQuestion>()
        fun add(suffix: String, type: ExerciseType, partition: String, family: String, payload: ExercisePayload) {
            out += PersonalQuestion("$entryId:$suffix", type, partition, "$entryId.$family", payload.copy(targets = targets))
        }

        add(
            "E03", ExerciseType.DEFINITION_RECALL, "practice", "definition",
            ExercisePayload(
                prompt = "Type the word or phrase that means:", text = definition, accepted = listOf(lemma),
                hint = hint(lemma),
            ),
        )
        gap(example, forms)?.let { (sentence, answer) ->
            add(
                "E06", ExerciseType.CLOZE, "practice", "example",
                ExercisePayload(
                    prompt = "Type the missing word.", text = sentence, accepted = listOf(answer),
                    hint = hint(answer), explanation = example,
                ),
            )
        }
        val held = checkExample?.takeIf { Terms.sentenceKey(it) != Terms.sentenceKey(example.orEmpty()) }
        gap(held, forms)?.let { (sentence, answer) ->
            add(
                "E27", ExerciseType.DELAYED_RECALL, "verification", "check",
                ExercisePayload(
                    prompt = "Complete the sentence. It means: $definition", text = sentence,
                    accepted = listOf(answer), hint = hint(answer), explanation = held,
                ),
            )
        }
        add(
            "E21", ExerciseType.ORIGINAL_SENTENCE, "practice", "own",
            ExercisePayload(
                prompt = "Write one sentence using “$lemma”.",
                points = listOf("Uses “$lemma” with this meaning: $meaning", "One clear, complete sentence."),
                reference = example,
            ),
        )
        return out
    }

    /** The word itself and regular endings, enough to find it in the learner's own sentence. */
    private fun forms(lemma: String): List<String> {
        val stem = lemma.removeSuffix("e")
        return listOf(lemma, "${lemma}s", "${lemma}es", "${lemma}d", "${lemma}ed", "${stem}ing").distinct()
    }

    private fun gap(sentence: String?, forms: List<String>): Pair<String, String>? {
        if (sentence.isNullOrBlank()) return null
        for (form in forms) {
            val (blanked, found) = Terms.blank(sentence, form) ?: continue
            // Another copy of the word elsewhere in the sentence would give the answer away.
            return Terms.mask(blanked, forms) to found
        }
        return null
    }

    private fun hint(answer: String): String =
        answer.split(" ").joinToString(" ") { word -> word.take(1) + "_".repeat((word.length - 1).coerceAtLeast(0)) }
}
