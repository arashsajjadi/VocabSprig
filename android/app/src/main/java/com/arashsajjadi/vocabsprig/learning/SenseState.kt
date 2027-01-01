package com.arashsajjadi.vocabsprig.learning

import kotlinx.serialization.Serializable

/** What was true before teaching. It never changes after a lapse. */
@Serializable
enum class Origin { UNKNOWN, PREVIOUSLY_KNOWN, NEW, PREVIOUSLY_EXPOSED }

@Serializable
enum class Lifecycle { UNASSESSED, LEARNING, CONSOLIDATING, RETAINED, LAPSED, RELEARNING }

@Serializable
data class ChannelMemory(
    val stability: Double,
    val difficulty: Double,
    val lastReviewDay: Long,
    val lastReviewAtMs: Long,
    val intervalDays: Int,
    val dueDay: Long,
    val reps: Int,
    val lapses: Int,
    val lastEventId: String,
    val appliedOpportunities: Set<String> = emptySet(),
) {
    val memory: MemoryState get() = MemoryState(stability, difficulty)
}

@Serializable
data class SkillTally(val successes: Int = 0, val attempts: Int = 0, val lastAtMs: Long = 0)

/** Rebuildable evidence about one sense. Produced only by [SenseReducer]. */
@Serializable
data class SenseState(
    val senseId: String,
    val origin: Origin = Origin.UNKNOWN,
    val lifecycle: Lifecycle = Lifecycle.UNASSESSED,
    val instructedAtMs: Long? = null,
    val introducedDay: Long? = null,
    val exposedAtMs: Long? = null,
    val successDays: Set<Long> = emptySet(),
    val productiveSuccess: Boolean = false,
    val delayedFreshSuccess: Boolean = false,
    val acquiredAtMs: Long? = null,
    /** Current retention credit; cleared by a verified lapse. */
    val retainedAtMs: Long? = null,
    val firstRetainedAtMs: Long? = null,
    val lapsedAtMs: Long? = null,
    val lapsedDay: Long? = null,
    val lapsedChannel: Channel? = null,
    val lapseCount: Int = 0,
    val recoveredAtMs: Long? = null,
    val recentResults: List<Boolean> = emptyList(),
    val needsNewApproach: Boolean = false,
    val needsFreshCheck: Boolean = false,
    val blindCheckPending: Boolean = false,
    /**
     * Picked out among four words before any teaching: recognised, but not yet shown to be recalled. It is
     * checked by recall later and is neither mastered nor left out until then.
     */
    val recognisedAtMs: Long? = null,
    /** Recalled with the first letters shown before any teaching; recall without them is still to be checked. */
    val cuedRecallAtMs: Long? = null,
    /** A held-out audit missed a word known before teaching: it is taught like any gap, its origin unchanged. */
    val missedSinceKnown: Boolean = false,
    val seenStems: Set<String> = emptySet(),
    val memory: Map<Channel, ChannelMemory> = emptyMap(),
    val skills: Map<Skill, SkillTally> = emptyMap(),
    val saved: Boolean = false,
    val lastEventAtMs: Long = 0,
) {
    /** Words worth extra attention: repeated failure, a lapse, or two misses among the last five answers. */
    val isDifficult: Boolean
        get() = needsNewApproach || lifecycle == Lifecycle.LAPSED || lifecycle == Lifecycle.RELEARNING ||
            recentResults.takeLast(5).count { !it } >= 2

    /**
     * A word taught here, not known before, that has since met every retention condition and not lapsed. Whether
     * it was certainly new is a separate question, answered by [origin].
     */
    val isRetainedHere: Boolean get() = origin != Origin.PREVIOUSLY_KNOWN && lifecycle == Lifecycle.RETAINED

    /** Identifier two devices share while the same review is outstanding. */
    fun opportunityId(channel: Channel): String =
        "$senseId.${channel.name.lowercase()}.after.${memory[channel]?.lastEventId ?: "none"}"
}
