package com.arashsajjadi.vocabsprig.reports

import com.arashsajjadi.vocabsprig.learning.Feasibility
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import kotlin.math.ceil
import kotlin.math.floor

enum class OutlookStatus { ON_TRACK, POSSIBLE, BEHIND }

sealed interface Outlook {
    /** Open practice, or a goal without a date. */
    data object NotApplicable : Outlook
    data object Reached : Outlook
    data object PastDeadline : Outlook
    data class TooEarly(val reason: String) : Outlook
    data class Projected(val status: OutlookStatus, val low: Int, val high: Int, val byDay: Long) : Outlook
}

/** Observed pace, taken from the learner's own history. */
data class PaceEvidence(
    val today: Long,
    val firstDay: Long?,
    val activeDays: Set<Long>,
    /** Study days of first answers. */
    val answerDays: List<Long>,
    /** Study days on which words counting toward the goal were introduced. */
    val introductionDays: List<Long>,
    /** New words introduced at least two weeks ago, and how many of them are retained now. */
    val matured: Int,
    val maturedRetained: Int,
    /** New words introduced but not retained yet. */
    val pipeline: Int,
    /** Eligible words that have not been introduced. */
    val remaining: Int,
    /** Study time on an average active day of the window, or zero when unknown. */
    val secondsPerDay: Int = 0,
)

/**
 * A range for the goal date from the learner's own pace, or "too early". Nothing is extrapolated before three
 * active days, and the result is never presented as more than a rough range.
 */
object Forecast {
    const val WINDOW_DAYS = 28
    const val MIN_ACTIVE_DAYS = 3
    const val MIN_ANSWERS = 20
    const val MIN_INTRODUCTIONS = 5
    const val MIN_MATURED = 10
    const val MATURE_AFTER_DAYS = 14

    /** A new word needs a week before its delayed check, so later introductions cannot count in time. */
    private const val DELAY_DAYS = 7
    private const val PACE_SPREAD = 0.25
    private const val YIELD_SPREAD = 0.15

    fun outlook(goal: GoalSpec, done: Int, target: Int, evidence: PaceEvidence): Outlook {
        val deadline = goal.deadlineDay
        if (deadline == null || goal.metric == GoalMetric.OPEN_PRACTICE || target <= 0) return Outlook.NotApplicable
        if (done >= target) return Outlook.Reached
        val today = evidence.today
        if (today > deadline) return Outlook.PastDeadline

        val from = today - WINDOW_DAYS + 1
        val active = evidence.activeDays.count { it in from..today }
        if (active < MIN_ACTIVE_DAYS) return Outlook.TooEarly("Forecasts start after $MIN_ACTIVE_DAYS active days.")
        if (evidence.answerDays.count { it in from..today } < MIN_ANSWERS) {
            return Outlook.TooEarly("Forecasts start after $MIN_ANSWERS answered questions.")
        }
        val introduced = evidence.introductionDays.count { it in from..today }
        if (introduced < MIN_INTRODUCTIONS) {
            return Outlook.TooEarly("Forecasts start once $MIN_INTRODUCTIONS new words have been introduced.")
        }
        val retaining = goal.metric == GoalMetric.RETAINED
        if (retaining && evidence.matured < MIN_MATURED) {
            return Outlook.TooEarly(
                "Forecasts of retained words need $MIN_MATURED words introduced at least two weeks ago.",
            )
        }

        val observedFrom = maxOf(from, evidence.firstDay ?: from)
        val planned = Feasibility.studyDays(observedFrom, today, goal.daysMask, goal.away)
        val share = if (planned == 0) 1.0 else (active.toDouble() / planned).coerceAtMost(1.0)
        val cutoff = if (retaining) deadline - DELAY_DAYS else deadline
        val futureDays = Feasibility.studyDays(today + 1, cutoff, goal.daysMask, goal.away)
        var perDay = introduced.toDouble() / active
        // In the first month the reviews of earlier words do not yet take their share of each day, so the early
        // rate of new words is capped at what that time affords once reviews are counted.
        val early = evidence.firstDay != null && today - evidence.firstDay < WINDOW_DAYS
        if (early && evidence.secondsPerDay > 0) {
            perDay = minOf(perDay, evidence.secondsPerDay.toDouble() / Feasibility.SECONDS_PER_NEW_SENSE)
        }
        val newWords = perDay * futureDays * share
        val low = minOf(floor(newWords * (1 - PACE_SPREAD)).toInt(), evidence.remaining)
        val high = minOf(ceil(newWords * (1 + PACE_SPREAD)).toInt(), evidence.remaining)

        val (projectedLow, projectedHigh) = if (retaining) {
            val lasted = evidence.maturedRetained.toDouble() / evidence.matured
            val lowRate = (lasted - YIELD_SPREAD).coerceAtLeast(0.0)
            val highRate = (lasted + YIELD_SPREAD).coerceAtMost(1.0)
            done + floor((evidence.pipeline + low) * lowRate).toInt() to
                done + ceil((evidence.pipeline + high) * highRate).toInt()
        } else {
            done + low to done + high
        }
        val status = when {
            projectedLow >= target -> OutlookStatus.ON_TRACK
            projectedHigh < target -> OutlookStatus.BEHIND
            else -> OutlookStatus.POSSIBLE
        }
        return Outlook.Projected(status, projectedLow, projectedHigh, deadline)
    }
}
