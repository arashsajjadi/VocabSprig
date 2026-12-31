package com.arashsajjadi.vocabsprig.learning

import java.time.ZoneId

/**
 * Progress toward a goal, the same on every screen: new words gained since it started, within [words] when the
 * goal is limited to a collection. Coverage counts every word of the collection ever taught.
 */
object GoalCount {
    fun done(states: Collection<SenseState>, goal: GoalSpec, zone: ZoneId, words: Set<String>?): Int {
        val start = StudyDay.startMillis(goal.startDay, zone)
        val inScope = states.filter { words == null || it.senseId in words }
        return when (goal.metric) {
            GoalMetric.RETAINED -> inScope.count { it.isNewlyRetained && (it.firstRetainedAtMs ?: Long.MIN_VALUE) >= start }
            GoalMetric.INTRODUCED -> inScope.count { (it.instructedAtMs ?: Long.MIN_VALUE) >= start }
            GoalMetric.COLLECTION_COVERAGE -> inScope.count { it.instructedAtMs != null }
            GoalMetric.OPEN_PRACTICE -> 0
        }
    }
}
