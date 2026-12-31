package com.arashsajjadi.vocabsprig.exercises

import com.arashsajjadi.vocabsprig.learning.AnswerResult
import java.text.Normalizer
import java.util.Locale

sealed interface Response {
    data class Choice(val index: Int) : Response
    data class Typed(val text: String) : Response
    /** Indices into the exercise parts, in the learner's order. */
    data class Order(val parts: List<Int>) : Response
    /** Error correction only: the sentence needs no change. */
    data object Unchanged : Response
    /** Matching only: chosen term index for each definition index. */
    data class Matches(val pairs: Map<Int, Int>) : Response
    data object DontKnow : Response
}

enum class Closeness { NONE, SPELLING, WORD_DIFFERENCES, SYNONYM }

data class Grade(
    val result: AnswerResult,
    val closeness: Closeness = Closeness.NONE,
    /** Words of the expected sentence that were missing or different, for dictation feedback. */
    val missed: List<String> = emptyList(),
) {
    val correct: Boolean get() = result == AnswerResult.CORRECT
}

/**
 * Deterministic marking of closed items. Capital letters, spacing, apostrophe style and final punctuation
 * never matter; spelling does. A near miss is reported as feedback but is not correct.
 */
object Grader {
    fun grade(exercise: Exercise, response: Response): Grade {
        if (response == Response.DontKnow) return Grade(AnswerResult.DONT_KNOW)
        val payload = exercise.payload
        return when (exercise.type.interaction) {
            Interaction.CHOICE -> {
                val choice = response as? Response.Choice ?: return Grade(AnswerResult.INCORRECT)
                Grade(if (choice.index == payload.correct) AnswerResult.CORRECT else AnswerResult.INCORRECT)
            }
            Interaction.TYPED -> if (response is Response.Choice && payload.options.isNotEmpty()) {
                // The word-bank scaffold offered when retrying a missed gap.
                Grade(if (response.index == payload.correct) AnswerResult.CORRECT else AnswerResult.INCORRECT)
            } else {
                gradeTyped((response as? Response.Typed)?.text.orEmpty(), payload.accepted, payload.synonyms)
            }
            Interaction.ORDER -> {
                val order = (response as? Response.Order)?.parts.orEmpty()
                val given = order.mapNotNull { payload.parts.getOrNull(it) }
                val accepted = payload.orders.map { ids -> ids.map { payload.parts[it] } }
                Grade(if (order.size == payload.parts.size && given in accepted) AnswerResult.CORRECT else AnswerResult.INCORRECT)
            }
            Interaction.CORRECTION -> when (response) {
                Response.Unchanged -> Grade(if (payload.unchanged) AnswerResult.CORRECT else AnswerResult.INCORRECT)
                is Response.Typed -> gradeSentence(response.text, payload.accepted)
                else -> Grade(AnswerResult.INCORRECT)
            }
            Interaction.DICTATION -> gradeSentence((response as? Response.Typed)?.text.orEmpty(), payload.accepted)
            Interaction.MATCH -> {
                val pairs = (response as? Response.Matches)?.pairs.orEmpty()
                val correct = pairs.size == payload.parts.size && pairs.all { (definition, term) -> definition == term }
                Grade(if (correct) AnswerResult.CORRECT else AnswerResult.INCORRECT)
            }
            Interaction.WRITE, Interaction.SPEAK, Interaction.DIALOGUE ->
                error("Open production is formative and is never auto-marked")
        }
    }

    fun gradeTyped(answer: String, accepted: List<String>, synonyms: List<String> = emptyList()): Grade {
        val given = normalize(answer)
        val expected = accepted.map(::normalize)
        return when {
            given.isEmpty() -> Grade(AnswerResult.INCORRECT)
            given in expected -> Grade(AnswerResult.CORRECT)
            synonyms.any { isFormOf(given, normalize(it)) } -> Grade(AnswerResult.INCORRECT, Closeness.SYNONYM)
            expected.any { it.length >= 5 && editDistance(given, it) == 1 } ->
                Grade(AnswerResult.INCORRECT, Closeness.SPELLING)
            else -> Grade(AnswerResult.INCORRECT)
        }
    }

    /**
     * Whether [given] is [word] or a regular inflection of it, inflecting the first word of a phrase. It only
     * decides whether to ask again, so matching a form that does not exist costs nothing.
     */
    private fun isFormOf(given: String, word: String): Boolean {
        val head = word.substringBefore(' ')
        val rest = word.removePrefix(head)
        if (!given.endsWith(rest)) return false
        val typed = given.removeSuffix(rest)
        val stems = buildList {
            add(head)
            if (head.endsWith('e')) add(head.dropLast(1))
            if (head.endsWith('y')) add(head.dropLast(1) + "i")
            head.lastOrNull()?.let { add(head + it) }
        }
        return typed == head || stems.any { typed.startsWith(it) && typed.removePrefix(it) in INFLECTIONS }
    }

    private val INFLECTIONS = setOf("s", "es", "ed", "d", "ing")

    fun gradeSentence(answer: String, accepted: List<String>): Grade {
        val given = words(answer)
        if (accepted.any { words(it) == given }) return Grade(AnswerResult.CORRECT)
        val best = accepted.map(::words).minByOrNull { tokenDistance(it, given) } ?: return Grade(AnswerResult.INCORRECT)
        val remaining = given.toMutableList()
        val missed = best.filterNot { remaining.remove(it) }
        val close = tokenDistance(best, given) <= maxOf(1, best.size / 5)
        return Grade(AnswerResult.INCORRECT, if (close) Closeness.WORD_DIFFERENCES else Closeness.NONE, missed)
    }

    fun normalize(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFC)
            .replace('’', '\'').replace('‘', '\'').replace('“', '"').replace('”', '"')
            .trim()
            .replace(Regex("\\s+"), " ")
            .lowercase(Locale.ROOT)
            .trimEnd('.', '!', '?', ',', ';', ':', ' ')

    /** Words and numbers only, so punctuation differences in a sentence are ignored. */
    fun words(value: String): List<String> =
        Regex("[\\p{L}\\p{N}]+(?:['-][\\p{L}\\p{N}]+)*").findAll(normalize(value)).map { it.value }.toList()

    /** Damerau-Levenshtein distance (optimal string alignment): a swapped pair of letters counts once. */
    fun editDistance(a: String, b: String): Int = distance(a.toList(), b.toList())

    private fun tokenDistance(a: List<String>, b: List<String>): Int = distance(a, b)

    private fun <T> distance(a: List<T>, b: List<T>): Int {
        val d = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in 0..a.size) d[i][0] = i
        for (j in 0..b.size) d[0][j] = j
        for (i in 1..a.size) {
            for (j in 1..b.size) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
                }
            }
        }
        return d[a.size][b.size]
    }
}
