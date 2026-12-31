package com.arashsajjadi.vocabsprig.sync.merge

import com.arashsajjadi.vocabsprig.learning.DataErased
import com.arashsajjadi.vocabsprig.learning.LearningEvent
import com.arashsajjadi.vocabsprig.learning.MembershipAdded
import com.arashsajjadi.vocabsprig.learning.PersonalEntrySaved

/** What the learner asked to delete. These tombstones travel with every exchange and are never discarded. */
data class Erasures(
    val collections: Set<String> = emptySet(),
    val personalEntries: Set<String> = emptySet(),
    val conversations: Set<String> = emptySet(),
) {
    operator fun plus(other: Erasures) = Erasures(
        collections + other.collections,
        personalEntries + other.personalEntries,
        conversations + other.conversations,
    )

    /**
     * Removes the private words from an event about deleted data. The event itself stays, so sequence numbers
     * have no holes, and every device scrubs it the same way, so their copies still match.
     */
    fun scrub(event: LearningEvent): LearningEvent = when {
        // Built afresh rather than copied, so a text field added later can't survive deletion.
        event is PersonalEntrySaved && event.entryId in personalEntries -> PersonalEntrySaved(
            schema = event.schema, eventId = event.eventId, learnerId = event.learnerId, originId = event.originId,
            originSeq = event.originSeq, occurredAtUtcMs = event.occurredAtUtcMs, studyZone = event.studyZone,
            offsetMinutes = event.offsetMinutes, entryId = event.entryId, lemma = "",
        )
        event is MembershipAdded && event.collectionId in collections ->
            event.copy(collectionTitle = "", chapter = null)
        else -> event
    }

    companion object {
        const val COLLECTION = "collection"
        const val PERSONAL_ENTRY = "personal_entry"
        const val CONVERSATION = "conversation"

        fun of(events: Iterable<LearningEvent>): Erasures {
            val erased = events.filterIsInstance<DataErased>().groupBy { it.kind }
            fun ids(kind: String) = erased[kind].orEmpty().flatMapTo(mutableSetOf()) { it.ids }
            return Erasures(ids(COLLECTION), ids(PERSONAL_ENTRY), ids(CONVERSATION))
        }
    }
}
