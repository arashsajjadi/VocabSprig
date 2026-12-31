package com.arashsajjadi.vocabsprig.tutor

import com.arashsajjadi.vocabsprig.data.AppClock
import com.arashsajjadi.vocabsprig.data.learner.ConversationEntity
import com.arashsajjadi.vocabsprig.data.learner.FlagEntity
import com.arashsajjadi.vocabsprig.data.learner.LearnerStore
import com.arashsajjadi.vocabsprig.data.learner.MessageEntity
import kotlinx.coroutines.sync.withLock
import java.util.UUID

data class SavedMessage(
    val id: String,
    val fromLearner: Boolean,
    val text: String,
    val createdAt: Long,
    /** The model that wrote it; null for the learner and for fixed app messages. */
    val modelId: String? = null,
)

/**
 * Checked sentences in the learner database, one thread per word. They are content, not progress: deletable,
 * synchronised or backed up only when the learner chooses, and never used for scoring.
 */
class ThreadStore(private val store: LearnerStore, private val clock: AppClock) {
    private val dao get() = store.dao

    suspend fun latest(senseId: String?): Pair<String, List<SavedMessage>>? {
        val conversation = dao.conversationFor(senseId) ?: return null
        val messages = dao.messages(conversation.id)
            .map { SavedMessage(it.id, it.role == LEARNER, it.text, it.createdAt, it.modelRevision) }
        return conversation.id to messages
    }

    /** When each word was last practised in a sentence. */
    suspend fun practisedAt(): Map<String, Long> =
        dao.conversations().mapNotNull { c -> c.senseId?.let { it to c.updatedAt } }.toMap()

    suspend fun create(senseId: String?, title: String): String = store.writes.withLock {
        val now = clock.nowMs()
        val id = UUID.randomUUID().toString()
        dao.saveConversation(ConversationEntity(id, senseId, title.take(TITLE_CHARS), now, now))
        id
    }

    suspend fun add(conversationId: String, message: SavedMessage, promptVersion: String?) = store.writes.withLock {
        val conversation = dao.conversation(conversationId) ?: return@withLock
        dao.saveMessage(
            MessageEntity(
                id = message.id,
                conversationId = conversationId,
                role = if (message.fromLearner) LEARNER else TUTOR,
                text = message.text,
                createdAt = message.createdAt,
                modelRevision = message.modelId,
                promptVersion = promptVersion,
                flagged = false,
                hidden = false,
            ),
        )
        dao.saveConversation(conversation.copy(updatedAt = clock.nowMs()))
    }

    /** A local quality report. Nothing is sent anywhere; the flagged answer can also be hidden. */
    suspend fun flag(messageId: String, category: String, hide: Boolean) = store.writes.withLock {
        dao.flagMessage(messageId, hide)
        dao.insertFlag(
            FlagEntity(
                id = UUID.randomUUID().toString(), kind = "ai_response", targetId = messageId, targetRevision = 0,
                category = category, note = null, createdAt = clock.nowMs(),
            ),
        )
    }

    private companion object {
        const val LEARNER = "learner"
        const val TUTOR = "tutor"
        const val TITLE_CHARS = 80
    }
}
