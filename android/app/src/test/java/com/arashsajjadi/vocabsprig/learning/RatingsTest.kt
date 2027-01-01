package com.arashsajjadi.vocabsprig.learning

import com.arashsajjadi.vocabsprig.exercises.ExerciseType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RatingsTest {
    @Test
    fun onlyScoredUnaidedAnswersAreGradedAndAHintedMissAlwaysCounts() {
        assertEquals(Rating.Good, ratingFor(AnswerResult.CORRECT, countsAsEvidence = true))
        assertEquals(Rating.Hard, ratingFor(AnswerResult.CORRECT, true, learnerChoice = Rating.Hard))
        assertEquals(Rating.Easy, ratingFor(AnswerResult.CORRECT, true, learnerChoice = Rating.Easy))
        assertEquals("a right answer is never Again", Rating.Good, ratingFor(AnswerResult.CORRECT, true, Rating.Again))
        assertEquals(Rating.Again, ratingFor(AnswerResult.INCORRECT, true, learnerChoice = Rating.Easy))
        assertEquals(Rating.Again, ratingFor(AnswerResult.DONT_KNOW, true))
        assertNull("practice", ratingFor(AnswerResult.CORRECT, countsAsEvidence = false))
        assertNull(ratingFor(AnswerResult.SKIPPED, true))
        assertEquals(Rating.Again, ratingFor(AnswerResult.INCORRECT, countsAsEvidence = false, hintedFailure = true))
    }

    @Test
    fun measuredMedianTimesReplaceTheEstimatesAfterThreeAnswers() {
        val durations = Durations(
            mapOf(
                ExerciseType.CLOZE to listOf(40_000L, 9_000L, 12_000L),
                ExerciseType.DICTATION to listOf(5_000L, 6_000L),
                ExerciseType.SENTENCE_BUILDING to listOf(100L, 200L, 300L),
            ),
        )
        assertEquals(12, durations.of(ExerciseType.CLOZE))
        assertEquals("two answers are too few", ExerciseType.DICTATION.seconds, durations.of(ExerciseType.DICTATION))
        assertEquals("never under three seconds", 3, durations.of(ExerciseType.SENTENCE_BUILDING))
        assertEquals(Durations.STUDY_SECONDS, durations.of(null))
    }
}
