package com.arashsajjadi.vocabsprig.learning

import org.junit.Assert.assertEquals
import org.junit.Test

class LessonRulesTest {
    private val durations = Durations()

    @Test
    fun topicsAreJudgedByUnaidedRecallCountingEachWordOnceADay() {
        val productive = Channel.PRODUCTIVE
        val right = AnswerResult.CORRECT
        assertEquals(true, LessonRules.measuresKnowledge(productive, Purpose.DIAGNOSTIC, right, true, 1))
        assertEquals(false, LessonRules.measuresKnowledge(Channel.RECEPTIVE, Purpose.DIAGNOSTIC, right, true, 1))
        assertEquals(false, LessonRules.measuresKnowledge(productive, Purpose.LEARNING, right, true, 1))
        assertEquals(false, LessonRules.measuresKnowledge(productive, Purpose.SCHEDULED_REVIEW, AnswerResult.SKIPPED, true, 1))
        val answers = listOf(
            TopicAnswer("a", "water", correct = false, atMs = 1),
            TopicAnswer("a", "water", correct = true, atMs = 2),
            TopicAnswer("b", "water", correct = false, atMs = 3),
            TopicAnswer("a", "water", correct = false, atMs = 86_400_000),
        )
        val stats = LessonRules.topicStats(answers, listOf("water", "law"))
        assertEquals(3 to 1, stats.getValue("water").let { it.attempts to it.correct })
        assertEquals(1.0 / 3, stats.getValue("water").accuracy, 1e-9)
        assertEquals(TopicStat(0, 0, 1), stats.getValue("law"))

        // Failing hard recall says nothing about a topic next to passing easy recognition of another.
        val mixed = listOf(
            TopicAnswer("c", "water", correct = false, atMs = 1, channel = Channel.PRODUCTIVE, band = 4),
            TopicAnswer("d", "law", correct = true, atMs = 2, channel = Channel.RECEPTIVE, band = 1),
            TopicAnswer("e", "law", correct = true, atMs = 3, channel = Channel.RECEPTIVE, band = 1),
        )
        val compared = LessonRules.topicStats(mixed, emptyList())
        assertEquals(compared.getValue("water").accuracy, compared.getValue("law").accuracy, 1e-9)
    }

    @Test
    fun blocksShrinkWithTheTimeThereIs() {
        assertEquals(10, LessonRules.newLimit(GoalMetric.RETAINED, 3600, 1, durations))
        assertEquals(5, LessonRules.newLimit(GoalMetric.RETAINED, 3600, null, durations))
        assertEquals(5, LessonRules.newLimit(GoalMetric.RETAINED, 3600, 4, durations))
        assertEquals(2, LessonRules.newLimit(GoalMetric.RETAINED, 300, 1, durations))
        assertEquals(0, LessonRules.newLimit(GoalMetric.RETAINED, 100, 1, durations))
    }

    @Test
    fun checkingAndTeachingStopWhereTheNewWordsWouldNotFit() {
        assertEquals(5, LessonRules.moreChecks(2, 1, spentSeconds = 150, lessonSeconds = 1800, durations))
        assertEquals(1, LessonRules.moreChecks(2, 1, spentSeconds = 150, lessonSeconds = 600, durations))
        assertEquals(0, LessonRules.moreChecks(2, 1, spentSeconds = 300, lessonSeconds = 600, durations))
        assertEquals(0, LessonRules.moreChecks(5, 1, spentSeconds = 150, lessonSeconds = 1800, durations))
        assertEquals(0, LessonRules.moreChecks(2, 2, spentSeconds = 150, lessonSeconds = 1800, durations))
        assertEquals(2, LessonRules.teachNow(8, remainingSeconds = 300, durations))
        assertEquals(1, LessonRules.teachNow(3, remainingSeconds = 0, durations))
        assertEquals(0, LessonRules.teachNow(0, remainingSeconds = 1000, durations))
    }
}
