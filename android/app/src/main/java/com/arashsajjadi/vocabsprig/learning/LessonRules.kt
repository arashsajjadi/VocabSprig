package com.arashsajjadi.vocabsprig.learning

import com.arashsajjadi.vocabsprig.exercises.ExerciseType

/** An unaided first recall of a word, used to judge how well its topic is known. */
data class TopicAnswer(
    val senseId: String,
    val topic: String,
    val correct: Boolean,
    val atMs: Long,
    val channel: Channel? = null,
    val band: Int? = null,
)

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
    /** Time per word that a lesson of ten asks for; with less, blocks are smaller. */
    private const val BLOCK_PACE_SECONDS = 200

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
        val byTime = (seconds / BLOCK_PACE_SECONDS).coerceIn(Planner.MIN_NEW, Planner.MAX_NEW)
        val returning = daysSinceLast != null && daysSinceLast > RETURN_GAP_DAYS
        val wanted = if (daysSinceLast == null || returning || metric == GoalMetric.OPEN_PRACTICE) Planner.MIN_NEW else byTime
        return minOf(wanted, wordsThatFit(seconds, newWordSeconds(durations)))
    }

    /**
     * Whether an answer measures what the learner knows: an unaided, scored first recall in a check or a
     * review, not practice, a choice between options or a word taught a moment ago.
     */
    fun measuresKnowledge(channel: Channel?, purpose: Purpose, result: AnswerResult, independent: Boolean, attemptIndex: Int): Boolean =
        channel == Channel.PRODUCTIVE && result.isScored && independent && attemptIndex == 1 &&
            (purpose == Purpose.DIAGNOSTIC || purpose == Purpose.SCHEDULED_REVIEW || purpose == Purpose.DELAYED_CHECK)

    /** Per topic, each word's latest answer of each day (repeats within a day add no weight) and the words taught. */
    fun topicStats(answers: List<TopicAnswer>, taughtTopics: List<String>): Map<String, TopicStat> {
        val counted = answers.sortedBy { it.atMs }
            .associateBy { Triple(it.senseId, it.channel, it.atMs / 86_400_000) }.values
        // Recall of rare words must not make a topic look weak next to recognition of common ones, so each answer
        // is compared with all answers of its channel and difficulty tier.
        val usual = counted.groupBy { it.channel to it.band }.mapValues { (_, same) -> share(same) }
        val overall = share(counted)
        val latest = counted.groupBy { it.topic }
        val taught = taughtTopics.groupingBy { it }.eachCount()
        return (latest.keys + taught.keys).associateWith { topic ->
            val mine = latest[topic].orEmpty()
            val against = mine.map { (if (it.correct) 1.0 else 0.0) - usual.getValue(it.channel to it.band) }
            TopicStat(
                attempts = mine.size, correct = mine.count { it.correct }, introduced = taught[topic] ?: 0,
                comparable = if (mine.isEmpty()) null else overall + against.average(),
            )
        }
    }

    private fun share(answers: Collection<TopicAnswer>): Double =
        if (answers.isEmpty()) 0.0 else answers.count { it.correct }.toDouble() / answers.size

    /** A checked word the learner does not know yet, so it is taught. */
    fun isGap(state: SenseState): Boolean = state.instructedAtMs == null &&
        (state.origin == Origin.NEW || state.origin == Origin.PREVIOUSLY_EXPOSED || state.missedSinceKnown)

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
