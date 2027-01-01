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
 * How a lesson is sized around the [Planner]: whether there is time for new words, how many, and what one
 * costs. The session engine and the planner simulation share these decisions.
 */
object LessonRules {
    /** New words are added only when at least this much time is left after the due reviews. */
    const val MIN_BLOCK_SECONDS = 3 * 60
    /** A lesson aims to end within this; passages and writing join only while it does. */
    const val LESSON_SECONDS = 10 * 60
    /** Recognised or claimed words recalled at the start of one lesson. */
    const val VERIFICATIONS = 3
    private const val RETURN_GAP_DAYS = 3
    private const val STRONG_ACCURACY = 0.9
    private const val WEAK_ACCURACY = 0.6
    private const val WEAK_WORDS = 4

    /** What teaching one word takes within its lesson: a card, picking it out, and two recalls. */
    fun teachSeconds(durations: Durations): Int =
        durations.of(null) + 2 * durations.of(ExerciseType.WORD_CHOICE) + durations.of(ExerciseType.CLOZE)

    /**
     * New words for one lesson: five where time permits, seven for a learner who has been recalling nearly
     * everything, fewer after a break or repeated misses, and only as many as fit. [daysSinceLast] is null
     * before the first session, and [recentAccuracy] until enough answers measure it.
     */
    fun newWords(seconds: Int, durations: Durations, daysSinceLast: Long?, recentAccuracy: Double?): Int {
        val wanted = when {
            daysSinceLast != null && daysSinceLast > RETURN_GAP_DAYS -> Planner.MIN_NEW
            recentAccuracy != null && recentAccuracy < WEAK_ACCURACY -> WEAK_WORDS
            recentAccuracy != null && recentAccuracy >= STRONG_ACCURACY -> Planner.MAX_NEW
            else -> Planner.DEFAULT_NEW
        }
        return minOf(wanted, seconds.coerceAtLeast(0) / teachSeconds(durations))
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
}
