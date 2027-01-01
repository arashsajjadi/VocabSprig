@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package com.arashsajjadi.vocabsprig.learning

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNamingStrategy
import kotlinx.serialization.json.JsonObject
import java.security.MessageDigest

@Serializable
enum class Channel {
    @SerialName("receptive") RECEPTIVE,
    @SerialName("productive") PRODUCTIVE,
}

/** Skill evidence that is tracked apart from the two memory channels. */
@Serializable
enum class Skill {
    @SerialName("listening") LISTENING,
    @SerialName("spelling") SPELLING,
    @SerialName("usage") USAGE,
    @SerialName("collocation") COLLOCATION,
    @SerialName("word_formation") WORD_FORMATION,
    @SerialName("reading") READING,
    @SerialName("register") REGISTER,
    @SerialName("pronunciation") PRONUNCIATION,
}

@Serializable
enum class Purpose {
    /** Baseline or placement check. */
    @SerialName("diagnostic") DIAGNOSTIC,
    /** First unaided retrieval at a designated point in a lesson. */
    @SerialName("learning") LEARNING,
    @SerialName("scheduled_review") SCHEDULED_REVIEW,
    /** Fresh item at least a week after first instruction. */
    @SerialName("delayed_check") DELAYED_CHECK,
    /** Held-out transfer probe; assessment evidence only. */
    @SerialName("audit") AUDIT,
    /** Retries, restudy and controlled practice. Never counts as evidence. */
    @SerialName("practice") PRACTICE,
}

@Serializable
enum class AnswerResult {
    @SerialName("correct") CORRECT,
    @SerialName("incorrect") INCORRECT,
    @SerialName("dont_know") DONT_KNOW,
    @SerialName("skipped") SKIPPED,
    @SerialName("interrupted") INTERRUPTED,
    @SerialName("disputed") DISPUTED,
    ;

    val isScored: Boolean get() = this == CORRECT || this == INCORRECT || this == DONT_KNOW
}

@Serializable
enum class GoalMetric {
    @SerialName("retained") RETAINED,
    @SerialName("introduced") INTRODUCED,
    @SerialName("coverage") COLLECTION_COVERAGE,
    @SerialName("open") OPEN_PRACTICE,
}

@Serializable
data class GoalSpec(
    val goalId: String,
    val revision: Int,
    val profileId: String,
    val metric: GoalMetric,
    /** Number of senses for numeric goals; zero for open practice. */
    val target: Int,
    val minutesPerDay: Int,
    /** Bit 0 is Monday; 0b1111111 studies every day. */
    val daysMask: Int,
    val startDay: Long,
    val deadlineDay: Long? = null,
    val collectionIds: List<String> = emptyList(),
    val dialect: String = "en-CA",
    val retention: Double = 0.9,
    val originalOrder: Boolean = false,
    /** For a custom goal: the learner's own name for it and the task kinds they need, by [TaskTag.id]. */
    val examName: String = "",
    val taskTags: List<String> = emptyList(),
    /** First and last day of a planned absence; both or neither. Left out of exports when unset. */
    val awayFromDay: Long? = null,
    val awayToDay: Long? = null,
) {
    val away: LongRange
        get() = if (awayFromDay != null && awayToDay != null) awayFromDay..awayToDay else LongRange.EMPTY

    /** Whether the learner plans to study on [day]. */
    fun studiesOn(day: Long): Boolean = Feasibility.isStudyDay(day, daysMask) && day !in away
}

/**
 * One authoritative learner action. Events are append-only; every projection can be rebuilt from them.
 * JSON uses snake_case names and a `type` discriminator so exports stay readable and versioned.
 */
@Serializable
sealed class LearningEvent {
    abstract val schema: Int
    abstract val eventId: String
    abstract val learnerId: String
    abstract val originId: String
    abstract val originSeq: Long
    abstract val occurredAtUtcMs: Long
    abstract val studyZone: String
    abstract val offsetMinutes: Int

    /** The sense this event belongs to, when it affects exactly one. */
    open val senseKey: String? get() = null
}

@Serializable
@SerialName("review_completed")
data class AnswerRecorded(
    override val schema: Int = 1,
    override val eventId: String,
    override val learnerId: String,
    override val originId: String,
    override val originSeq: Long,
    override val occurredAtUtcMs: Long,
    override val studyZone: String,
    override val offsetMinutes: Int,
    val senseId: String,
    val senseRevision: Int = 1,
    val questionId: String,
    val questionRevision: Int = 1,
    /** Shared preceding channel state; two devices answering the same due item share it. */
    val opportunityId: String? = null,
    val attemptIndex: Int = 1,
    val channel: Channel? = null,
    val exercise: String,
    val purpose: Purpose,
    val hintUsed: Boolean = false,
    val independent: Boolean = true,
    val activeMs: Long = 0,
    val result: AnswerResult,
    val rating: Rating? = null,
    val schedulerConfig: String,
    val scoringVersion: Int = 1,
    val stemId: String? = null,
    val skill: Skill? = null,
    val responseMode: String? = null,
    val attemptToken: String? = null,
    /** When the answer was given, if it was recorded later, such as after the optional rating. */
    val answeredAtUtcMs: Long? = null,
    /** Set only when true, so earlier events keep their exact bytes. The learner marked the choice as a guess. */
    val guessed: Boolean? = null,
    /** Set only when true. The first letters of the word were shown: guided, not unaided, recall. */
    val cued: Boolean? = null,
) : LearningEvent() {
    /** The time retention rules use. */
    val evidenceAtMs: Long get() = answeredAtUtcMs?.coerceAtMost(occurredAtUtcMs) ?: occurredAtUtcMs

    /** A recall that failed even with a hint still shows the word was not remembered. */
    val isHintedFailure: Boolean
        get() = hintUsed && attemptIndex == 1 && purpose != Purpose.PRACTICE &&
            (result == AnswerResult.INCORRECT || result == AnswerResult.DONT_KNOW)

    /** Comprehension questions that test no particular sense carry an empty id and change no sense. */
    override val senseKey: String? get() = senseId.takeIf { it.isNotEmpty() }

    /** Only an unaided first response outside practice counts as evidence. */
    val countsAsEvidence: Boolean
        get() = independent && !hintUsed && attemptIndex == 1 && result.isScored && purpose != Purpose.PRACTICE
}

/** The exercise name of an answer that judged a learner's own sentence. */
const val SENTENCE_CHECK = "sentence_check"

@Serializable
@SerialName("sense_introduced")
data class SenseIntroduced(
    override val schema: Int = 1,
    override val eventId: String,
    override val learnerId: String,
    override val originId: String,
    override val originSeq: Long,
    override val occurredAtUtcMs: Long,
    override val studyZone: String,
    override val offsetMinutes: Int,
    val senseId: String,
    val senseRevision: Int = 1,
) : LearningEvent() {
    override val senseKey: String get() = senseId
}

/** The definition was seen outside a lesson, so a blind baseline check must wait. */
@Serializable
@SerialName("sense_exposed")
data class SenseExposed(
    override val schema: Int = 1,
    override val eventId: String,
    override val learnerId: String,
    override val originId: String,
    override val originSeq: Long,
    override val occurredAtUtcMs: Long,
    override val studyZone: String,
    override val offsetMinutes: Int,
    val senseId: String,
) : LearningEvent() {
    override val senseKey: String get() = senseId
}

/** "I already know this" is only a request for a blind check; it is never success by itself. */
@Serializable
@SerialName("knowledge_claimed")
data class KnowledgeClaimed(
    override val schema: Int = 1,
    override val eventId: String,
    override val learnerId: String,
    override val originId: String,
    override val originSeq: Long,
    override val occurredAtUtcMs: Long,
    override val studyZone: String,
    override val offsetMinutes: Int,
    val senseId: String,
) : LearningEvent() {
    override val senseKey: String get() = senseId
}

@Serializable
@SerialName("sense_saved")
data class SenseSaved(
    override val schema: Int = 1,
    override val eventId: String,
    override val learnerId: String,
    override val originId: String,
    override val originSeq: Long,
    override val occurredAtUtcMs: Long,
    override val studyZone: String,
    override val offsetMinutes: Int,
    val senseId: String,
    val saved: Boolean,
) : LearningEvent() {
    override val senseKey: String get() = senseId
}

/** A defective or disputed question: every attempt on it stops counting. */
@Serializable
@SerialName("item_invalidated")
data class ItemInvalidated(
    override val schema: Int = 1,
    override val eventId: String,
    override val learnerId: String,
    override val originId: String,
    override val originSeq: Long,
    override val occurredAtUtcMs: Long,
    override val studyZone: String,
    override val offsetMinutes: Int,
    val questionId: String,
    val questionRevision: Int,
    val reason: String,
) : LearningEvent()

@Serializable
@SerialName("goal_set")
data class GoalSet(
    override val schema: Int = 1,
    override val eventId: String,
    override val learnerId: String,
    override val originId: String,
    override val originSeq: Long,
    override val occurredAtUtcMs: Long,
    override val studyZone: String,
    override val offsetMinutes: Int,
    val goal: GoalSpec,
    /** Revisions this one replaces, used to detect concurrent edits. */
    val supersedes: List<String> = emptyList(),
) : LearningEvent()

/** Foreground study time. Overlapping segments are merged, never added twice. */
@Serializable
@SerialName("study_interval")
data class StudyInterval(
    override val schema: Int = 1,
    override val eventId: String,
    override val learnerId: String,
    override val originId: String,
    override val originSeq: Long,
    override val occurredAtUtcMs: Long,
    override val studyZone: String,
    override val offsetMinutes: Int,
    val startUtcMs: Long,
    val endUtcMs: Long,
) : LearningEvent()

/** Open production is formative: the text stays off the record and nothing is scored automatically. */
@Serializable
@SerialName("production_recorded")
data class ProductionRecorded(
    override val schema: Int = 1,
    override val eventId: String,
    override val learnerId: String,
    override val originId: String,
    override val originSeq: Long,
    override val occurredAtUtcMs: Long,
    override val studyZone: String,
    override val offsetMinutes: Int,
    val questionId: String,
    val exercise: String,
    val senseIds: List<String>,
    val spoken: Boolean = false,
    val activeMs: Long = 0,
) : LearningEvent()

/** Personal word lists. Removal names the additions it saw, so a concurrent add survives. */
@Serializable
@SerialName("membership_added")
data class MembershipAdded(
    override val schema: Int = 1,
    override val eventId: String,
    override val learnerId: String,
    override val originId: String,
    override val originSeq: Long,
    override val occurredAtUtcMs: Long,
    override val studyZone: String,
    override val offsetMinutes: Int,
    val collectionId: String,
    val collectionTitle: String,
    val ref: String,
    val position: Int,
    val chapter: String? = null,
    val originalLine: Int? = null,
) : LearningEvent()

@Serializable
@SerialName("membership_removed")
data class MembershipRemoved(
    override val schema: Int = 1,
    override val eventId: String,
    override val learnerId: String,
    override val originId: String,
    override val originSeq: Long,
    override val occurredAtUtcMs: Long,
    override val studyZone: String,
    override val offsetMinutes: Int,
    val collectionId: String,
    val observedAdditions: List<String>,
) : LearningEvent()

/** A private, user-owned entry for a word that no public record matched. */
@Serializable
@SerialName("personal_entry_saved")
data class PersonalEntrySaved(
    override val schema: Int = 1,
    override val eventId: String,
    override val learnerId: String,
    override val originId: String,
    override val originSeq: Long,
    override val occurredAtUtcMs: Long,
    override val studyZone: String,
    override val offsetMinutes: Int,
    val entryId: String,
    val lemma: String,
    val pos: String? = null,
    val gloss: String? = null,
    val example: String? = null,
    val source: String? = null,
    /** A second sentence kept back for the delayed check. */
    val checkExample: String? = null,
    /** The learner checked the meaning, so questions about it may be scored. */
    val reviewed: Boolean = false,
) : LearningEvent()

/** Tombstone for deleted personal data, so an old transfer cannot resurrect it. */
@Serializable
@SerialName("data_erased")
data class DataErased(
    override val schema: Int = 1,
    override val eventId: String,
    override val learnerId: String,
    override val originId: String,
    override val originSeq: Long,
    override val occurredAtUtcMs: Long,
    override val studyZone: String,
    override val offsetMinutes: Int,
    val kind: String,
    val ids: List<String>,
) : LearningEvent()

/**
 * The learner confirmed that histories started separately are one person's. Events keep the learner id they
 * were recorded with; [zone] becomes the single study-day zone of the combined history.
 */
@Serializable
@SerialName("learner_linked")
data class LearnerLinked(
    override val schema: Int = 1,
    override val eventId: String,
    override val learnerId: String,
    override val originId: String,
    override val originSeq: Long,
    override val occurredAtUtcMs: Long,
    override val studyZone: String,
    override val offsetMinutes: Int,
    val learnerIds: List<String>,
    val zone: String,
) : LearningEvent()

/** Encoding, canonical form and digests shared by storage, export and merge. */
object EventCodec {
    val json: Json = Json {
        namingStrategy = JsonNamingStrategy.SnakeCase
        classDiscriminator = "type"
        encodeDefaults = true
        explicitNulls = false
        ignoreUnknownKeys = false
    }

    fun encode(event: LearningEvent): String = canonical(json.encodeToJsonElement(LearningEvent.serializer(), event))

    fun decode(text: String): LearningEvent = json.decodeFromString(LearningEvent.serializer(), text)

    fun digest(event: LearningEvent): String = sha256(encode(event))

    fun typeOf(event: LearningEvent): String =
        (json.encodeToJsonElement(LearningEvent.serializer(), event) as JsonObject)
            .getValue("type").toString().trim('"')

    /** Sorted object keys and no insignificant whitespace, so equal content has equal bytes. */
    fun canonical(element: JsonElement): String = buildString { write(element) }

    private fun StringBuilder.write(element: JsonElement) {
        when (element) {
            is JsonObject -> {
                append('{')
                element.keys.sorted().forEachIndexed { index, key ->
                    if (index > 0) append(',')
                    append(Json.encodeToString(kotlinx.serialization.serializer<String>(), key)).append(':')
                    write(element.getValue(key))
                }
                append('}')
            }
            is JsonArray -> {
                append('[')
                element.forEachIndexed { index, item ->
                    if (index > 0) append(',')
                    write(item)
                }
                append(']')
            }
            else -> append(element.toString())
        }
    }

    fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
