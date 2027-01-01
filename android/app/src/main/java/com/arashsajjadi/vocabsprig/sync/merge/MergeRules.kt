package com.arashsajjadi.vocabsprig.sync.merge

import com.arashsajjadi.vocabsprig.learning.AnswerRecorded
import com.arashsajjadi.vocabsprig.learning.DataErased
import com.arashsajjadi.vocabsprig.learning.EventCodec
import com.arashsajjadi.vocabsprig.learning.GoalSet
import com.arashsajjadi.vocabsprig.learning.ItemInvalidated
import com.arashsajjadi.vocabsprig.learning.LearnerLinked
import com.arashsajjadi.vocabsprig.learning.LearningEvent
import com.arashsajjadi.vocabsprig.learning.MembershipAdded
import com.arashsajjadi.vocabsprig.learning.MembershipRemoved
import com.arashsajjadi.vocabsprig.learning.PersonalEntrySaved
import com.arashsajjadi.vocabsprig.learning.ProductionRecorded
import com.arashsajjadi.vocabsprig.learning.SenseExposed
import com.arashsajjadi.vocabsprig.learning.SenseIntroduced
import com.arashsajjadi.vocabsprig.learning.SenseSaved
import com.arashsajjadi.vocabsprig.learning.StudyInterval
import com.arashsajjadi.vocabsprig.learning.KnowledgeClaimed

/** The newest event format this version can apply. Newer files are refused as a whole. */
const val SUPPORTED_EVENT_SCHEMA = 1

/** What is already stored about an event, enough to tell a repeat from a conflict. */
data class StoredEvent(val eventId: String, val originId: String, val originSeq: Long, val digest: String)

/** A record set aside instead of applied. It never counts as something the learner got wrong. */
data class Rejected(val eventId: String, val reason: String, val json: String)

data class Classification(
    val fresh: List<LearningEvent>,
    val duplicates: Int,
    val rejected: List<Rejected>,
)

object MergeRules {
    /** Same event id as a stored record, but different content. */
    const val DIFFERENT_CONTENT = "different_content"

    /** A different event already holds this origin and sequence number. */
    const val SEQUENCE_TAKEN = "sequence_taken"

    private const val MAX_TIME = 253_402_300_799_999 // The end of year 9999; anything past breaks date math.
    private const val MAX_DAY_MS = 24L * 60 * 60 * 1000
    private const val MAX_AWAY_DAYS = 3650
    private val ID = Regex("[A-Za-z0-9._:/@-]{1,128}")

    /**
     * Sorts incoming events into new ones, repeats and conflicts, comparing against [stored] and against each
     * other. [storedDigest] re-reads a stored event when digests differ, so an older way of writing the same
     * event is not mistaken for a conflict.
     */
    suspend fun classify(
        incoming: List<LearningEvent>,
        stored: Collection<StoredEvent>,
        erasures: Erasures,
        storedDigest: suspend (eventId: String) -> String?,
    ): Classification {
        val byId = stored.associateByTo(HashMap()) { it.eventId }
        val byPosition = stored.associateTo(HashMap()) { (it.originId to it.originSeq) to it.eventId }
        val fresh = mutableListOf<LearningEvent>()
        val rejected = mutableListOf<Rejected>()
        var duplicates = 0
        for (original in incoming) {
            val event = erasures.scrub(original)
            val problem = problem(event)
            if (problem != null) {
                rejected += Rejected(event.eventId.take(128), "invalid_$problem", EventCodec.encode(event))
                continue
            }
            val json = EventCodec.encode(event)
            val digest = EventCodec.sha256(json)
            val known = byId[event.eventId]
            if (known != null) {
                val same = known.originId == event.originId && known.originSeq == event.originSeq &&
                    (known.digest == digest || storedDigest(event.eventId) == digest)
                if (same) duplicates++ else rejected += Rejected(event.eventId, DIFFERENT_CONTENT, json)
                continue
            }
            val position = event.originId to event.originSeq
            if (position in byPosition) {
                rejected += Rejected(event.eventId, SEQUENCE_TAKEN, json)
                continue
            }
            byId[event.eventId] = StoredEvent(event.eventId, event.originId, event.originSeq, digest)
            byPosition[position] = event.eventId
            fresh += event
        }
        return Classification(fresh, duplicates, rejected)
    }

    /** A short name for the first field outside its bounds, or null for a well-formed event. */
    fun problem(event: LearningEvent): String? = when {
        !ID.matches(event.eventId) || !ID.matches(event.originId) || !ID.matches(event.learnerId) -> "id"
        event.schema < 1 -> "schema"
        event.originSeq < 1 -> "sequence"
        event.occurredAtUtcMs !in 0..MAX_TIME -> "time"
        event.offsetMinutes !in -18 * 60..18 * 60 || event.studyZone.length > 64 -> "zone"
        !fieldsInBounds(event) -> "field"
        else -> null
    }

    private fun fieldsInBounds(event: LearningEvent): Boolean = when (event) {
        is AnswerRecorded -> event.senseId.length <= 128 && event.questionId.length <= 200 &&
            event.exercise.length <= 16 && event.attemptIndex in 1..1000 && event.activeMs in 0..MAX_DAY_MS &&
            event.schedulerConfig.length <= 64 && (event.attemptToken?.length ?: 0) <= 200 &&
            (event.stemId?.length ?: 0) <= 200 && (event.opportunityId?.length ?: 0) <= 400
        is SenseIntroduced -> event.senseId.length <= 128
        is SenseExposed -> event.senseId.length <= 128
        is KnowledgeClaimed -> event.senseId.length <= 128
        is SenseSaved -> event.senseId.length <= 128
        is ItemInvalidated -> event.questionId.length <= 200 && event.reason.length <= 200
        is GoalSet -> event.supersedes.size <= 1000 && event.goal.goalId.length <= 128 &&
            event.goal.profileId.length <= 128 && event.goal.collectionIds.size <= 1000 &&
            event.goal.dialect.length <= 32 && event.goal.target >= 0 && event.goal.minutesPerDay in 0..24 * 60 &&
            (event.goal.awayFromDay == null) == (event.goal.awayToDay == null) &&
            event.goal.away.let { it.isEmpty() || it.last - it.first <= MAX_AWAY_DAYS }
        is StudyInterval -> event.startUtcMs in 0..MAX_TIME && event.endUtcMs in event.startUtcMs..MAX_TIME &&
            event.endUtcMs - event.startUtcMs <= MAX_DAY_MS
        is ProductionRecorded -> event.senseIds.size <= 200 && event.questionId.length <= 200 &&
            event.activeMs in 0..MAX_DAY_MS
        is MembershipAdded -> event.collectionId.length <= 128 && event.collectionTitle.length <= 500 &&
            event.ref.length <= 200 && (event.chapter?.length ?: 0) <= 500
        is MembershipRemoved -> event.collectionId.length <= 128 && event.observedAdditions.size <= 100_000
        is PersonalEntrySaved -> event.entryId.length <= 128 && event.lemma.length <= 500 &&
            (event.gloss?.length ?: 0) <= 8000 && (event.example?.length ?: 0) <= 8000 &&
            (event.source?.length ?: 0) <= 500 && (event.pos?.length ?: 0) <= 64
        is DataErased -> event.kind.length <= 32 && event.ids.size <= 100_000
        is LearnerLinked -> event.learnerIds.size <= 1000 && event.zone.length <= 64
        // A type added later is still bounded by the line limit of the file it came in.
        else -> true
    }
}
