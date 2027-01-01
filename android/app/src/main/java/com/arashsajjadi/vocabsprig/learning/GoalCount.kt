package com.arashsajjadi.vocabsprig.learning

import java.time.ZoneId

/**
 * Progress toward a goal, the same on every screen: words gained since it started, within [words] when the
 * goal is limited to a collection. Coverage counts every word of the collection ever taught.
 */
object GoalCount {
    fun done(states: Collection<SenseState>, goal: GoalSpec, zone: ZoneId, words: Set<String>?): Int {
        val start = StudyDay.startMillis(goal.startDay, zone)
        val inScope = states.filter { words == null || it.senseId in words }
        return when (goal.metric) {
            GoalMetric.RETAINED -> inScope.count { it.isRetainedHere && (it.firstRetainedAtMs ?: Long.MIN_VALUE) >= start }
            GoalMetric.INTRODUCED -> inScope.count { (it.instructedAtMs ?: Long.MIN_VALUE) >= start }
            GoalMetric.COLLECTION_COVERAGE -> inScope.count { it.instructedAtMs != null }
            GoalMetric.OPEN_PRACTICE -> 0
        }
    }

    /**
     * Words still to be introduced to reach the goal. A word already taught and on its way to being retained is
     * not introduced again; one recalled before teaching never counts.
     */
    fun toIntroduce(states: Collection<SenseState>, goal: GoalSpec, zone: ZoneId, words: Set<String>?, target: Int): Int {
        val done = done(states, goal, zone, words)
        if (goal.metric != GoalMetric.RETAINED) return (target - done).coerceAtLeast(0)
        val start = StudyDay.startMillis(goal.startDay, zone)
        val taught = states.count {
            (words == null || it.senseId in words) && it.origin != Origin.PREVIOUSLY_KNOWN &&
                (it.instructedAtMs ?: Long.MIN_VALUE) >= start
        }
        return (target - maxOf(done, taught)).coerceAtLeast(0)
    }
}
