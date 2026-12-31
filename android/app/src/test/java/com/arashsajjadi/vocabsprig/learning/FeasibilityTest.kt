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
        assertTrue(result.options.any { it is Feasibility.Option.SmallerTarget && it.target == 410 })
        assertTrue(result.options.any { it is Feasibility.Option.MoreMinutes && it.minutesPerDay > 150 })
        assertTrue(result.options.any { it is Feasibility.Option.LaterDeadline })
        assertEquals(Feasibility.Option.OpenPractice, result.options.last())
    }

    @Test
    fun aModestGoalFitsAndWeekdaysReduceTheAvailableDays() {
        assertTrue(Feasibility.assess(goal(target = 200), 200, day1).feasible)
        val weekdays = Feasibility.assess(goal(target = 200, mask = 0b0011111), 200, day1)
        assertEquals(17, weekdays.introductionDays)
    }

    @Test
    fun aMissedWeekRaisesTheDailyNeedInsteadOfPretendingNothingHappened() {
        val start = Feasibility.assess(goal(target = 300), 300, day1)
        val later = Feasibility.assess(goal(target = 300), 300, day1 + 7)
        assertEquals(14, start.newPerDayNeeded)
        assertEquals(19, later.newPerDayNeeded)
        assertFalse(later.feasible)
    }

    @Test
    fun openPracticeHasNoDeadlinePressure() {
        val open = goal().copy(metric = GoalMetric.OPEN_PRACTICE, target = 0, deadlineDay = null)
        val result = Feasibility.assess(open, 0, day1)
        assertTrue(result.feasible)
        assertEquals(18, result.newPerDayPossible)
    }
}
