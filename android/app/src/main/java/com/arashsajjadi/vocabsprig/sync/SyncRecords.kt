@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package com.arashsajjadi.vocabsprig.sync

import com.arashsajjadi.vocabsprig.data.learner.ConversationEntity
import com.arashsajjadi.vocabsprig.data.learner.MessageEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNamingStrategy

/*
 * Rows that travel beside the events. Their own classes keep the file format apart from the database. Own
 * words and lists are events, so their rows are rebuilt rather than sent.
 */

internal val recordJson = Json {
    namingStrategy = JsonNamingStrategy.SnakeCase
    encodeDefaults = true
    explicitNulls = false
    ignoreUnknownKeys = true
}

@Serializable
data class MilestoneRecord(val key: String, val achievedAt: Long)

@Serializable
data class ConversationRecord(
    val id: String,
    val senseId: String? = null,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
) {
    fun toEntity() = ConversationEntity(id, senseId, title, createdAt, updatedAt)

    companion object {
        fun of(e: ConversationEntity) = ConversationRecord(e.id, e.senseId, e.title, e.createdAt, e.updatedAt)
    }
}

@Serializable
data class MessageRecord(
    val id: String,
    val conversationId: String,
    val role: String,
    val text: String,
    val createdAt: Long,
    val modelRevision: String? = null,
    val promptVersion: String? = null,
    val flagged: Boolean = false,
    val hidden: Boolean = false,
) {
    fun toEntity() = MessageEntity(id, conversationId, role, text, createdAt, modelRevision, promptVersion, flagged, hidden)

    companion object {
        fun of(e: MessageEntity) = MessageRecord(
            e.id, e.conversationId, e.role, e.text, e.createdAt, e.modelRevision, e.promptVersion, e.flagged, e.hidden,
        )
    }
}
