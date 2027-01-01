package com.arashsajjadi.vocabsprig.learning

/**
 * The only place learner evidence changes. The same function applies a live answer and replays a merged
 * history, so two devices with the same events reach the same state.
 *
 * Rules (master specification section 08):
 * - Only an unaided first response outside practice counts.
 * - A baseline check before instruction decides origin. Picking a word out of four is provisional recognition:
 *   only a later recall shows it was known before, and a miss then is not proof it was new.
 * - Retained needs three successful days, one productive recall, and a fresh item at least 168 hours
 *   after first instruction.
 * - A later verified failure removes current credit until the failed channel is revalidated.
 */
object SenseReducer {
    const val DELAY_MS: Long = 168L * 60 * 60 * 1000
    private const val EXPOSURE_DEFERRAL_MS: Long = 24L * 60 * 60 * 1000
    private const val SUCCESS_DAYS_REQUIRED = 3
    private const val FAILURE_WINDOW = 5
    private const val FAILURE_FLAG = 3

    private val schedulingPurposes = setOf(Purpose.LEARNING, Purpose.SCHEDULED_REVIEW, Purpose.DELAYED_CHECK)

    fun apply(
        state: SenseState,
        event: LearningEvent,
        fsrs: Fsrs6,
        invalidated: Set<QuestionKey> = emptySet(),
        untrusted: Set<String> = emptySet(),
        zone: String? = null,
    ): SenseState {
        val next = when (event) {
            is AnswerRecorded ->
                when {
                    QuestionKey(event.questionId, event.questionRevision) in invalidated -> state
                    // The device clock cannot be trusted: keep the stem as seen, defer all evidence.
                    event.eventId in untrusted ->
                        state.copy(seenStems = state.seenStems + (event.stemId ?: event.questionId))
                    else -> applyAnswer(state, event, fsrs, zone ?: event.studyZone)
                }
            is SenseIntroduced -> applyInstruction(state, event, zone ?: event.studyZone)
            is SenseExposed -> state.copy(exposedAtMs = event.occurredAtUtcMs)
            is KnowledgeClaimed -> state.copy(blindCheckPending = true)
            is SenseSaved -> state.copy(saved = event.saved)
            else -> state
        }
        return if (next === state) state else next.copy(lastEventAtMs = maxOf(state.lastEventAtMs, event.occurredAtUtcMs))
    }

    private fun applyInstruction(state: SenseState, event: SenseIntroduced, zone: String): SenseState {
        if (state.instructedAtMs != null) {
            // Showing the lesson again after a lapse is corrective learning.
            return if (state.lifecycle == Lifecycle.LAPSED) state.copy(lifecycle = Lifecycle.RELEARNING) else state
        }
        return state.copy(
            origin = if (state.origin == Origin.UNKNOWN) Origin.PREVIOUSLY_EXPOSED else state.origin,
            lifecycle = Lifecycle.LEARNING,
            instructedAtMs = event.occurredAtUtcMs,
            introducedDay = StudyDay.of(event.occurredAtUtcMs, zone),
            blindCheckPending = false,
        )
    }

    private fun applyAnswer(state: SenseState, event: AnswerRecorded, fsrs: Fsrs6, zone: String): SenseState {
        val stem = event.stemId ?: event.questionId
        val freshStem = stem !in state.seenStems
        var next = state.copy(seenStems = state.seenStems + stem)

        val hintedMiss = event.isHintedFailure && event.rating == Rating.Again
        if (!event.countsAsEvidence && !hintedMiss) {
            val relearning = event.purpose == Purpose.PRACTICE && state.lifecycle == Lifecycle.LAPSED
            if (relearning) next = next.copy(lifecycle = Lifecycle.RELEARNING)
            // Unaided practice says something about that skill only: never mastery, never scheduling.
            val unaided = event.independent && !event.hintUsed && event.attemptIndex == 1 && event.result.isScored
            return if (unaided) next.tallied(event) else next
        }

        val correct = event.result == AnswerResult.CORRECT
        val channel = event.channel

        // A second device answering the same outstanding opportunity is supplemental practice.
        if (channel != null && event.opportunityId != null &&
            event.opportunityId in (next.memory[channel]?.appliedOpportunities ?: emptySet())
        ) {
            return if (correct) next else next.copy(needsFreshCheck = true)
        }

        next = next.tallied(event)
        if (channel == null) return next // Cued tasks such as ordering give skill evidence only.

        if (next.instructedAtMs == null) return applyBaseline(next, event, channel, correct)

        val day = StudyDay.of(event.evidenceAtMs, zone)
        if (event.purpose in schedulingPurposes && event.rating != null) {
            next = schedule(next, event, channel, day, fsrs)
        }
        next = next.copy(
            recentResults = (next.recentResults + correct).takeLast(FAILURE_WINDOW),
            needsFreshCheck = false,
        )
        next = next.copy(needsNewApproach = next.recentResults.count { !it } >= FAILURE_FLAG)

        return if (correct) applySuccess(next, event, channel, day, freshStem) else applyFailure(next, event, channel, day)
    }

    private fun SenseState.tallied(event: AnswerRecorded): SenseState {
        val skill = event.skill ?: return this
        val tally = skills[skill] ?: SkillTally()
        val correct = event.result == AnswerResult.CORRECT
        return copy(
            skills = skills + (skill to SkillTally(
                successes = tally.successes + if (correct) 1 else 0,
                attempts = tally.attempts + 1,
                lastAtMs = event.evidenceAtMs,
            )),
        )
    }

    /** Evidence from before instruction only decides what the learner already knew. */
    private fun applyBaseline(state: SenseState, event: AnswerRecorded, channel: Channel, correct: Boolean): SenseState {
        if (event.purpose == Purpose.AUDIT && !correct && state.origin == Origin.PREVIOUSLY_KNOWN) {
            return state.copy(missedSinceKnown = true)
        }
        val exposed = state.exposedAtMs
        // Seeing it after answering doesn't undo the answer.
        if (exposed != null && event.evidenceAtMs - exposed in 0 until EXPOSURE_DEFERRAL_MS) return state
        // A claim confirmed blind before any teaching outweighs an earlier miss; it can only lower the count of new words.
        val confirmedClaim = state.blindCheckPending && state.origin == Origin.NEW
        // The first letters carry part of the answer, so this settles nothing: the word is asked again without them.
        if (correct && event.cued == true && (state.origin == Origin.UNKNOWN || confirmedClaim)) {
            return state.copy(cuedRecallAtMs = event.evidenceAtMs)
        }
        val recognised = state.recognisedAtMs != null
        val origin = when {
            // Recognised but not recalled: partly known, so neither new nor known.
            !correct && channel == Channel.PRODUCTIVE && state.origin == Origin.UNKNOWN && recognised ->
                Origin.PREVIOUSLY_EXPOSED
            !correct && state.origin == Origin.UNKNOWN -> Origin.NEW
            correct && channel == Channel.PRODUCTIVE && (state.origin == Origin.UNKNOWN || confirmedClaim) ->
                Origin.PREVIOUSLY_KNOWN
            else -> state.origin
        }
        val resolved = channel == Channel.PRODUCTIVE || !correct
        return state.copy(
            origin = origin,
            blindCheckPending = state.blindCheckPending && !resolved,
            recognisedAtMs = if (correct && channel == Channel.RECEPTIVE && state.origin == Origin.UNKNOWN) {
                event.evidenceAtMs
            } else {
                state.recognisedAtMs
            },
        )
    }

    private fun schedule(
        state: SenseState,
        event: AnswerRecorded,
        channel: Channel,
        day: Long,
        fsrs: Fsrs6,
    ): SenseState {
        val rating = event.rating ?: return state
        // Unknown scheduler configurations come from a newer version; do not guess their settings.
        val retention = SchedulerConfig.retentionOf(event.schedulerConfig) ?: return state
        val previous = state.memory[channel]
        val elapsed = previous?.let { (day - it.lastReviewDay).coerceAtLeast(0).toInt() } ?: 0
        val updated = fsrs.next(previous?.memory, rating, elapsed)
        val interval = fsrs.intervalDays(updated.stability, retention)
        val opportunities = (previous?.appliedOpportunities ?: emptySet()) + listOfNotNull(event.opportunityId)
        val memory = ChannelMemory(
            stability = updated.stability,
            difficulty = updated.difficulty,
            lastReviewDay = maxOf(day, previous?.lastReviewDay ?: day),
            lastReviewAtMs = event.evidenceAtMs,
            intervalDays = interval,
            dueDay = maxOf(day, previous?.lastReviewDay ?: day) + interval,
            reps = (previous?.reps ?: 0) + 1,
            lapses = (previous?.lapses ?: 0) + if (rating == Rating.Again && previous != null) 1 else 0,
            lastEventId = event.eventId,
            appliedOpportunities = opportunities,
        )
        return state.copy(memory = state.memory + (channel to memory))
    }

    private fun applySuccess(
        state: SenseState,
        event: AnswerRecorded,
        channel: Channel,
        day: Long,
        freshStem: Boolean,
    ): SenseState {
        val instructedAt = state.instructedAtMs ?: return state
        val exposed = state.exposedAtMs
        val justSeen = exposed != null && event.evidenceAtMs - exposed in 0 until EXPOSURE_DEFERRAL_MS
        var next = state.copy(
            successDays = state.successDays + day,
            productiveSuccess = state.productiveSuccess || channel == Channel.PRODUCTIVE,
            // The week-later check must be recalled; picking it from options is not enough.
            delayedFreshSuccess = state.delayedFreshSuccess ||
                (channel == Channel.PRODUCTIVE && freshStem && !justSeen && event.evidenceAtMs - instructedAt >= DELAY_MS),
            acquiredAtMs = state.acquiredAtMs ?: event.evidenceAtMs,
        )
        if (next.lifecycle == Lifecycle.LEARNING) next = next.copy(lifecycle = Lifecycle.CONSOLIDATING)

        val lapsed = next.lifecycle == Lifecycle.LAPSED || next.lifecycle == Lifecycle.RELEARNING
        if (lapsed) {
            val lapsedDay = next.lapsedDay ?: day
            if (channel != next.lapsedChannel || day <= lapsedDay) return next
            next = next.copy(
                lifecycle = Lifecycle.CONSOLIDATING,
                lapsedAtMs = null,
                lapsedDay = null,
                lapsedChannel = null,
                recoveredAtMs = event.evidenceAtMs,
            )
        }
        return promote(next, event.evidenceAtMs)
    }

    private fun promote(state: SenseState, atMs: Long): SenseState {
        val qualifies = state.successDays.size >= SUCCESS_DAYS_REQUIRED &&
            state.productiveSuccess && state.delayedFreshSuccess && state.lapsedAtMs == null
        if (!qualifies || state.lifecycle == Lifecycle.RETAINED) return state
        return state.copy(
            lifecycle = Lifecycle.RETAINED,
            retainedAtMs = atMs,
            firstRetainedAtMs = state.firstRetainedAtMs ?: atMs,
        )
    }

    private fun applyFailure(
        state: SenseState,
        event: AnswerRecorded,
        channel: Channel,
        day: Long,
    ): SenseState {
        // A miss while first learning is ordinary practice toward acquisition, not a lapse.
        val verified = event.purpose != Purpose.LEARNING && state.acquiredAtMs != null
        if (!verified) return state
        if (state.lapsedAtMs != null) {
            // Already lapsed: revalidation must now follow the newest failure, but it is the same lapse.
            return state.copy(lifecycle = Lifecycle.LAPSED, lapsedDay = day, lapsedChannel = channel)
        }
        return state.copy(
            lifecycle = Lifecycle.LAPSED,
            retainedAtMs = null,
            lapsedAtMs = event.evidenceAtMs,
            lapsedDay = day,
            lapsedChannel = channel,
            lapseCount = state.lapseCount + 1,
        )
    }
}

data class QuestionKey(val questionId: String, val revision: Int)
