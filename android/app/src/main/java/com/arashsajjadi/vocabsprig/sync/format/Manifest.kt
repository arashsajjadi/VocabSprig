@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package com.arashsajjadi.vocabsprig.sync.format

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNamingStrategy

/** Sequence ranges per origin, as [first, last] pairs: what a device holds, lacks or sent. */
typealias WireRanges = Map<String, List<List<Long>>>

@Serializable
data class Section(val name: String, val records: Int, val bytes: Long, val sha256: String)

/** A public package the history refers to, so the other side can say what is missing. */
@Serializable
data class PackageRef(val id: String, val revision: String, val title: String)

/**
 * What is inside a progress or backup file and who made it. It is written after the sections it describes
 * and travels inside the encrypted part, so none of it is visible without the key.
 */
@Serializable
data class Manifest(
    val format: String,
    val formatVersion: Int,
    val exportId: String,
    val createdAt: Long,
    val appVersion: String,
    val contentVersion: String,
    val eventSchema: Int,
    val databaseSchema: Int,
    /** Every learner identity this history is known by. */
    val learnerIds: List<String>,
    val studyZone: String,
    val originId: String,
    val alias: String,
    val schedulers: List<String> = emptyList(),
    /** Device names by origin id. Names are labels only; ids never come from them. */
    val aliases: Map<String, String> = emptyMap(),
    /** Everything the sender holds: this acknowledges what it has received. */
    val received: WireRanges = emptyMap(),
    /** Gaps the sender knows about and would like filled. */
    val requested: WireRanges = emptyMap(),
    val included: WireRanges = emptyMap(),
    val packages: List<PackageRef> = emptyList(),
    /** Tables a backup leaves out by choice; restoring it keeps whatever the device has in them. */
    val omitted: List<String> = emptyList(),
    val sections: List<Section> = emptyList(),
) {
    companion object {
        val json = Json {
            namingStrategy = JsonNamingStrategy.SnakeCase
            encodeDefaults = true
            ignoreUnknownKeys = true
        }
    }
}

/** The only entry names a file may contain. Nothing is ever written to a path taken from a file. */
object SectionNames {
    const val MANIFEST = "manifest.json"
    const val EVENTS = "events.jsonl"
    const val COLLECTIONS = "collections.jsonl"
    const val GOALS = "goals.jsonl"
    const val MILESTONES = "milestones.jsonl"
    const val CONVERSATIONS = "conversations.jsonl"
    const val MESSAGES = "messages.jsonl"
    const val DATABASE = "learner.db"
    const val PREFERENCES = "preferences.json"

    val SYNC = setOf(EVENTS, COLLECTIONS, GOALS, MILESTONES, CONVERSATIONS, MESSAGES)
    val BACKUP = setOf(DATABASE, PREFERENCES)
}
