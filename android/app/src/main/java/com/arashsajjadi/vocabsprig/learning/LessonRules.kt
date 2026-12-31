package com.arashsajjadi.vocabsprig.learning

import com.arashsajjadi.vocabsprig.exercises.ExerciseType

/**
 * How a lesson is put together around the [Planner]: whether to open a new block, how many words to check
 * and teach in the time there is, and when to stop checking. The session engine and the planner simulation
 * share these decisions.
 */
object LessonRules {
    /** A new block needs at least this much time after the due reviews. */
    const val MIN_BLOCK_SECONDS = 5 * 60
    const val MAX_PROBE_ROUNDS = 2
    private const val RETURN_GAP_DAYS = 3

    /** What teaching one word takes within its lesson: a card and three retrievals. */
    fun teachSeconds(durations: Durations): Int = Durations.STUDY_SECONDS +
        durations.of(ExerciseType.MEANING_IN_CONTEXT) + durations.of(ExerciseType.CLOZE) +
        durations.of(ExerciseType.DEFINITION_RECALL)

    /** What one new word takes, its check included. */
    fun newWordSeconds(durations: Durations): Int = durations.of(ExerciseType.DEFINITION_RECALL) + teachSeconds(durations)

    fun wordsThatFit(seconds: Int, each: Int): Int = seconds.coerceAtLeast(0) / each

    /**
     * Words to check for one block: five to ten where time permits, fewer or none when it does not. A cold
     * start begins with five, and so does the first day back after a break. [daysSinceLast] is null before
     * the first session.
     */
    fun newLimit(metric: GoalMetric, seconds: Int, daysSinceLast: Long?, durations: Durations): Int {
        val byTime = (seconds / Feasibility.SECONDS_PER_NEW_SENSE).coerceIn(Planner.MIN_NEW, Planner.MAX_NEW)
        val returning = daysSinceLast != null && daysSinceLast > RETURN_GAP_DAYS
        val wanted = if (daysSinceLast == null || returning || metric == GoalMetric.OPEN_PRACTICE) Planner.MIN_NEW else byTime
        return minOf(wanted, wordsThatFit(seconds, newWordSeconds(durations)))
    }

    /** A checked word the learner does not know yet, so it is taught. */
    fun isGap(state: SenseState): Boolean =
        state.instructedAtMs == null && (state.origin == Origin.NEW || state.origin == Origin.PREVIOUSLY_EXPOSED)

    /** Further words to check after a round that found too few gaps; zero when it is time to teach. */
    fun moreChecks(gaps: Int, rounds: Int, spentSeconds: Int, lessonSeconds: Int, durations: Durations): Int {
        if (gaps >= Planner.MIN_NEW || rounds >= MAX_PROBE_ROUNDS || spentSeconds >= lessonSeconds / 2) return 0
        val room = lessonSeconds - spentSeconds - gaps * teachSeconds(durations)
        return wordsThatFit(room, newWordSeconds(durations)).coerceAtMost(Planner.MIN_NEW)
    }

    /** How many of the gaps this lesson teaches; the rest wait for the next block. */
    fun teachNow(gaps: Int, remainingSeconds: Int, durations: Durations): Int =
        wordsThatFit(remainingSeconds, teachSeconds(durations)).coerceIn(1, Planner.MAX_NEW).coerceAtMost(gaps)
}
