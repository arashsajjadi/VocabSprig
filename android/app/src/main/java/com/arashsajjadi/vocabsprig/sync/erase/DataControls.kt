package com.arashsajjadi.vocabsprig.sync.erase

import com.arashsajjadi.vocabsprig.data.learner.ConversationEntity
import com.arashsajjadi.vocabsprig.data.learner.LearnerDatabase
import com.arashsajjadi.vocabsprig.data.learner.LearnerStore
import com.arashsajjadi.vocabsprig.data.learner.deleteErasedCopies
import com.arashsajjadi.vocabsprig.data.learner.erase
import com.arashsajjadi.vocabsprig.learning.Projector
import com.arashsajjadi.vocabsprig.sync.merge.Erasures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class WordList(val id: String, val title: String, val words: Int)

data class OwnWord(val id: String, val lemma: String)

/**
 * What the learner can delete. Selective deletion leaves a tombstone so other devices delete it too at their
 * next exchange and an old file can't bring it back. Erasing everything clears this device only.
 */
class DataControls(
    private val database: LearnerDatabase,
    private val store: LearnerStore,
    /** Removes keys, settings and transfer files that live outside the database. */
    private val wipeOutside: suspend () -> Unit,
    /** Removes the copy kept for undoing a restore, which still holds what is being deleted. */
    private val discardUndoCopy: () -> Unit,
    /** Asks Android to delete all app data, which also ends the process. */
    private val clearAppData: () -> Boolean,
) {
    private val dao = database.dao()

    suspend fun wordLists(): List<WordList> {
        val filled = dao.memberships().groupBy { it.collectionId }
        // A list can be empty, or hold only rows set aside for later; both still keep the learner's words.
        val others = database.sources().sources().filter { it.packageId == null && it.collectionId !in filled }
        return filled.map { (id, rows) -> WordList(id, rows.first().collectionTitle, rows.map { it.ref }.distinct().size) } +
            others.map { WordList(it.collectionId, it.title, 0) }
    }

    suspend fun ownWords(): List<OwnWord> =
        Projector.project(store.events()).personalEntries.values.map { OwnWord(it.entryId, it.lemma) }
            .sortedBy { it.lemma.lowercase() }

    suspend fun conversations(): List<ConversationEntity> = dao.conversations()

    suspend fun deleteConversations(ids: List<String>) = eraseSelected(Erasures.CONVERSATION, ids)

    suspend fun deleteWordList(id: String) = eraseSelected(Erasures.COLLECTION, listOf(id))

    suspend fun deleteOwnWords(ids: List<String>) = eraseSelected(Erasures.PERSONAL_ENTRY, ids)

    /**
     * Deletes everything this app stored on the device, installed packs included. Files already shared and
     * other devices keep their copies. False means learner data is gone but Android refused to clear the rest.
     */
    suspend fun eraseEverything(): Boolean {
        store.writes.withLock { withContext(Dispatchers.IO) { database.clearAllTables() } }
        wipeOutside()
        return clearAppData()
    }

    private suspend fun eraseSelected(kind: String, ids: List<String>) = store.erase(kind, ids) {
        discardUndoCopy()
        database.deleteErasedCopies(
            Erasures(
                collections = if (kind == Erasures.COLLECTION) ids.toSet() else emptySet(),
                personalEntries = if (kind == Erasures.PERSONAL_ENTRY) ids.toSet() else emptySet(),
                conversations = if (kind == Erasures.CONVERSATION) ids.toSet() else emptySet(),
            ),
        )
    }
}
