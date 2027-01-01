package com.arashsajjadi.vocabsprig.exercises

import com.arashsajjadi.vocabsprig.learning.AnswerResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GraderTest {
    private fun exercise(type: ExerciseType, payload: ExercisePayload) =
        Exercise("q", 1, type, "s", null, "f", "practice", payload)

    @Test
    fun typedAnswersIgnoreCaseSpacingAndFinalPunctuationButNotSpelling() {
        val item = exercise(ExerciseType.DEFINITION_RECALL, ExercisePayload(accepted = listOf("mitigate")))
        assertTrue(Grader.grade(item, Response.Typed("  Mitigate.  ")).correct)
        val near = Grader.grade(item, Response.Typed("mitigae"))
        assertEquals(AnswerResult.INCORRECT, near.result)
        assertEquals(Closeness.SPELLING, near.closeness)
        assertEquals(Closeness.SPELLING, Grader.grade(item, Response.Typed("miitgate")).closeness)
        assertEquals(Closeness.NONE, Grader.grade(item, Response.Typed("reduce")).closeness)
    }

    @Test
    fun aSynonymInAnyRegularFormAsksForAnotherWordInsteadOfCountingAsWrong() {
        val item = exercise(
            ExerciseType.CLOZE,
            ExercisePayload(accepted = listOf("mitigated"), synonyms = listOf("reduce", "lessen", "stop", "rely on")),
        )
        for (word in listOf("reduce", "Reduced", "reducing", "lessens", "stopped", "relied on")) {
            assertEquals(word, Closeness.SYNONYM, Grader.grade(item, Response.Typed(word)).closeness)
        }
        for (word in listOf("increased", "reduction", "rely", "mitigate")) {
            assertEquals(word, AnswerResult.INCORRECT, Grader.grade(item, Response.Typed(word)).result)
            assertFalse(word, Grader.grade(item, Response.Typed(word)).closeness == Closeness.SYNONYM)
        }
        assertTrue(Grader.grade(item, Response.Typed("mitigated")).correct)
    }

    @Test
    fun listedSpellingVariantsAndApostrophesAreAccepted() {
        val item = exercise(ExerciseType.CLOZE, ExercisePayload(accepted = listOf("prioritized", "prioritised")))
        assertTrue(Grader.grade(item, Response.Typed("Prioritised")).correct)
        val apostrophe = exercise(ExerciseType.CLOZE, ExercisePayload(accepted = listOf("neighbour's")))
        assertTrue(Grader.grade(apostrophe, Response.Typed("neighbour’s")).correct)
    }

    @Test
    fun sentenceOrderAcceptsOnlyListedArrangements() {
        val item = exercise(
            ExerciseType.SENTENCE_BUILDING,
            ExercisePayload(parts = listOf("the city", "today", "acted"), orders = listOf(listOf(0, 2, 1), listOf(1, 0, 2))),
        )
        assertTrue(Grader.grade(item, Response.Order(listOf(1, 0, 2))).correct)
        assertFalse(Grader.grade(item, Response.Order(listOf(0, 1, 2))).correct)
        assertFalse(Grader.grade(item, Response.Order(listOf(0, 2))).correct)
    }

    @Test
    fun repeatedWordsInASentenceToOrderAreInterchangeable() {
        val item = exercise(
            ExerciseType.SENTENCE_BUILDING,
            ExercisePayload(parts = listOf("the", "cat", "saw", "the", "dog"), orders = listOf(listOf(0, 1, 2, 3, 4))),
        )
        assertTrue(Grader.grade(item, Response.Order(listOf(3, 1, 2, 0, 4))).correct)
        assertFalse(Grader.grade(item, Response.Order(listOf(0, 4, 2, 3, 1))).correct)
    }

    @Test
    fun errorCorrectionKnowsWhenNothingNeedsChanging() {
        val broken = exercise(ExerciseType.ERROR_CORRECTION, ExercisePayload(accepted = listOf("It is a viable option.")))
        assertFalse(Grader.grade(broken, Response.Unchanged).correct)
        assertTrue(Grader.grade(broken, Response.Typed("it is a viable option")).correct)
        val fine = exercise(
            ExerciseType.ERROR_CORRECTION,
            ExercisePayload(accepted = listOf("It is a viable option."), unchanged = true),
        )
        assertTrue(Grader.grade(fine, Response.Unchanged).correct)
    }

    @Test
    fun dictationReportsTheWordsThatWereMissed() {
        val item = exercise(ExerciseType.DICTATION, ExercisePayload(accepted = listOf("Planting trees can mitigate the effects.")))
        assertTrue(Grader.grade(item, Response.Typed("planting trees can mitigate the effects")).correct)
        val grade = Grader.grade(item, Response.Typed("planting trees can mitigate effects"))
        assertEquals(listOf("the"), grade.missed)
        assertEquals(Closeness.WORD_DIFFERENCES, grade.closeness)
    }

    @Test
    fun doNotKnowIsItsOwnResultNotAGuess() {
        val item = exercise(ExerciseType.MEANING_IN_CONTEXT, ExercisePayload(options = listOf("a", "b"), correct = 0))
        assertEquals(AnswerResult.DONT_KNOW, Grader.grade(item, Response.DontKnow).result)
        assertTrue(Grader.grade(item, Response.Choice(0)).correct)
    }
}
