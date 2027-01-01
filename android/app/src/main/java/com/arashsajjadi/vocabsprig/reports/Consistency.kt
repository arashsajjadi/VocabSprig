package com.arashsajjadi.vocabsprig.reports

import com.arashsajjadi.vocabsprig.learning.Feasibility

/** How one day of the planned week looks. A missed day is shown plainly, never as a penalty. */
enum class DayState { DONE, REST, AHEAD, MISSED, BEFORE_START }

/**
 * Which days count (section 14.3) and how steady the planned days have been. Days come from answers in the
 * event log, so a date studied on two devices counts once and nothing can be filled in afterwards.
 */
object Consistency {
    private const val BLOCK_GAP_MS = 30L * 60 * 1000
    const val BLOCK_ITEMS = 5

    /**
     * A day counts when the review plan due that morning was finished, or one sitting held at least five
     * different first attempts, or a shorter assigned session was completed on this device.
     */
    fun qualifyingDays(history: History, completedSessionDays: Set<Long> = emptySet()): Set<Long> {
        val byDay = history.tries.groupBy { it.day }
        return byDay.filter { (day, tries) ->
            val plan = history.plans[day].orEmpty()
            val tried = tries.mapNotNullTo(mutableSetOf()) { it.senseId }
            (plan.isNotEmpty() && tried.containsAll(plan)) || hasBlock(tries) || day in completedSessionDays
        }.keys.toSet()
    }

    private fun hasBlock(tries: List<Try>): Boolean {
        var block = mutableSetOf<String>()
        var last: Long? = null
        for (attempt in tries.sortedBy { it.atMs }) {
            if (last != null && attempt.atMs - last > BLOCK_GAP_MS) block = mutableSetOf()
            last = attempt.atMs
            block += attempt.itemKey
            if (block.size >= BLOCK_ITEMS) return true
        }
        return false
    }

    private fun planned(day: Long, daysMask: Int, away: LongRange) = Feasibility.isStudyDay(day, daysMask) && day !in away

    fun week(
        today: Long,
        daysMask: Int,
        qualified: Set<Long>,
        firstDay: Long?,
        away: LongRange = LongRange.EMPTY,
    ): List<Pair<Long, DayState>> {
        val monday = Weeks.mondayOf(today)
        return (monday until monday + 7).map { day ->
            day to when {
                day in qualified -> DayState.DONE
                !planned(day, daysMask, away) -> DayState.REST
                day >= today -> DayState.AHEAD
                firstDay == null || day < firstDay -> DayState.BEFORE_START
                else -> DayState.MISSED
            }
        }
    }

    /**
     * Planned days completed in a row. Rest days are ignored and a single missed planned day is forgiven;
     * two missed planned days in a row start a new run. Today is not missed until it is over.
     */
    fun currentRun(
        today: Long,
        daysMask: Int,
        qualified: Set<Long>,
        firstDay: Long?,
        away: LongRange = LongRange.EMPTY,
    ): Int {
        val start = firstDay ?: return 0
        var day = if (today in qualified) today else today - 1
        var run = 0
        var missed = 0
        while (day >= start) {
            if (planned(day, daysMask, away)) {
                if (day in qualified) {
                    run++
                    missed = 0
                } else if (++missed >= 2) {
                    break
                }
            }
            day--
        }
        return run
    }

    /** The best run ever reached, so a later break never erases it. */
    fun longestRun(
        today: Long,
        daysMask: Int,
        qualified: Set<Long>,
        firstDay: Long?,
        away: LongRange = LongRange.EMPTY,
    ): Int {
        val start = firstDay ?: return 0
        var best = 0
        var run = 0
        var missed = 0
        for (day in start..today) {
            if (!planned(day, daysMask, away)) continue
            if (day in qualified) {
                run++
                missed = 0
                best = maxOf(best, run)
            } else if (day != today && ++missed >= 2) {
                run = 0
            }
        }
        return best
    }

    /** Planned days missed since the last counted day, when that is at least two. */
    fun missedSinceLast(today: Long, daysMask: Int, qualified: Set<Long>, away: LongRange = LongRange.EMPTY): Int {
        val last = qualified.filter { it <= today }.maxOrNull() ?: return 0
        val missed = Feasibility.studyDays(last + 1, today - 1, daysMask, away)
        return if (missed >= 2) missed else 0
    }
}
