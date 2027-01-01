package com.arashsajjadi.vocabsprig.data.learner

import androidx.room.withTransaction
import com.arashsajjadi.vocabsprig.data.AppClock
import com.arashsajjadi.vocabsprig.data.IdSource
import com.arashsajjadi.vocabsprig.learning.AnswerRecorded
import com.arashsajjadi.vocabsprig.learning.AnswerResult
import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.DataErased
import com.arashsajjadi.vocabsprig.learning.Durations
import com.arashsajjadi.vocabsprig.learning.EventCodec
import com.arashsajjadi.vocabsprig.learning.Feasibility
import com.arashsajjadi.vocabsprig.learning.Fsrs6
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSet
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.ItemInvalidated
import com.arashsajjadi.vocabsprig.learning.KnowledgeClaimed
import com.arashsajjadi.vocabsprig.learning.LearningEvent
import com.arashsajjadi.vocabsprig.learning.MembershipAdded
import com.arashsajjadi.vocabsprig.learning.MembershipRemoved
import com.arashsajjadi.vocabsprig.learning.PersonalEntrySaved
import com.arashsajjadi.vocabsprig.learning.ProductionRecorded
import com.arashsajjadi.vocabsprig.learning.Projection
import com.arashsajjadi.vocabsprig.learning.Projector
import com.arashsajjadi.vocabsprig.learning.Purpose
import com.arashsajjadi.vocabsprig.learning.QuestionKey
import com.arashsajjadi.vocabsprig.learning.Rating
import com.arashsajjadi.vocabsprig.learning.SchedulerConfig
import com.arashsajjadi.vocabsprig.learning.SenseExposed
import com.arashsajjadi.vocabsprig.learning.SenseIntroduced
import com.arashsajjadi.vocabsprig.learning.SenseReducer
import com.arashsajjadi.vocabsprig.learning.SenseSaved
import com.arashsajjadi.vocabsprig.learning.SenseState
import com.arashsajjadi.vocabsprig.learning.Skill
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.learning.StudyInterval
import com.arashsajjadi.vocabsprig.learning.ratingFor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.time.Instant

/** One submitted answer. [attemptToken] is fixed when the item is planned, so repeats are ignored. */
data class AnswerInput(
    val senseId: String,
    val senseRevision: Int,
    val questionId: String,
    val questionRevision: Int,
    val exercise: String,
    val channel: Channel?,
    val skill: Skill?,
    val purpose: Purpose,
    val result: AnswerResult,
    val hintUsed: Boolean,
    val attemptIndex: Int,
    val independent: Boolean,
    val activeMs: Long,
    val stemId: String?,
    val responseMode: String?,
    val attemptToken: String,
    val learnerRating: Rating? = null,
    val answeredAtMs: Long? = null,
    val guessed: Boolean = false,
    val cued: Boolean = false,
)

data class AnswerOutcome(val before: SenseState, val after: SenseState, val duplicate: Boolean)

/** The identity, order and time every new event on this device carries. */
data class EventStamp(
    val eventId: String,
    val learnerId: String,
    val originId: String,
    val originSeq: Long,
    val atMs: Long,
    val zone: String,
    val offsetMinutes: Int,
)

/**
 * The single writer of learner history. Each call appends one event and updates every projection in one
 * transaction; a merge or an out-of-order event rebuilds them from the full history with the same rules.
 */
class LearnerStore(
    internal val db: LearnerDatabase,
    internal val clock: AppClock,
    internal val ids: IdSource = IdSource.RANDOM,
    private val fsrs: Fsrs6 = Fsrs6(),
) {
    internal val dao = db.dao()
    internal val writes = Mutex()
    private val personal = PersonalProjection(db)

    suspend fun learner(): LearnerEntity = writes.withLock { db.withTransaction { ensureLearner() } }

    suspend fun senseState(senseId: String): SenseState =
        dao.senseState(senseId)?.let { decodeState(it) } ?: SenseState(senseId)

    suspend fun allSenseStates(): Map<String, SenseState> =
        dao.senseStates().associate { it.senseId to decodeState(it) }

    fun activeGoalFlow(): Flow<GoalSpec?> = dao.activeGoalFlow().map { it?.let(::decodeGoal) }

    suspend fun activeGoal(): GoalSpec? = dao.activeGoal()?.let(::decodeGoal)

    suspend fun today(): Long = StudyDay.of(clock.nowMs(), learner().zone)

    /** The optional name used to greet the learner; blank removes it. */
    suspend fun setDisplayName(name: String) = writes.withLock {
        db.withTransaction { dao.saveLearner(ensureLearner().copy(displayName = name.trim().ifBlank { null })) }
    }

    /** A new goal replaces every goal this device knows of, which also settles a conflict after a merge. */
    suspend fun setGoal(goal: GoalSpec) {
        append { envelope ->
            val heads = Projector.goalHeadEvents(dao.eventJsonOfTypes(listOf(GOAL_TYPE)).map(EventCodec::decode))
            val current = heads.lastOrNull { it.goal.goalId == goal.goalId }?.goal
            GoalSet(
                eventId = envelope.eventId, learnerId = envelope.learnerId, originId = envelope.originId,
                originSeq = envelope.originSeq, occurredAtUtcMs = envelope.atMs, studyZone = envelope.zone,
                offsetMinutes = envelope.offsetMinutes,
                goal = goal.copy(revision = (current?.revision ?: 0) + 1),
                supersedes = heads.map { it.eventId },
            )
        }
    }

    /** The learner's own seconds of study per new word over the last [days], or null without enough history. */
    suspend fun studyPace(nowMs: Long, days: Int = 30): Int? {
        val since = nowMs - days * 24L * 60 * 60 * 1000
        val attempts = dao.attemptsBetween(since, nowMs + 1)
        val introduced = allSenseStates().values.count { state -> state.instructedAtMs?.let { it >= since } == true }
        val seconds = attempts.sumOf { it.activeMs } / 1000 + introduced * Durations.STUDY_SECONDS.toLong()
        return Feasibility.observedPace(seconds, introduced, attempts.map { it.studyDay }.distinct().size)
    }

    suspend fun introduce(senseId: String, revision: Int) {
        append { e ->
            SenseIntroduced(
                eventId = e.eventId, learnerId = e.learnerId, originId = e.originId, originSeq = e.originSeq,
                occurredAtUtcMs = e.atMs, studyZone = e.zone, offsetMinutes = e.offsetMinutes,
                senseId = senseId, senseRevision = revision,
            )
        }
    }

    /** Records that a meaning was on screen; repeated views within ten minutes count once. */
    suspend fun expose(senseId: String) {
        val seen = senseState(senseId).exposedAtMs
        if (seen != null && clock.nowMs() - seen in 0 until REPEAT_VIEW_MS) return
        append { e ->
            SenseExposed(
                eventId = e.eventId, learnerId = e.learnerId, originId = e.originId, originSeq = e.originSeq,
                occurredAtUtcMs = e.atMs, studyZone = e.zone, offsetMinutes = e.offsetMinutes, senseId = senseId,
            )
        }
    }

    suspend fun claimKnown(senseId: String) {
        append { e ->
            KnowledgeClaimed(
                eventId = e.eventId, learnerId = e.learnerId, originId = e.originId, originSeq = e.originSeq,
                occurredAtUtcMs = e.atMs, studyZone = e.zone, offsetMinutes = e.offsetMinutes, senseId = senseId,
            )
        }
    }

    suspend fun setSaved(senseId: String, saved: Boolean) {
        append { e ->
            SenseSaved(
                eventId = e.eventId, learnerId = e.learnerId, originId = e.originId, originSeq = e.originSeq,
                occurredAtUtcMs = e.atMs, studyZone = e.zone, offsetMinutes = e.offsetMinutes,
                senseId = senseId, saved = saved,
            )
        }
    }

    /** Records an answer once; a repeated token returns the current state without a second event. */
    suspend fun recordAnswer(input: AnswerInput): AnswerOutcome = writes.withLock {
        db.withTransaction {
            val before = senseState(input.senseId)
            if (dao.attemptByToken(input.attemptToken) != null) {
                return@withTransaction AnswerOutcome(before, before, duplicate = true)
            }
            val goalRetention = activeGoal()?.retention ?: SchedulerConfig.DEFAULT_RETENTION
            appendLocked { e ->
                val draft = AnswerRecorded(
                    eventId = e.eventId, learnerId = e.learnerId, originId = e.originId, originSeq = e.originSeq,
                    occurredAtUtcMs = e.atMs, studyZone = e.zone, offsetMinutes = e.offsetMinutes,
                    senseId = input.senseId, senseRevision = input.senseRevision,
                    questionId = input.questionId, questionRevision = input.questionRevision,
                    opportunityId = input.channel?.let { before.opportunityId(it) },
                    attemptIndex = input.attemptIndex, channel = input.channel, exercise = input.exercise,
                    purpose = input.purpose, hintUsed = input.hintUsed, independent = input.independent,
                    activeMs = input.activeMs.coerceAtLeast(0), result = input.result,
                    schedulerConfig = SchedulerConfig.idFor(goalRetention), stemId = input.stemId,
                    skill = input.skill, responseMode = input.responseMode, attemptToken = input.attemptToken,
                    answeredAtUtcMs = input.answeredAtMs?.takeIf { it < e.atMs },
                    guessed = true.takeIf { input.guessed },
                    cued = true.takeIf { input.cued },
                )
                draft.copy(
                    rating = ratingFor(input.result, draft.countsAsEvidence, input.learnerRating, draft.isHintedFailure),
                )
            }
            AnswerOutcome(before, senseState(input.senseId), duplicate = false)
        }
    }

    suspend fun recordProduction(questionId: String, exercise: String, senseIds: List<String>, spoken: Boolean, activeMs: Long) {
        append { e ->
            ProductionRecorded(
                eventId = e.eventId, learnerId = e.learnerId, originId = e.originId, originSeq = e.originSeq,
                occurredAtUtcMs = e.atMs, studyZone = e.zone, offsetMinutes = e.offsetMinutes,
                questionId = questionId, exercise = exercise, senseIds = senseIds, spoken = spoken,
                activeMs = activeMs,
            )
        }
    }

    suspend fun recordStudyInterval(startUtcMs: Long, endUtcMs: Long) {
        if (endUtcMs <= startUtcMs) return
        append { e ->
            StudyInterval(
                eventId = e.eventId, learnerId = e.learnerId, originId = e.originId, originSeq = e.originSeq,
                occurredAtUtcMs = e.atMs, studyZone = e.zone, offsetMinutes = e.offsetMinutes,
                startUtcMs = startUtcMs, endUtcMs = endUtcMs,
            )
        }
    }

    /** A reported or defective question stops counting, including earlier attempts on it. */
    suspend fun invalidate(questionId: String, revision: Int, reason: String) {
        append { e ->
            ItemInvalidated(
                eventId = e.eventId, learnerId = e.learnerId, originId = e.originId, originSeq = e.originSeq,
                occurredAtUtcMs = e.atMs, studyZone = e.zone, offsetMinutes = e.offsetMinutes,
                questionId = questionId, questionRevision = revision, reason = reason,
            )
        }
    }

    /** Foreground study time between two instants; overlapping segments from any device count once. */
    suspend fun studyMillis(fromUtcMs: Long, toUtcMs: Long = Long.MAX_VALUE): Long {
        val segments = dao.eventJsonOfTypes(listOf(STUDY_TYPE)).map(EventCodec::decode)
            .filterIsInstance<StudyInterval>()
            .map { maxOf(it.startUtcMs, fromUtcMs) to minOf(it.endUtcMs, toUtcMs) }
            .filter { it.second > it.first }
            .sortedBy { it.first }
        var total = 0L
        var coveredUntil = Long.MIN_VALUE
        for ((start, end) in segments) {
            total += (end - maxOf(start, coveredUntil)).coerceAtLeast(0)
            coveredUntil = maxOf(coveredUntil, end)
        }
        return total
    }

    /**
     * Appends several events in one transaction and projects them once, so large imports stay quick.
     * [alongside] runs in the same transaction, for rows that must appear together with these events.
     */
    suspend fun appendAll(
        drafts: List<(EventStamp) -> LearningEvent>,
        alongside: suspend () -> Unit = {},
    ): List<LearningEvent> = writes.withLock {
        db.withTransaction {
            val events = drafts.map { draft -> appendRaw { draft(it) } }
            // The words go from history too, whichever screen recorded the deletion.
            if (events.any { it is DataErased }) scrubDeletedLocked()
            if (events.any { it.senseKey != null || it is GoalSet || it is ItemInvalidated || it is DataErased }) {
                rebuildLocked()
            } else {
                if (events.any { it is MembershipAdded || it is MembershipRemoved }) {
                    saveMemberships(projectionOf(MEMBERSHIP_TYPES))
                }
                events.filterIsInstance<PersonalEntrySaved>().forEach { personal.save(it) }
            }
            alongside()
            events
        }
    }

    /** Replaces every projection with the result of replaying all stored events. */
    suspend fun rebuild() = writes.withLock { db.withTransaction { rebuildLocked() } }

    suspend fun events(): List<LearningEvent> = dao.allEventJson().map(EventCodec::decode)

    private suspend fun <E : LearningEvent> append(build: suspend (EventStamp) -> E): E =
        writes.withLock { db.withTransaction { appendLocked(build) } }

    internal suspend fun <E : LearningEvent> appendLocked(build: suspend (EventStamp) -> E): E {
        // A wildly future-dated event must not make every later, correct one look like a clock rewind.
        val previous = dao.currentDevice()?.let {
            dao.latestEventAtFrom(it.originId, clock.nowMs() + Projector.IMPLAUSIBLE_AHEAD_MS)
        }
        val event = appendRaw(build)
        project(event, previous)
        return event
    }

    /** Stores one new event without updating projections. */
    private suspend fun <E : LearningEvent> appendRaw(build: suspend (EventStamp) -> E): E {
        val learner = ensureLearner()
        val device = checkNotNull(dao.currentDevice())
        val now = clock.nowMs()
        val event = build(
            EventStamp(
                eventId = ids.next(),
                learnerId = learner.id,
                originId = device.originId,
                originSeq = device.nextSeq,
                atMs = now,
                zone = learner.zone,
                offsetMinutes = clock.zone().rules.getOffset(Instant.ofEpochMilli(now)).totalSeconds / 60,
            ),
        )
        insert(event)
        dao.saveDevice(device.copy(nextSeq = device.nextSeq + 1))
        return event
    }

    internal suspend fun ensureLearner(): LearnerEntity {
        val learner = dao.learner() ?: LearnerEntity(ids.next(), null, clock.nowMs(), clock.zone().id)
            .also { dao.insertLearner(it) }
        if (dao.currentDevice() == null) {
            dao.saveDevice(DeviceEntity(ids.next(), "This device", clock.nowMs(), isCurrent = true, nextSeq = 1))
        }
        return learner
    }

    private suspend fun insert(event: LearningEvent) {
        dao.insertEvent(
            EventEntity(
                eventId = event.eventId,
                learnerId = event.learnerId,
                originId = event.originId,
                originSeq = event.originSeq,
                type = EventCodec.typeOf(event),
                occurredAt = event.occurredAtUtcMs,
                senseId = event.senseKey,
                json = EventCodec.encode(event),
                digest = EventCodec.digest(event),
            ),
        )
        if (event is AnswerRecorded) dao.insertAttempt(attemptOf(event))
    }

    private suspend fun project(event: LearningEvent, previousLocal: Long?) {
        // The event is already stored, so a later time for its sense means it arrived out of order.
        val previousForSense = event.senseKey?.let { dao.latestEventAt(it) }
        val outOfOrder = previousForSense != null && event.occurredAtUtcMs < previousForSense
        if (event is ItemInvalidated || event is DataErased || outOfOrder) {
            rebuildLocked()
            return
        }
        val suspect = previousLocal != null &&
            event.occurredAtUtcMs < previousLocal - Projector.REGRESSION_TOLERANCE_MS
        apply(event, suspect)
    }

    private suspend fun apply(event: LearningEvent, suspect: Boolean) {
        when (event) {
            is GoalSet -> saveGoals(projectionOf(listOf(GOAL_TYPE)))
            is MembershipAdded, is MembershipRemoved -> saveMemberships(projectionOf(MEMBERSHIP_TYPES))
            is PersonalEntrySaved -> personal.save(event)
            else -> Unit
        }
        val senseId = event.senseKey ?: return
        val before = senseState(senseId)
        val after = SenseReducer.apply(
            before, event, fsrs, invalidations(), if (suspect) setOf(event.eventId) else emptySet(),
        )
        writeState(after)
        recordMilestones(before, after, event.occurredAtUtcMs)
    }

    internal suspend fun rebuildLocked(): Projection {
        val projection = Projector.project(dao.allEventJson().map(EventCodec::decode), fsrs, clock.nowMs())
        dao.clearSenseStates()
        dao.clearAllMemory()
        projection.senses.values.forEach { writeState(it) }
        dao.clearGoals()
        saveGoals(projection)
        saveMemberships(projection)
        personal.replaceAll(projection.personalEntries)
        dao.addMilestones(projection.milestones.map { MilestoneEntity(it.key, it.value, seen = false) })
        // Two devices can award the same milestone at different times; the earliest one is kept everywhere.
        projection.milestones.forEach { dao.moveMilestoneEarlier(it.key, it.value) }
        projection.studyZone?.let { zone ->
            dao.learner()?.takeIf { it.zone != zone }?.let { dao.saveLearner(it.copy(zone = zone)) }
        }
        return projection
    }

    private suspend fun projectionOf(types: List<String>): Projection =
        Projector.project(dao.eventJsonOfTypes(types).map(EventCodec::decode), fsrs)

    /** Questions the learner reported; they are not asked again and their answers don't count. */
    suspend fun invalidations(): Set<QuestionKey> =
        Projector.invalidations(dao.eventJsonOfTypes(listOf("item_invalidated")).map(EventCodec::decode))

    private suspend fun saveGoals(projection: Projection) {
        dao.deactivateGoals()
        projection.goals.forEach { (goalId, heads) ->
            val conflict = heads.concurrent.takeIf { it.isNotEmpty() }?.let { concurrent ->
                Json.encodeToString(
                    ListSerializer(kotlinx.serialization.builtins.PairSerializer(String.serializer(), GoalSpec.serializer())),
                    concurrent,
                )
            }
            dao.saveGoal(
                GoalEntity(
                    goalId = goalId,
                    revision = heads.active.revision,
                    active = goalId == projection.activeGoalId,
                    json = Json.encodeToString(GoalSpec.serializer(), heads.active),
                    eventId = heads.activeEventId,
                    conflictJson = conflict,
                ),
            )
        }
    }

    private suspend fun saveMemberships(projection: Projection) {
        dao.clearMemberships()
        dao.saveMemberships(
            projection.memberships.map {
                MembershipEntity(it.additionId, it.collectionId, it.collectionTitle, it.ref, it.position, it.chapter, it.originalLine)
            },
        )
    }

    private suspend fun writeState(state: SenseState) {
        dao.saveSenseState(
            SenseStateEntity(
                senseId = state.senseId,
                origin = state.origin.name,
                lifecycle = state.lifecycle.name,
                instructedAt = state.instructedAtMs,
                retainedAt = state.retainedAtMs,
                firstRetainedAt = state.firstRetainedAtMs,
                recoveredAt = state.recoveredAtMs,
                saved = state.saved,
                needsNewApproach = state.needsNewApproach,
                json = stateJson.encodeToString(SenseState.serializer(), state),
            ),
        )
        dao.clearMemory(state.senseId)
        dao.saveMemory(
            state.memory.map { (channel, memory) ->
                MemoryEntity(
                    senseId = state.senseId,
                    channel = channel.name,
                    stability = memory.stability,
                    difficulty = memory.difficulty,
                    dueDay = memory.dueDay,
                    lastReviewDay = memory.lastReviewDay,
                    lastReviewAt = memory.lastReviewAtMs,
                    reps = memory.reps,
                    lapses = memory.lapses,
                    lastEventId = memory.lastEventId,
                )
            },
        )
    }

    private suspend fun recordMilestones(before: SenseState, after: SenseState, atMs: Long) {
        val reached = mutableListOf<MilestoneEntity>()
        if (after.isRetainedHere && !before.isRetainedHere) {
            val count = dao.everNewlyRetained()
            val target = activeGoal()?.takeIf { it.metric == GoalMetric.RETAINED }?.target
            // Every step up to the count, so one skipped by an earlier version is recorded too.
            val steps = Projector.MILESTONE_STEPS.filter { it <= count } + listOfNotNull(target?.takeIf { it == count })
            reached += steps.distinct().map { MilestoneEntity("retained.$it", atMs, seen = false) }
        }
        if (after.recoveredAtMs != null && before.recoveredAtMs == null && dao.everRecovered() == RECOVERY_STEP) {
            reached += MilestoneEntity("recovered.$RECOVERY_STEP", atMs, seen = false)
        }
        if (reached.isNotEmpty()) dao.addMilestones(reached)
    }

    internal fun attemptOf(event: AnswerRecorded) = AttemptEntity(
        eventId = event.eventId,
        attemptToken = event.attemptToken ?: event.eventId,
        senseId = event.senseId,
        questionId = event.questionId,
        questionRevision = event.questionRevision,
        exercise = event.exercise,
        channel = event.channel?.name,
        skill = event.skill?.name,
        purpose = event.purpose.name,
        result = event.result.name,
        rating = event.rating?.name,
        independent = event.independent,
        hintUsed = event.hintUsed,
        attemptIndex = event.attemptIndex,
        activeMs = event.activeMs,
        occurredAt = event.evidenceAtMs,
        studyDay = StudyDay.of(event.evidenceAtMs, event.studyZone),
    )

    private fun decodeState(entity: SenseStateEntity): SenseState =
        stateJson.decodeFromString(SenseState.serializer(), entity.json)

    private fun decodeGoal(entity: GoalEntity): GoalSpec = Json.decodeFromString(GoalSpec.serializer(), entity.json)

    private companion object {
        const val REPEAT_VIEW_MS = 10L * 60 * 1000
        const val GOAL_TYPE = "goal_set"
        const val STUDY_TYPE = "study_interval"
        const val RECOVERY_STEP = 10
        val MEMBERSHIP_TYPES = listOf("membership_added", "membership_removed", "data_erased")
        val stateJson = Json { ignoreUnknownKeys = true }
    }
}
