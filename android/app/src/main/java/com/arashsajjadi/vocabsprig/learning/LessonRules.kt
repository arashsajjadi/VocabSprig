package com.arashsajjadi.vocabsprig.learning

/**
 * How a lesson is put together around the [Planner]: whether to open a new block, how many words to check
 * and when to stop checking. The session engine and the planner simulation share these decisions.
 */
object LessonRules {
    /** A new block needs at least this much time after the due reviews. */
    const val MIN_BLOCK_SECONDS = 5 * 60
    const val MAX_PROBE_ROUNDS = 2
    private const val RETURN_GAP_DAYS = 3

    /**
     * Words to check for one block. A cold start begins with one five-word block, and so does the first day
     * back after a break. [daysSinceLast] is null before the first session.
     */
    fun newLimit(metric: GoalMetric, seconds: Int, daysSinceLast: Long?): Int {
        val byTime = (seconds / Feasibility.SECONDS_PER_NEW_SENSE).coerceIn(Planner.MIN_NEW, Planner.MAX_NEW)
        val returning = daysSinceLast != null && daysSinceLast > RETURN_GAP_DAYS
        return if (daysSinceLast == null || returning || metric == GoalMetric.OPEN_PRACTICE) Planner.MIN_NEW else byTime
    }

    /** A checked word the learner does not know yet, so it is taught. */
    fun isGap(state: SenseState): Boolean =
        state.instructedAtMs == null && (state.origin == Origin.NEW || state.origin == Origin.PREVIOUSLY_EXPOSED)

    /** After a round of checks: too few gaps to teach, and time for another round. */
    fun needsMoreChecks(gaps: Int, rounds: Int, spentSeconds: Int, budgetSeconds: Int): Boolean =
        gaps < Planner.MIN_NEW && rounds < MAX_PROBE_ROUNDS && spentSeconds < budgetSeconds / 2
}
