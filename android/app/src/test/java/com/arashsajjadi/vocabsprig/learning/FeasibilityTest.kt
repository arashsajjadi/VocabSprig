package com.arashsajjadi.vocabsprig.learning

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class FeasibilityTest {
    private val day1 = LocalDate.of(2027, 1, 4).toEpochDay() // A Monday.

    private fun goal(target: Int = 1200, days: Long = 30, minutes: Int = 60, mask: Int = 0b1111111) = GoalSpec(
        goalId = "g", revision = 1, profileId = "celpip-general", metric = GoalMetric.RETAINED, target = target,
        minutesPerDay = minutes, daysMask = mask, startDay = day1, deadlineDay = day1 + days - 1,
    )

    @Test
    fun aThirtyDayGoalStopsIntroducingOnDayTwentyThree() {
        val result = Feasibility.assess(goal(), remaining = 1200, today = day1)
        assertEquals(23, result.introductionDays)
        assertEquals(53, result.newPerDayNeeded)
        assertFalse(result.feasible)
        assertTrue(result.options.any { it is Feasibility.Option.SmallerTarget && it.target == 160 })
        assertTrue(result.options.any { it is Feasibility.Option.MoreMinutes && it.minutesPerDay > 300 })
        assertTrue(result.options.any { it is Feasibility.Option.LaterDeadline })
        assertEquals(Feasibility.Option.OpenPractice, result.options.last())
    }

    @Test
    fun aModestGoalFitsAndWeekdaysReduceTheAvailableDays() {
        assertTrue(Feasibility.assess(goal(target = 150), 150, day1).feasible)
        val weekdays = Feasibility.assess(goal(target = 150, mask = 0b0011111), 150, day1)
        assertEquals(17, weekdays.introductionDays)
    }

    @Test
    fun aPlannedAbsenceIsLeftOutOfTheRemainingDays() {
        val away = goal(target = 150).copy(awayFromDay = day1 + 7, awayToDay = day1 + 13)
        val result = Feasibility.assess(away, 150, day1)
        assertEquals(16, result.introductionDays)
        assertEquals(10, result.newPerDayNeeded)
        val later = result.options.filterIsInstance<Feasibility.Option.LaterDeadline>().single()
        // 22 study days at 7 a day, plus the week away, plus the week before the last check.
        assertEquals(day1 + 21 + 7 + 7, later.deadlineDay)
        assertFalse(away.studiesOn(day1 + 7))
        assertTrue(away.studiesOn(day1 + 14))
    }

    @Test
    fun aMissedWeekRaisesTheDailyNeedInsteadOfPretendingNothingHappened() {
        val start = Feasibility.assess(goal(target = 150), 150, day1)
        val later = Feasibility.assess(goal(target = 150), 150, day1 + 7)
        assertEquals(7, start.newPerDayNeeded)
        assertEquals(10, later.newPerDayNeeded)
        assertFalse(later.feasible)
    }

    @Test
    fun overdueReviewsTakeTimeFromNewWords() {
        val clear = Feasibility.assess(goal(target = 150), 150, day1)
        val behind = Feasibility.assess(goal(target = 150), 150, day1, overdueReviews = 920)
        assertEquals(7, clear.newPerDayPossible)
        assertEquals(5, behind.newPerDayPossible)
        assertFalse(behind.feasible)
        val minutes = behind.options.filterIsInstance<Feasibility.Option.MoreMinutes>().single()
        assertEquals(73, minutes.minutesPerDay)
    }

    @Test
    fun openPracticeHasNoDeadlinePressure() {
        val open = goal().copy(metric = GoalMetric.OPEN_PRACTICE, target = 0, deadlineDay = null)
        val result = Feasibility.assess(open, 0, day1)
        assertTrue(result.feasible)
        assertEquals(7, result.newPerDayPossible)
    }

    @Test
    fun theLearnersOwnPaceReplacesTheEstimateOnceThereIsEnoughHistory() {
        assertEquals(null, Feasibility.observedPace(studySeconds = 9_000, introduced = 29, studyDays = 10))
        assertEquals(null, Feasibility.observedPace(studySeconds = 20_000, introduced = 40, studyDays = 6))
        assertEquals(300, Feasibility.observedPace(studySeconds = 12_000, introduced = 40, studyDays = 10))
        assertEquals(150, Feasibility.observedPace(studySeconds = 1_000, introduced = 40, studyDays = 10))
        assertTrue(Feasibility.assess(goal(target = 250), 250, day1, secondsPerNew = 300).feasible)
    }
}
