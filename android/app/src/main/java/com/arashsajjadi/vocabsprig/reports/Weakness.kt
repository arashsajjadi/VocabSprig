package com.arashsajjadi.vocabsprig.reports

/** The one topic with enough comparable first answers that is clearly behind the rest, or none. */
object Weakness {
    /** Fewer answers than this in a topic say nothing reliable about it. */
    const val MIN_CHECKS = 10

    /** A topic must trail the overall rate by at least this much to be called a gap. */
    private const val MARGIN = 0.05

    data class Gap(val topicId: String, val tally: Tally)

    /** Whether any topic has enough answers to be judged at all. */
    fun enough(checks: List<Check>, topicOf: Map<String, String>): Boolean =
        checks.groupingBy { topicOf[it.senseId] }.eachCount().any { it.key != null && it.value >= MIN_CHECKS }

    fun weakestTopic(checks: List<Check>, topicOf: Map<String, String>): Gap? {
        if (checks.isEmpty()) return null
        val overall = checks.count { it.correct }.toDouble() / checks.size
        return checks.groupBy { topicOf[it.senseId] }
            .mapNotNull { (topic, list) -> topic?.let { Gap(it, Tally.of(list)) } }
            .filter { gap ->
                val tally = gap.tally
                tally.total >= MIN_CHECKS && tally.correct < tally.total &&
                    tally.correct.toDouble() / tally.total <= overall - MARGIN
            }
            .minWithOrNull(
                compareBy<Gap> { it.tally.correct.toDouble() / it.tally.total }
                    .thenByDescending { it.tally.total }
                    .thenBy { it.topicId },
            )
    }
}
