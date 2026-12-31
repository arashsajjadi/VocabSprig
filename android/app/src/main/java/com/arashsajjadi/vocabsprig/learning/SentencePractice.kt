package com.arashsajjadi.vocabsprig.learning

/** Picks words for the learner's own sentences: studied and understood, so they can now be used. */
object SentencePractice {
    /** A word practised in a sentence waits this long before it is offered again. */
    const val REST_MS = 3L * 24 * 60 * 60 * 1000

    /** Understood at least once since it was studied, and not forgotten since. */
    fun ready(state: SenseState): Boolean =
        state.lifecycle != Lifecycle.LAPSED && state.lifecycle != Lifecycle.RELEARNING &&
            (state.instructedAtMs != null || state.origin == Origin.PREVIOUSLY_KNOWN) &&
            (state.successDays.isNotEmpty() || state.memory.values.any { it.reps > 0 })

    /**
     * Candidates, best first: words misused before, then words the learner can already recall (the next step
     * is using them), then the others; within each, the ones practised longest ago.
     */
    fun order(states: Collection<SenseState>, practisedAt: Map<String, Long>, nowMs: Long): List<String> =
        states.asSequence()
            .filter(::ready)
            .filter { state -> practisedAt[state.senseId]?.let { nowMs - it >= REST_MS } != false }
            .sortedWith(
                compareBy<SenseState> { need(it) }
                    .thenBy { practisedAt[it.senseId] ?: 0L }
                    .thenByDescending { it.memory.values.maxOfOrNull { memory -> memory.stability } ?: 0.0 }
                    .thenBy { it.senseId },
            )
            .map { it.senseId }
            .toList()

    private fun need(state: SenseState): Int {
        val usage = state.skills[Skill.USAGE]
        return when {
            usage != null && usage.successes * 2 < usage.attempts -> 0
            state.productiveSuccess -> 1
            else -> 2
        }
    }
}
