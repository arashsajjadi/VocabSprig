package com.arashsajjadi.vocabsprig.learning

import com.arashsajjadi.vocabsprig.exercises.ExerciseType
import java.time.LocalDate
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Whether a numeric goal fits its date and daily time (section 07). A new word needs a delayed check at least
 * a week after it is introduced, so the last introductions happen seven days before the deadline.
 */
object Feasibility {
    /**
     * Study time one new word takes over a month, its check, lesson and reviews included, until the learner's
     * own pace is known. From the planner simulation (docs/planner-evaluation.md), not yet from learners.
     */
    const val SECONDS_PER_NEW_SENSE = 480
    private const val DELAY_DAYS = 7

    /** The learner needs this much history before their own pace replaces the estimate. */
    private const val PACE_WORDS = 30
    private const val PACE_DAYS = 7
    private val PACE_SECONDS = 150..1200

    /** Seconds of study per new word over a recent period, or null while there is too little history. */
    fun observedPace(studySeconds: Long, introduced: Int, studyDays: Int): Int? =
        if (introduced < PACE_WORDS || studyDays < PACE_DAYS) null else (studySeconds / introduced).toInt().coerceIn(PACE_SECONDS)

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

    /** [overdueReviews] already waiting take study time before anything new. */
    fun assess(
        goal: GoalSpec,
        remaining: Int,
        today: Long,
        secondsPerNew: Int = SECONDS_PER_NEW_SENSE,
        overdueReviews: Int = 0,
    ): Result {
        val daily = goal.minutesPerDay * 60
        val each = secondsPerNew.coerceAtLeast(1)
        val deadline = goal.deadlineDay
        if (goal.metric == GoalMetric.OPEN_PRACTICE || deadline == null || remaining <= 0) {
            return Result(null, 0, daily / each, true, emptyList())
        }
        val delay = if (goal.metric == GoalMetric.RETAINED) DELAY_DAYS else 0
        val start = maxOf(today, goal.startDay)
        val days = studyDays(start, deadline - delay, goal.daysMask, goal.away)
        val backlog = if (days == 0) 0 else overdueReviews * ExerciseType.DEFINITION_RECALL.seconds / days
        val possible = (daily - backlog).coerceAtLeast(0) / each
        val needed = if (days == 0) remaining else ceil(remaining.toDouble() / days).toInt()
        val feasible = days > 0 && needed <= possible
        if (feasible) return Result(days, needed, possible, true, emptyList())

        val reachable = days * possible
        val daysNeeded = if (possible == 0) null else ceil(remaining.toDouble() / possible).toInt()
        val options = buildList {
            if (reachable > 0) add(Option.SmallerTarget(floor(reachable / 10.0).toInt() * 10))
            daysNeeded?.let { add(Option.LaterDeadline(endOfStudyDays(start, it, goal.daysMask, goal.away) + delay)) }
            if (days > 0) add(Option.MoreMinutes(ceil((needed * each + backlog) / 60.0).toInt()))
            add(Option.OpenPractice)
        }.filterNot { it is Option.SmallerTarget && it.target == 0 }
        return Result(days, needed, possible, false, options)
    }

    /** Whether [day] is one of the chosen weekdays (bit 0 is Monday). */
    fun isStudyDay(day: Long, daysMask: Int): Boolean =
        daysMask and (1 shl (LocalDate.ofEpochDay(day).dayOfWeek.value - 1)) != 0

    /** Chosen weekdays from [from] to [to], without the days the learner will be [away]. */
    fun studyDays(from: Long, to: Long, daysMask: Int, away: LongRange = LongRange.EMPTY): Int =
        if (to < from) 0 else (from..to).count { isStudyDay(it, daysMask) && it !in away }

    private fun endOfStudyDays(from: Long, count: Int, daysMask: Int, away: LongRange): Long {
        if (daysMask and 0x7F == 0) return from + count
        var day = from - 1
        var left = count
        while (left > 0) {
            day += 1
            if (isStudyDay(day, daysMask) && day !in away) left -= 1
        }
        return day
    }
}
