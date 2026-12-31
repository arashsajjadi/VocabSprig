package com.arashsajjadi.vocabsprig.data.learner

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/*
 * learner.db holds durable personal facts. Events are the authority; the other tables are either
 * projections that can be rebuilt from events or device-local state (drafts, device settings).
 * Destructive migration is never enabled for this database.
 */

@Entity(tableName = "learner")
data class LearnerEntity(
    @PrimaryKey val id: String,
    val displayName: String?,
    val createdAt: Long,
    /** Stable goal zone used for study days. */
    val zone: String,
)

/** Known installations. [nextSeq] is meaningful for the current device only. */
@Entity(tableName = "device")
data class DeviceEntity(
    @PrimaryKey val originId: String,
    val alias: String,
    val createdAt: Long,
    val isCurrent: Boolean,
    val nextSeq: Long,
)

@Entity(
    tableName = "event",
    indices = [
        Index(value = ["learnerId", "originId", "originSeq"], unique = true),
        Index("senseId"),
        Index("type"),
        Index("occurredAt"),
    ],
)
data class EventEntity(
    @PrimaryKey val eventId: String,
    val learnerId: String,
    val originId: String,
    val originSeq: Long,
    val type: String,
    val occurredAt: Long,
    val senseId: String?,
    /** Canonical JSON of the event. */
    val json: String,
    val digest: String,
)

/** One typed response per answer event; the unique token makes repeated taps harmless. */
@Entity(
    tableName = "attempt",
    indices = [Index(value = ["attemptToken"], unique = true), Index("senseId"), Index("studyDay"), Index("occurredAt")],
)
data class AttemptEntity(
    @PrimaryKey val eventId: String,
    val attemptToken: String,
    val senseId: String,
    val questionId: String,
    val questionRevision: Int,
    val exercise: String,
    val channel: String?,
    val skill: String?,
    val purpose: String,
    val result: String,
    val rating: String?,
    val independent: Boolean,
    val hintUsed: Boolean,
    val attemptIndex: Int,
    val activeMs: Long,
    val occurredAt: Long,
    val studyDay: Long,
)

/** Projection of [com.arashsajjadi.vocabsprig.learning.SenseState] with query columns. */
@Entity(tableName = "sense_state", indices = [Index("lifecycle"), Index("origin")])
data class SenseStateEntity(
    @PrimaryKey val senseId: String,
    val origin: String,
    val lifecycle: String,
    val instructedAt: Long?,
    val retainedAt: Long?,
    val firstRetainedAt: Long?,
    val recoveredAt: Long?,
    val saved: Boolean,
    val needsNewApproach: Boolean,
    val json: String,
)

/** Primary memory key is learner (one per database) × sense × channel. */
@Entity(tableName = "memory", primaryKeys = ["senseId", "channel"], indices = [Index("dueDay")])
data class MemoryEntity(
    val senseId: String,
    val channel: String,
    val stability: Double,
    val difficulty: Double,
    val dueDay: Long,
    val lastReviewDay: Long,
    val lastReviewAt: Long,
    val reps: Int,
    val lapses: Int,
    val lastEventId: String,
)

@Entity(tableName = "goal")
data class GoalEntity(
    @PrimaryKey val goalId: String,
    val revision: Int,
    val active: Boolean,
    val json: String,
    val eventId: String,
    /** Concurrent revisions waiting for the learner's choice, as JSON. */
    val conflictJson: String?,
)

@Entity(tableName = "session", indices = [Index("status"), Index("studyDay")])
data class SessionEntity(
    @PrimaryKey val id: String,
    /** lesson, review, placement, practice or audit. */
    val kind: String,
    val startedAt: Long,
    val endedAt: Long?,
    val studyDay: Long,
    /** active, interrupted, completed or abandoned. */
    val status: String,
    val seed: Long,
    val title: String,
    val topicId: String?,
    /** Index of the next item to present. */
    val cursor: Int,
)

@Entity(tableName = "session_item", primaryKeys = ["sessionId", "position"])
data class SessionItemEntity(
    val sessionId: String,
    val position: Int,
    /** probe, study, exercise, production or checkpoint. */
    val kind: String,
    val exerciseId: String?,
    val senseId: String?,
    val purpose: String,
    /** Fixed when the item is planned so a repeated submission is recognised. */
    val attemptToken: String,
    val status: String,
    /** Frozen presentation (options order, chunks) so recreation never reshuffles. */
    val payload: String,
)

/** Device-local typed input; never exported. */
@Entity(tableName = "draft")
data class DraftEntity(@PrimaryKey val key: String, val text: String, val updatedAt: Long)

@Entity(tableName = "milestone")
data class MilestoneEntity(@PrimaryKey val key: String, val achievedAt: Long, val seen: Boolean)

/** Current memberships, projected from membership events. */
@Entity(tableName = "membership", indices = [Index("collectionId"), Index("ref")])
data class MembershipEntity(
    @PrimaryKey val additionId: String,
    val collectionId: String,
    val collectionTitle: String,
    val ref: String,
    val position: Int,
    val chapter: String?,
    val originalLine: Int?,
)

/**
 * Personal and package content layered over the public catalogue. Public replacement never removes it.
 */
@Entity(tableName = "overlay_sense", indices = [Index("lookup"), Index("packageId")])
data class OverlaySenseEntity(
    @PrimaryKey val id: String,
    val lemma: String,
    val lookup: String,
    val pos: String?,
    val definition: String?,
    /** JSON array of example strings. */
    val examples: String,
    val collocations: String,
    val topics: String,
    val sourceLabel: String,
    val packageId: String?,
    /** provisional (unreviewed), reviewed (own entry), package (practisable) or reference (lookup only). */
    val status: String,
    val updatedAt: Long,
    val revision: Int = 1,
    val kind: String = "word",
    /** JSON arrays of inflected forms and accepted spellings. */
    val forms: String = "[]",
    val variants: String = "[]",
    val register: String? = null,
    val usageNote: String? = null,
)

@Entity(tableName = "overlay_exercise", indices = [Index("senseId"), Index("packageId")])
data class OverlayExerciseEntity(
    @PrimaryKey val id: String,
    val revision: Int,
    val type: String,
    val senseId: String?,
    val channel: String?,
    val payload: String,
    val packageId: String,
    val partition: String = "practice",
    val contentFamily: String = "",
)

@Entity(tableName = "installed_package")
data class InstalledPackageEntity(
    @PrimaryKey val packageId: String,
    val revision: String,
    val title: String,
    val installedAt: Long,
    val manifest: String,
    /** True only when the manifest matched the bundled trust list. */
    val official: Boolean,
    val manifestSha256: String = "",
    /** Titles, licences and attributions of the package's sources, one per line. */
    val credits: String = "",
)

@Entity(tableName = "conversation", indices = [Index("senseId")])
data class ConversationEntity(
    @PrimaryKey val id: String,
    val senseId: String?,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(tableName = "message", indices = [Index("conversationId")])
data class MessageEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    /** learner or tutor. */
    val role: String,
    val text: String,
    val createdAt: Long,
    val modelRevision: String?,
    val promptVersion: String?,
    val flagged: Boolean,
    val hidden: Boolean,
)

/** Local quality reports about questions and AI responses. */
@Entity(tableName = "flag", indices = [Index("targetId")])
data class FlagEntity(
    @PrimaryKey val id: String,
    /** question or ai_response. */
    val kind: String,
    val targetId: String,
    val targetRevision: Int,
    val category: String,
    val note: String?,
    val createdAt: Long,
)

@Entity(tableName = "peer")
data class PeerEntity(
    @PrimaryKey val originId: String,
    val alias: String,
    /** SHA-256 of the peer's TLS certificate, confirmed on both screens. */
    val certificateFingerprint: String?,
    val pairedAt: Long,
    val lastExchangeAt: Long?,
    val revoked: Boolean,
)

@Entity(tableName = "sync_receipt", indices = [Index("peerId")])
data class SyncReceiptEntity(
    @PrimaryKey val exportId: String,
    val peerId: String,
    /** JSON map of origin to highest contiguous sequence sent. */
    val sent: String,
    val createdAt: Long,
    val acknowledgedAt: Long?,
)

/** Events that could not be applied safely; kept for resolution, never turned into user failures. */
@Entity(tableName = "quarantine", indices = [Index("eventId")])
data class QuarantineEntity(
    @PrimaryKey val id: String,
    val eventId: String,
    val reason: String,
    val json: String,
    val receivedAt: Long,
)

/** Small device-local facts such as verified hardware results. Never synchronised. */
@Entity(tableName = "device_config")
data class DeviceConfigEntity(@PrimaryKey val key: String, val value: String, val updatedAt: Long)
