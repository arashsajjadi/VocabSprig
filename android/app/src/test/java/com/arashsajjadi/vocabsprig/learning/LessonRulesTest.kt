package com.arashsajjadi.vocabsprig.learning

import org.junit.Assert.assertEquals
import org.junit.Test

class LessonRulesTest {
    private val durations = Durations()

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
