package com.arashsajjadi.vocabsprig.learning

import kotlinx.serialization.Serializable
import kotlin.random.Random

@Serializable
enum class AuditPool { RETAINED, KNOWN_BEFORE }

/** A word the weekly audit may ask about, with a prompt not seen before for each channel that has one. */
data class AuditCandidate(
    val senseId: String,
    val pool: AuditPool,
    val topic: String,
    val band: Int?,
    val prompts: Map<Channel, String>,
)

/** Kept with the audit session, so its results can be read against what they were sampled from. */
@Serializable
data class AuditRecord(
    val seed: Long,
    /** Eligible words per pool and channel before sampling, such as "RETAINED PRODUCTIVE". */
    val eligible: Map<String, Int>,
    val sampled: Int,
)

/**
 * The weekly audit (section 07): a short random check of words known before and words retained, apart from
 * the review queue, which favours difficult words. It never moves a review date.
 */
object Audit {
    const val INTERVAL_DAYS = 7
    const val SIZE = 12
    const val MIN_ELIGIBLE = 5

    /** Once per study week, counted from the last audit or from the first day of study. */
    fun isDue(today: Long, lastAuditDay: Long?, firstStudyDay: Long?): Boolean =
        firstStudyDay != null && today - (lastAuditDay ?: firstStudyDay) >= INTERVAL_DAYS

    /** Which group a word belongs to, or null when it cannot be audited. */
    fun pool(state: SenseState): AuditPool? = when {
        state.lifecycle == Lifecycle.RETAINED -> AuditPool.RETAINED
        state.origin == Origin.PREVIOUSLY_KNOWN && state.instructedAtMs == null && !state.missedSinceKnown ->
            AuditPool.KNOWN_BEFORE
        else -> null
    }

    fun eligible(candidates: List<AuditCandidate>): Map<String, Int> = candidates
        .flatMap { candidate -> candidate.prompts.keys.map { "${candidate.pool} $it" } }
        .groupingBy { it }.eachCount().toSortedMap()

    /**
     * A stratified random sample: each pool and channel takes a turn, and within one the topics and bands take
     * turns, so no group fills the audit. Each word is asked once. The same seed gives the same sample.
     */
    fun sample(candidates: List<AuditCandidate>, seed: Long, size: Int = SIZE): List<Pair<AuditCandidate, Channel>> {
        val random = Random(seed)
        val queues = AuditPool.entries.flatMap { pool -> Channel.entries.map { pool to it } }.associateWith { (pool, channel) ->
            ArrayDeque(spread(candidates.filter { it.pool == pool && channel in it.prompts }.sortedBy { it.senseId }.shuffled(random)))
        }
        val chosen = LinkedHashMap<String, Pair<AuditCandidate, Channel>>()
        while (chosen.size < size && queues.values.any { it.isNotEmpty() }) {
            for ((stratum, queue) in queues) {
                if (chosen.size == size) break
                var next = queue.removeFirstOrNull()
                while (next != null && next.senseId in chosen) next = queue.removeFirstOrNull()
                if (next != null) chosen[next.senseId] = next to stratum.second
            }
        }
        return chosen.values.toList()
    }

    /** One from each topic and band in turn. */
    private fun spread(members: List<AuditCandidate>): List<AuditCandidate> {
        val groups = members.groupBy { it.topic to it.band }.values.map { ArrayDeque(it) }
        return generateSequence { groups.mapNotNull { it.removeFirstOrNull() }.ifEmpty { null } }.flatten().toList()
    }
}
