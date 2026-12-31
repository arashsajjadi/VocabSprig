package com.arashsajjadi.vocabsprig.data.learner

import androidx.room.withTransaction
import com.arashsajjadi.vocabsprig.learning.AnswerRecorded
import com.arashsajjadi.vocabsprig.learning.DataErased
import com.arashsajjadi.vocabsprig.learning.EventCodec
import com.arashsajjadi.vocabsprig.learning.LearnerLinked
import com.arashsajjadi.vocabsprig.learning.LearningEvent
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.sync.merge.Erasures
import com.arashsajjadi.vocabsprig.sync.merge.MergeRules
import com.arashsajjadi.vocabsprig.sync.merge.Rejected
import kotlinx.coroutines.sync.withLock

/*
 * The ways history changes as a whole: merging another device's events, deleting private data and replacing
 * everything on a restore. Each runs in one transaction under the store's single-writer lock.
 */

/** The name of a device the learner hasn't named; exchanges show the phone model instead. */
const val DEFAULT_DEVICE_ALIAS = "This device"

/** Whose history this is, read inside the transaction that merges another one into it. */
data class HistoryIdentity(
    val learnerId: String,
    val zone: String,
    /** Every learner id this history is known by. */
    val learnerIds: Set<String>,
    val events: Int,
)

/** How an incoming history relates to the stored one. */
sealed interface Join {
    /** The same person, already recorded as such. */
    data object Same : Join

    /** A device without history takes the sender's identity and study zone. */
    data class Adopt(val learnerId: String, val zone: String) : Join

    /** Two identities that belong to one learner are recorded as one. */
    data class Link(val learnerIds: Set<String>) : Join
}

data class MergeOutcome(val added: List<LearningEvent>, val duplicates: Int, val rejected: List<Rejected>)

suspend fun LearnerStore.identity(): HistoryIdentity = writes.withLock { db.withTransaction { identityLocked() } }

/**
 * Adds events recorded elsewhere and rebuilds every projection in the same transaction, so an exchange is
 * seen entirely or not at all. Events already here are skipped and conflicting ones set aside. [join] is
 * asked about the history as it is now and may refuse by throwing. [alongside] stores the rest of the same
 * exchange.
 */
suspend fun LearnerStore.merge(
    incoming: List<LearningEvent>,
    join: (HistoryIdentity) -> Join,
    alongside: suspend (Erasures) -> Unit = {},
): MergeOutcome = writes.withLock {
    db.withTransaction {
        val decision = join(identityLocked())
        if (decision is Join.Adopt) adoptLocked(decision)
        val device = checkNotNull(dao.currentDevice())
        val erasures = Erasures.of(storedDeletions() + incoming)
        scrubLocked(erasures)
        val result = MergeRules.classify(incoming, dao.eventIndex(), erasures) { id ->
            dao.event(id)?.let { EventCodec.digest(EventCodec.decode(it.json)) }
        }
        result.fresh.forEach { dao.insertEvent(entityOf(it)) }
        val now = clock.nowMs()
        result.rejected.forEach {
            dao.quarantine(QuarantineEntity(EventCodec.sha256(it.json), it.eventId, it.reason, it.json, now))
        }
        // Another database has written with this device's origin, so this one must stop using it.
        val rejected = result.rejected.mapTo(mutableSetOf()) { it.eventId }
        val cloned = incoming.any {
            it.originId == device.originId && (it.originSeq >= device.nextSeq || it.eventId in rejected)
        }
        if (cloned) newOriginLocked(dao.currentDevice()?.alias ?: DEFAULT_DEVICE_ALIAS)
        if (decision is Join.Link) linkLocked(decision.learnerIds)
        alongside(erasures)
        val projection = rebuildLocked()
        result.fresh.filterIsInstance<AnswerRecorded>().forEach { insertForeignAttempt(it, projection.studyZone) }
        MergeOutcome(result.fresh, result.duplicates, result.rejected)
    }
}

/**
 * Deletes private data here and, through the tombstone, on other devices at their next exchange. The words
 * are removed from history too; [alongside] removes other stored copies.
 */
suspend fun LearnerStore.erase(kind: String, targets: List<String>, alongside: suspend () -> Unit = {}) {
    if (targets.isEmpty()) return
    writes.withLock {
        db.withTransaction {
            appendLocked { e ->
                DataErased(
                    eventId = e.eventId, learnerId = e.learnerId, originId = e.originId, originSeq = e.originSeq,
                    occurredAtUtcMs = e.atMs, studyZone = e.zone, offsetMinutes = e.offsetMinutes,
                    kind = kind, ids = targets,
                )
            }
            scrubLocked(Erasures.of(storedDeletions()))
            alongside()
        }
    }
}

/**
 * Replaces the stored data with [change] (a restore) in one transaction. Later events get a new origin, so
 * they never collide with what the device that made the backup recorded afterwards. This device keeps its
 * own name.
 */
suspend fun LearnerStore.replaceHistory(change: suspend () -> Unit) {
    writes.withLock {
        db.withTransaction {
            val alias = dao.currentDevice()?.alias ?: DEFAULT_DEVICE_ALIAS
            change()
            ensureLearner()
            newOriginLocked(alias)
            rebuildLocked()
        }
    }
}

/**
 * Records events that a replaced copy predates, inside [replaceHistory]: deletions after a restore, so what
 * was deleted stays deleted, and everything recorded since a restore when it is undone.
 */
internal suspend fun LearnerStore.reapply(events: List<LearningEvent>) {
    val fresh = events.filter { dao.event(it.eventId) == null && dao.eventAt(it.originId, it.originSeq) == null }
    fresh.forEach { dao.insertEvent(entityOf(it)) }
    val zone = dao.learner()?.zone
    fresh.filterIsInstance<AnswerRecorded>().forEach { insertForeignAttempt(it, zone) }
    val erasures = Erasures.of(storedDeletions())
    scrubLocked(erasures)
    db.deleteErasedCopies(erasures)
}

/** Takes deleted words out of stored events, for deletions recorded as ordinary events. */
internal suspend fun LearnerStore.scrubDeletedLocked() = scrubLocked(Erasures.of(storedDeletions()))

/** Tombstones also remove the stored copies of deleted data, not only its history. */
internal suspend fun LearnerDatabase.deleteErasedCopies(erasures: Erasures) {
    // All three together: a later rebuild only looks for entries that still have their first row.
    erasures.personalEntries.chunked(500).forEach {
        sources().deleteSenses(it)
        sources().deleteSearch(it)
        sources().deleteSenseExercises(it)
    }
    erasures.collections.forEach {
        sources().deleteItems(it)
        sources().deleteAllDeferred(it)
        sources().deleteSource(it)
    }
    erasures.conversations.forEach {
        dao().deleteMessageFlags(it)
        dao().deleteMessages(it)
        dao().deleteConversation(it)
    }
}

private suspend fun LearnerStore.identityLocked(): HistoryIdentity {
    val learner = ensureLearner()
    val linked = dao.eventJsonOfTypes(listOf("learner_linked")).map(EventCodec::decode)
        .filterIsInstance<LearnerLinked>().flatMapTo(mutableSetOf()) { it.learnerIds }
    return HistoryIdentity(learner.id, learner.zone, linked + learner.id, dao.eventCount())
}

private suspend fun LearnerStore.adoptLocked(identity: Join.Adopt) {
    check(dao.eventCount() == 0) { "Only a device without history can take another identity" }
    val current = ensureLearner()
    dao.clearLearner()
    dao.saveLearner(current.copy(id = identity.learnerId, zone = identity.zone))
}

private suspend fun LearnerStore.linkLocked(learnerIds: Set<String>) {
    appendLocked { e ->
        LearnerLinked(
            eventId = e.eventId, learnerId = e.learnerId, originId = e.originId, originSeq = e.originSeq,
            occurredAtUtcMs = e.atMs, studyZone = e.zone, offsetMinutes = e.offsetMinutes,
            learnerIds = (learnerIds + e.learnerId).sorted(), zone = e.zone,
        )
    }
}

private suspend fun LearnerStore.newOriginLocked(alias: String) {
    dao.clearCurrentDevice()
    dao.saveDevice(DeviceEntity(ids.next(), alias, clock.nowMs(), isCurrent = true, nextSeq = 1))
}

private suspend fun LearnerStore.storedDeletions(): List<LearningEvent> =
    dao.eventJsonOfTypes(listOf("data_erased")).map(EventCodec::decode)

/** Removes deleted words from stored events; the events stay so sequences have no holes. */
private suspend fun LearnerStore.scrubLocked(erasures: Erasures) {
    if (erasures == Erasures()) return
    dao.eventJsonOfTypes(listOf("personal_entry_saved", "membership_added")).forEach { json ->
        val event = EventCodec.decode(json)
        val scrubbed = erasures.scrub(event)
        if (scrubbed != event) {
            dao.rewriteEvent(event.eventId, EventCodec.encode(scrubbed), EventCodec.digest(scrubbed))
        }
    }
}

private fun entityOf(event: LearningEvent) = EventEntity(
    eventId = event.eventId,
    learnerId = event.learnerId,
    originId = event.originId,
    originSeq = event.originSeq,
    type = EventCodec.typeOf(event),
    occurredAt = event.occurredAtUtcMs,
    senseId = event.senseKey,
    json = EventCodec.encode(event),
    digest = EventCodec.digest(event),
)

private suspend fun LearnerStore.insertForeignAttempt(event: AnswerRecorded, zone: String?) {
    var attempt = attemptOf(event)
    if (zone != null) attempt = attempt.copy(studyDay = StudyDay.of(event.occurredAtUtcMs, zone))
    // Tokens name a session position; a copied session on another device could reuse one.
    if (dao.attemptByToken(attempt.attemptToken) != null) {
        attempt = attempt.copy(attemptToken = "${attempt.attemptToken}@${event.originId}")
    }
    dao.insertAttempt(attempt)
}
