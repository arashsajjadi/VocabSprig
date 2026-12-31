package com.arashsajjadi.vocabsprig.data.sources

import com.arashsajjadi.vocabsprig.data.AppClock
import com.arashsajjadi.vocabsprig.data.IdSource
import com.arashsajjadi.vocabsprig.data.content.ContentRepository
import com.arashsajjadi.vocabsprig.data.content.Sense
import com.arashsajjadi.vocabsprig.data.learner.DeferredRowEntity
import com.arashsajjadi.vocabsprig.data.learner.EventStamp
import com.arashsajjadi.vocabsprig.data.learner.InstalledPackageEntity
import com.arashsajjadi.vocabsprig.data.learner.LearnerDatabase
import com.arashsajjadi.vocabsprig.data.learner.LearnerStore
import com.arashsajjadi.vocabsprig.data.learner.LearningSourceEntity
import com.arashsajjadi.vocabsprig.learning.DataErased
import com.arashsajjadi.vocabsprig.learning.EventCodec
import com.arashsajjadi.vocabsprig.learning.LearningEvent
import com.arashsajjadi.vocabsprig.learning.MembershipAdded
import com.arashsajjadi.vocabsprig.learning.MembershipRemoved
import com.arashsajjadi.vocabsprig.learning.PersonalEntrySaved
import com.arashsajjadi.vocabsprig.learning.Projector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

data class CommitResult(
    val collectionId: String,
    val words: Int,
    val newEntries: Int,
    val deferred: Int,
    val excluded: Int,
)

/** A list, collection or package collection as shown under "My sources". */
data class SourceCollection(
    val id: String,
    val title: String,
    /** word_list, manual or package. */
    val kind: String,
    val words: Int,
    val deferred: Int,
    val originalOrder: Boolean,
    val packageId: String?,
)

data class EntryDraft(
    val lemma: String,
    val pos: String?,
    val gloss: String?,
    val example: String?,
    val checkExample: String?,
    val reviewed: Boolean,
)

/**
 * Everything that adds, lists and removes learning sources. Personal lists are recorded as events, so they
 * travel with the learner's history; package content stays replaceable.
 */
class SourceRepository(
    private val db: LearnerDatabase,
    private val store: LearnerStore,
    private val content: ContentRepository,
    private val clock: AppClock,
    private val trust: () -> TrustList,
    private val freeBytes: () -> Long,
    private val ids: IdSource = IdSource.RANDOM,
    private val policy: FormatPolicy = FormatPolicy(),
) {
    private val dao get() = db.dao()
    private val sources get() = db.sources()
    private val installer get() = LexpackInstaller(db, clock, policy, freeBytes)

    val limits: FormatPolicy get() = policy

    // Word lists

    /** Reads and matches a list. Writes nothing. */
    suspend fun preview(
        bytes: ByteArray,
        format: ListFormat,
        edits: Map<Int, RowEdit> = emptyMap(),
        choices: Map<Int, Choice> = emptyMap(),
        progress: (Float) -> Unit = {},
    ): ImportPreview = withContext(Dispatchers.Default) {
        val context = currentCoroutineContext()
        val list = WordLists.parse(bytes, format, policy)
        val rows = ImportPlanner.plan(list, edits, { term -> context.ensureActive(); content.matches(term) }, policy, progress)
        ImportPreview(rows, choices)
    }

    /** Creates the list in one transaction: all of it or nothing. */
    suspend fun commit(preview: ImportPreview, title: String, originalOrder: Boolean): CommitResult {
        val name = cleanTitle(title)
        val collectionId = SourceIds.local(ids.next())
        val drafts = mutableListOf<(EventStamp) -> LearningEvent>()
        val entries = HashMap<String, String>()
        val deferred = mutableListOf<DeferredRowEntity>()
        val senses = mutableSetOf<String>()
        var excluded = 0
        val hints = preview.rows.filter { it.hint != null }.associate { ImportPreview.entryKey(it) to it.hint }

        for (row in preview.rows) {
            val refs = when (val choice = preview.choiceFor(row)) {
                is Choice.Use -> choice.senseIds
                Choice.NewEntry -> {
                    val key = ImportPreview.entryKey(row)
                    listOf(
                        entries.getOrPut(key) {
                            val entryId = SourceIds.local(ids.next())
                            drafts += entryEvent(
                                entryId,
                                EntryDraft(row.term, row.pos, hints[key], null, null, reviewed = false),
                                row.source ?: name,
                            )
                            entryId
                        },
                    )
                }
                Choice.Later -> {
                    if (row.status != RowStatus.DUPLICATE) {
                        deferred += DeferredRowEntity(collectionId, row.line, row.term, row.pos, row.hint, row.chapter, row.position)
                    }
                    emptyList()
                }
                Choice.Exclude -> {
                    excluded++
                    emptyList()
                }
            }
            refs.forEach { ref ->
                senses += ref
                drafts += membership(collectionId, name, ref, row.position, row.chapter, row.line)
            }
        }
        require(senses.isNotEmpty() || deferred.isNotEmpty()) { "Every row is excluded, so there is nothing to add." }
        store.appendAll(drafts) {
            sources.saveSource(
                LearningSourceEntity(collectionId, name, WORD_LIST, null, originalOrder, clock.nowMs(), description = null),
            )
            sources.saveDeferred(deferred)
        }
        return CommitResult(collectionId, senses.size, entries.size, deferred.size, excluded)
    }

    // Packages

    suspend fun inspect(file: File, progress: (Float) -> Unit = {}): PackSummary = withContext(Dispatchers.IO) {
        val context = currentCoroutineContext()
        val catalogue = content.catalogueWords().associate { it.id to CatalogueWord(it.lemma, it.pos) }
        LexpackValidator(policy, catalogue, trust()).validate(file, { context.ensureActive() }, progress)
    }

    suspend fun install(
        file: File,
        summary: PackSummary,
        originalOrder: Boolean = true,
        progress: (Float) -> Unit = {},
    ): InstallResult = withContext(Dispatchers.IO) { installer.install(file, summary, progress, originalOrder) }

    suspend fun packages(): List<InstalledPackageEntity> = dao.packages()

    /** Returns how many studied words stay behind so their reviews keep working. */
    suspend fun removePackage(packageId: String): Int = installer.remove(packageId)

    // Collections

    suspend fun collections(): List<SourceCollection> {
        val local = sources.sources().associateBy { it.collectionId }
        return content.collections().filter { it.sourceId == OWN }.map { collection ->
            val source = local[collection.id]
            SourceCollection(
                id = collection.id,
                title = collection.title,
                kind = source?.kind ?: WORD_LIST,
                words = content.senses(content.collectionSenseIds(collection.id)).size,
                deferred = sources.deferred(collection.id).size,
                originalOrder = source?.originalOrder ?: true,
                packageId = source?.packageId,
            )
        }
    }

    suspend fun words(collectionId: String): List<Sense> {
        val ids = content.collectionSenseIds(collectionId)
        val senses = content.senses(ids)
        return ids.mapNotNull(senses::get)
    }

    suspend fun createCollection(title: String): String {
        val collectionId = SourceIds.local(ids.next())
        sources.saveSource(
            LearningSourceEntity(collectionId, cleanTitle(title), MANUAL, null, originalOrder = true, clock.nowMs(), null),
        )
        return collectionId
    }

    suspend fun addSense(collectionId: String, senseId: String) {
        if (senseId in content.collectionSenseIds(collectionId)) return
        store.appendAll(listOf(membership(collectionId, title(collectionId), senseId, nextPosition(collectionId), null, null)))
    }

    /** Adds a word of the learner's own to a list, to be reviewed before it is tested. */
    suspend fun addEntry(collectionId: String, term: String, pos: String?, hint: String?): String {
        val word = Terms.clean(term)
        val meaning = hint?.let(Terms::clean)?.ifEmpty { null }
        WordLists.problem(word, meaning, policy)?.let { throw IllegalArgumentException("The word $it.") }
        val entryId = SourceIds.local(ids.next())
        val title = title(collectionId)
        store.appendAll(
            listOf(
                entryEvent(entryId, EntryDraft(word, pos, meaning, null, null, reviewed = false), title),
                membership(collectionId, title, entryId, nextPosition(collectionId), null, null),
            ),
        )
        return entryId
    }

    /** Only the learner's own lists can lose single words; package collections follow their package. */
    suspend fun removeWord(collectionId: String, ref: String) {
        val additions = dao.memberships().filter { it.collectionId == collectionId && it.ref == ref }.map { it.additionId }
        if (additions.isNotEmpty()) store.appendAll(listOf(removal(collectionId, additions)))
    }

    /**
     * Removes a collection and its memberships; study history is kept. With [deleteOwnEntries], the learner's
     * own entries that are in no other collection are deleted too.
     */
    suspend fun removeCollection(collectionId: String, deleteOwnEntries: Boolean) {
        val memberships = dao.memberships()
        val mine = memberships.filter { it.collectionId == collectionId }
        val drafts = mutableListOf<(EventStamp) -> LearningEvent>()
        if (mine.isNotEmpty()) drafts += removal(collectionId, mine.map { it.additionId })
        if (deleteOwnEntries) {
            val elsewhere = memberships.filter { it.collectionId != collectionId }.mapTo(HashSet()) { it.ref }
            val own = mine.map { it.ref }.filter { it.startsWith(SourceIds.LOCAL_PREFIX) && it !in elsewhere }.distinct()
            if (own.isNotEmpty()) drafts += erasure("personal_entry", own)
        }
        store.appendAll(drafts) {
            sources.deleteItems(collectionId)
            sources.deleteAllDeferred(collectionId)
            sources.deleteSource(collectionId)
        }
    }

    suspend fun setOrder(collectionId: String, originalOrder: Boolean) {
        if (sources.source(collectionId) == null) {
            sources.saveSource(
                LearningSourceEntity(collectionId, title(collectionId), WORD_LIST, null, originalOrder, clock.nowMs(), null),
            )
        } else {
            sources.setOrder(collectionId, originalOrder)
        }
    }

    // Personal entries and rows set aside

    suspend fun entry(entryId: String): PersonalEntrySaved? =
        Projector.project(dao.eventJsonOfTypes(listOf("personal_entry_saved", "data_erased")).map(EventCodec::decode))
            .personalEntries[entryId]

    suspend fun saveEntry(entryId: String, draft: EntryDraft) {
        val previous = requireNotNull(entry(entryId)) { "This entry no longer exists." }
        val clean = draft.copy(
            lemma = Terms.clean(draft.lemma),
            pos = draft.pos?.let(Terms::clean)?.ifEmpty { null }?.let { WordLists.posOf(it) ?: Terms.lookupKey(it) },
            gloss = draft.gloss?.let(Terms::clean)?.ifEmpty { null },
            example = draft.example?.let(Terms::clean)?.ifEmpty { null },
            checkExample = draft.checkExample?.let(Terms::clean)?.ifEmpty { null },
        )
        WordLists.problem(clean.lemma, clean.gloss, policy)?.let { throw IllegalArgumentException("The word $it.") }
        listOfNotNull(clean.example, clean.checkExample).forEach {
            require(it.length <= MAX_SENTENCE && '<' !in it) { "Example sentences must be plain text up to $MAX_SENTENCE characters." }
        }
        require(!clean.reviewed || clean.gloss != null) { "Add a meaning before marking the entry as checked." }
        store.appendAll(listOf(entryEvent(entryId, clean, previous.source)))
    }

    /** Deletes one of the learner's own entries and takes it out of every list. Answer history is kept. */
    suspend fun deleteEntry(entryId: String) {
        require(entryId.startsWith(SourceIds.LOCAL_PREFIX)) { "Only your own entries can be deleted." }
        val drafts = dao.memberships().filter { it.ref == entryId }.groupBy { it.collectionId }
            .map { (collectionId, rows) -> removal(collectionId, rows.map { it.additionId }) }
        store.appendAll(drafts + erasure("personal_entry", listOf(entryId)))
    }

    suspend fun deferred(collectionId: String): List<DeferredRowEntity> = sources.deferred(collectionId)

    suspend fun resolve(row: DeferredRowEntity, choice: Choice) {
        if (choice == Choice.Later) return
        val title = title(row.collectionId)
        val drafts = mutableListOf<(EventStamp) -> LearningEvent>()
        val refs = when (choice) {
            is Choice.Use -> choice.senseIds
            Choice.NewEntry -> {
                val entryId = SourceIds.local(ids.next())
                drafts += entryEvent(entryId, EntryDraft(row.term, row.pos, row.hint, null, null, reviewed = false), title)
                listOf(entryId)
            }
            Choice.Exclude, Choice.Later -> emptyList()
        }
        refs.forEach { drafts += membership(row.collectionId, title, it, row.position, row.chapter, row.line) }
        store.appendAll(drafts) { sources.deleteDeferred(row.collectionId, row.line) }
    }

    private suspend fun title(collectionId: String): String =
        sources.source(collectionId)?.title
            ?: dao.memberships().firstOrNull { it.collectionId == collectionId }?.collectionTitle
            ?: error("unknown collection")

    private suspend fun nextPosition(collectionId: String): Int =
        (dao.memberships().filter { it.collectionId == collectionId }.maxOfOrNull { it.position } ?: 0) + 1

    private fun cleanTitle(title: String): String =
        Terms.clean(title.filterNot { Character.isISOControl(it) }).take(MAX_TITLE).ifEmpty { "My words" }

    private fun membership(
        collectionId: String,
        title: String,
        ref: String,
        position: Int,
        chapter: String?,
        line: Int?,
    ): (EventStamp) -> LearningEvent = { e ->
        MembershipAdded(
            eventId = e.eventId, learnerId = e.learnerId, originId = e.originId, originSeq = e.originSeq,
            occurredAtUtcMs = e.atMs, studyZone = e.zone, offsetMinutes = e.offsetMinutes,
            collectionId = collectionId, collectionTitle = title, ref = ref, position = position,
            chapter = chapter, originalLine = line,
        )
    }

    private fun removal(collectionId: String, additions: List<String>): (EventStamp) -> LearningEvent = { e ->
        MembershipRemoved(
            eventId = e.eventId, learnerId = e.learnerId, originId = e.originId, originSeq = e.originSeq,
            occurredAtUtcMs = e.atMs, studyZone = e.zone, offsetMinutes = e.offsetMinutes,
            collectionId = collectionId, observedAdditions = additions,
        )
    }

    private fun erasure(kind: String, erased: List<String>): (EventStamp) -> LearningEvent = { e ->
        DataErased(
            eventId = e.eventId, learnerId = e.learnerId, originId = e.originId, originSeq = e.originSeq,
            occurredAtUtcMs = e.atMs, studyZone = e.zone, offsetMinutes = e.offsetMinutes, kind = kind, ids = erased,
        )
    }

    private fun entryEvent(entryId: String, draft: EntryDraft, source: String?): (EventStamp) -> LearningEvent = { e ->
        PersonalEntrySaved(
            eventId = e.eventId, learnerId = e.learnerId, originId = e.originId, originSeq = e.originSeq,
            occurredAtUtcMs = e.atMs, studyZone = e.zone, offsetMinutes = e.offsetMinutes,
            entryId = entryId, lemma = draft.lemma, pos = draft.pos, gloss = draft.gloss, example = draft.example,
            source = source, checkExample = draft.checkExample, reviewed = draft.reviewed,
        )
    }

    private companion object {
        const val OWN = "personal"
        const val WORD_LIST = "word_list"
        const val MANUAL = "manual"
        const val MAX_TITLE = 80
        const val MAX_SENTENCE = 300
    }
}
