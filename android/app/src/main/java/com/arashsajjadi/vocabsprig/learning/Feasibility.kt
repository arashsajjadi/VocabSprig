package com.arashsajjadi.vocabsprig.learning

import java.time.LocalDate
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Whether a numeric goal fits its date and daily time (section 07). A new word needs a delayed check at least
 * a week after it is introduced, so the last introductions happen seven days before the deadline.
 */
object Feasibility {
    /** Probe, study, recognition, recall, use and verification, plus about three later reviews. */
    const val SECONDS_PER_NEW_SENSE = 200
    private const val DELAY_DAYS = 7

    sealed interface Option {
        data class SmallerTarget(val target: Int) : Option
        data class LaterDeadline(val deadlineDay: Long) : Option
        data class MoreMinutes(val minutesPerDay: Int) : Option
        data object OpenPractice : Option
    }

    data class Result(
        /** Study days in the window, respecting the chosen weekdays; null for open-ended goals. */
        val introductionDays: Int?,
        val newPerDayNeeded: Int,
        val newPerDayPossible: Int,
        val feasible: Boolean,
        val options: List<Option>,
    )

    fun assess(goal: GoalSpec, remaining: Int, today: Long, secondsPerNew: Int = SECONDS_PER_NEW_SENSE): Result {
        val possible = goal.minutesPerDay * 60 / secondsPerNew.coerceAtLeast(1)
        val deadline = goal.deadlineDay
        if (goal.metric == GoalMetric.OPEN_PRACTICE || deadline == null || remaining <= 0) {
            return Result(null, 0, possible, true, emptyList())
        }
        val delay = if (goal.metric == GoalMetric.RETAINED) DELAY_DAYS else 0
        val start = maxOf(today, goal.startDay)
        val days = studyDays(start, deadline - delay, goal.daysMask)
        val needed = if (days == 0) remaining else ceil(remaining.toDouble() / days).toInt()
        val feasible = days > 0 && needed <= possible
        if (feasible) return Result(days, needed, possible, true, emptyList())

        val reachable = days * possible
        val daysNeeded = if (possible == 0) null else ceil(remaining.toDouble() / possible).toInt()
        val options = buildList {
            if (reachable > 0) add(Option.SmallerTarget(floor(reachable / 10.0).toInt() * 10))
            daysNeeded?.let { add(Option.LaterDeadline(endOfStudyDays(start, it, goal.daysMask) + delay)) }
            if (days > 0) add(Option.MoreMinutes(ceil(needed * secondsPerNew / 60.0).toInt()))
            add(Option.OpenPractice)
        }.filterNot { it is Option.SmallerTarget && it.target == 0 }
        return Result(days, needed, possible, false, options)
    }

    /** Whether [day] is one of the chosen weekdays (bit 0 is Monday). */
    fun isStudyDay(day: Long, daysMask: Int): Boolean =
        daysMask and (1 shl (LocalDate.ofEpochDay(day).dayOfWeek.value - 1)) != 0

    fun studyDays(from: Long, to: Long, daysMask: Int): Int =
        if (to < from) 0 else (from..to).count { isStudyDay(it, daysMask) }

    private fun endOfStudyDays(from: Long, count: Int, daysMask: Int): Long {
        if (daysMask and 0x7F == 0) return from + count
        var day = from - 1
        var left = count
        while (left > 0) {
            day += 1
            if (isStudyDay(day, daysMask)) left -= 1
        }
        return day
    }
}
