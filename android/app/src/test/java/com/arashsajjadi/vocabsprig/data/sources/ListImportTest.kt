package com.arashsajjadi.vocabsprig.data.sources

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.data.AppClock
import com.arashsajjadi.vocabsprig.data.content.ContentRepository
import com.arashsajjadi.vocabsprig.data.content.Sense
import com.arashsajjadi.vocabsprig.data.learner.LearnerDatabase
import com.arashsajjadi.vocabsprig.data.learner.LearnerStore
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.session.ItemView
import com.arashsajjadi.vocabsprig.session.SessionEngine
import com.arashsajjadi.vocabsprig.session.SessionRequest
import com.arashsajjadi.vocabsprig.session.StartResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.File
import java.time.ZoneId

/** Word-list import against the packaged catalogue, including the A03 reconciliation fixture. */
@RunWith(RobolectricTestRunner::class)
class ListImportTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val clock = object : AppClock {
        var now = 1_800_000_000_000L
        override fun nowMs() = now
        override fun zone(): ZoneId = ZoneId.of("America/Regina")
    }
    private lateinit var db: LearnerDatabase
    private lateinit var store: LearnerStore
    private lateinit var content: ContentRepository
    private lateinit var repository: SourceRepository
    private val staging = ImportStaging(File(context.noBackupFilesDir, "import-test"))

    @Before
    fun open() {
        db = Room.inMemoryDatabaseBuilder(context, LearnerDatabase::class.java).allowMainThreadQueries().build()
        store = LearnerStore(db, clock)
        content = ContentRepository(context, db.dao(), db.sources())
        repository = SourceRepository(db, store, content, clock, { TrustList.EMPTY }, { Long.MAX_VALUE })
        staging.discard()
    }

    @After
    fun close() = db.close()

    private class Fixture(val csv: ByteArray, val ambiguous: List<String>)

    /** 460 single matches, 18 duplicates, 16 ambiguous and 10 unmatched rows. */
    private suspend fun fixture(): Fixture {
        val senses: List<Sense> = content.catalogueWords()
        val lemmas = senses.map { it.lemma }.distinctBy { it.lowercase() }.sorted()
        val single = mutableListOf<String>()
        val ambiguous = mutableListOf<String>()
        val claimed = mutableSetOf<String>()
        for (lemma in lemmas) {
            val matches = content.matches(lemma)
            if (matches.size == 1 && single.size < 460 && claimed.add(matches.single().id)) single += lemma
            if (matches.size > 1 && ambiguous.size < 16) ambiguous += lemma
        }
        assertEquals(460, single.size)
        assertEquals(16, ambiguous.size)
        assertTrue("phrases are included", single.count { ' ' in it } >= 3)

        val rows = mutableListOf<String>()
        single.forEachIndexed { index, word ->
            val hint = if (index % 50 == 0) "\"a meaning, with a comma and \"\"quotes\"\"\"" else ""
            rows += "${csvCell(word)},$hint"
        }
        ambiguous.forEach { rows += "${csvCell(it)}," }
        (1..10).forEach { rows += "zyxwvut${"abcdefghij"[it - 1]}," }
        // Exact repeats, different capitals and extra spaces are all the same word again.
        single.subList(0, 6).forEach { rows += "${csvCell(it)}," }
        single.subList(6, 12).forEach { rows += "${csvCell(it.uppercase())}," }
        single.subList(12, 18).forEach { rows += "\"  $it  \"," }
        // Fix the order within the file so duplicates follow their first appearance.
        val text = "\uFEFFword,meaning\r\n" + rows.joinToString("\r\n") + "\r\n"
        assertEquals(504, rows.size)
        return Fixture(text.toByteArray(Charsets.UTF_8), ambiguous)
    }

    private fun csvCell(value: String) = if (',' in value || '"' in value) "\"${value.replace("\"", "\"\"")}\"" else value

    private suspend fun untouched() {
        assertEquals(0, db.dao().eventCount())
        assertTrue(db.sources().sources().isEmpty())
        assertTrue(db.dao().allOverlaySenses().isEmpty())
        assertTrue(db.dao().memberships().isEmpty())
    }

    @Test
    fun threeOverlappingSourcesKeepEveryMembershipAndCountEachMeaningOnce() = runBlocking {
        val starter = content.collectionSenseIds("starter-flood")
        val words = content.catalogueWords().associateBy { it.id }
        val shared = starter.first { content.matches(words.getValue(it).lemma).size == 1 }
        val lemma = words.getValue(shared).lemma
        val twoMeanings = content.catalogueWords().groupBy { it.lemma }.entries
            .first { (word, senses) -> senses.size > 1 && content.matches(word).size > 1 }
        suspend fun import(title: String, rows: String, choose: Boolean = false): String {
            val csv = "word,meaning\r\n$rows".toByteArray()
            var preview = repository.preview(csv, ListFormat.CSV)
            if (choose) {
                val row = preview.rows.single { it.status == RowStatus.AMBIGUOUS }
                val both = Choice.Use(row.candidates.take(2).map { it.senseId })
                preview = repository.preview(csv, ListFormat.CSV, choices = mapOf(row.line to both))
            }
            return repository.commit(preview, title, originalOrder = true).collectionId
        }
        val first = import("First", "$lemma,\r\n")
        val second = import("Second", "$lemma,\r\n${twoMeanings.key},\r\n", choose = true)

        val lists = listOf("starter-flood", first, second).associateWith { content.collectionSenseIds(it) }
        assertEquals("each source lists the shared meaning", 3, lists.values.count { shared in it })
        assertEquals("two meanings of one word stay two entries", 3, lists.getValue(second).distinct().size)
        val union = lists.values.flatten()
        assertEquals("counted once however many sources name it", union.size - 2, union.distinct().size)
        assertTrue("no copies are made", db.dao().allOverlaySenses().isEmpty())
    }

    @Test
    fun the504RowFixtureReconcilesAndOnlyConfirmingChangesTheLibrary() = runBlocking {
        val fixture = fixture()
        val preview = repository.preview(fixture.csv, ListFormat.CSV)
        assertEquals(ImportCounts(matched = 460, duplicate = 18, ambiguous = 16, invalid = 0, new = 10), preview.counts)
        assertEquals(504, preview.counts.total)
        assertEquals(470, preview.uniqueSenses)
        assertEquals(16, preview.deferred)
        assertTrue(preview.rows.filter { it.status == RowStatus.AMBIGUOUS }.all { it.candidates.size > 1 })
        assertTrue(preview.rows.filter { it.status == RowStatus.AMBIGUOUS }.all { preview.choiceFor(it) == Choice.Later })

        // Cancel: previewing and discarding leaves nothing behind.
        staging.begin(ImportStaging.Session(ImportStaging.Kind.LIST, "504.csv", ListFormat.CSV), ByteArrayInputStream(fixture.csv), 1 shl 22)
        untouched()
        staging.discard()
        assertNull(staging.current())
        untouched()

        // Resume: the staged choices survive a new process.
        val picked = preview.rows.first { it.status == RowStatus.AMBIGUOUS }
        val both = Choice.Use(picked.candidates.take(2).map { it.senseId })
        staging.begin(ImportStaging.Session(ImportStaging.Kind.LIST, "504.csv", ListFormat.CSV), ByteArrayInputStream(fixture.csv), 1 shl 22)
        staging.save(staging.current()!!.copy(title = "Essential words", choices = mapOf(picked.line to both)))
        val resumed = ImportStaging(File(context.noBackupFilesDir, "import-test"))
        val session = resumed.current()!!
        val again = repository.preview(resumed.file.readBytes(), session.format, session.edits, session.choices)
        assertEquals(preview.counts, again.counts)
        assertEquals(both, again.choiceFor(again.rows.first { it.line == picked.line }))
        assertEquals(472, again.uniqueSenses)

        val result = repository.commit(again, session.title, originalOrder = true)
        assertEquals(472, result.words)
        assertEquals(10, result.newEntries)
        assertEquals(15, result.deferred)
        assertEquals(472, content.collectionSenseIds(result.collectionId).size)
        assertEquals("unchecked entries cannot be a goal yet", 462, content.practisableCount(result.collectionId))
        assertEquals("Essential words", content.collections().single { it.id == result.collectionId }.title)
        assertEquals(15, repository.deferred(result.collectionId).size)
        val provisional = db.dao().allOverlaySenses()
        assertEquals(10, provisional.size)
        assertTrue(provisional.all { it.status == "provisional" })
        assertTrue("provisional words are never tested", content.exercisesFor(provisional.first().id).isEmpty())

        // A lesson from the list follows the source order.
        store.setGoal(
            GoalSpec("g", 0, "celpip-general", GoalMetric.RETAINED, 100, 30, 127, StudyDay.of(clock.now, clock.zone()), StudyDay.of(clock.now, clock.zone()) + 29),
        )
        val engine = SessionEngine(store, content, db.dao(), clock)
        val id = (engine.start(SessionRequest(collectionId = result.collectionId)) as StartResult.Started).sessionId
        val first = engine.view(id)!!.item as ItemView.Study
        assertEquals(content.collectionSenseIds(result.collectionId).first(), first.detail.sense.id)
    }

    @Test
    fun corruptOversizedAndEscapingInputsChangeNothing() = runBlocking {
        val good = repository.preview("word\nmitigate\n".toByteArray(), ListFormat.CSV)
        val result = repository.commit(good, "Mine", originalOrder = false)
        val events = db.dao().eventCount()

        fun refused(block: suspend () -> Unit) {
            assertThrows(Exception::class.java) { runBlocking { block() } }
        }
        refused { repository.preview("word\n\"never closed".toByteArray(), ListFormat.CSV) }
        refused { repository.preview(byteArrayOf(0x61, 0xC3.toByte()), ListFormat.TEXT) }
        refused { repository.preview(ByteArray(FormatPolicy().maxListBytes + 1) { 'a'.code.toByte() }, ListFormat.TEXT) }
        refused { staging.begin(ImportStaging.Session(ImportStaging.Kind.LIST, "big"), ByteArrayInputStream(ByteArray(2048)), 1024) }
        assertNull(staging.current())
        val fixtures = File("../../dataset-builder/tests/fixtures/lexpack/invalid")
        for (name in listOf("path_traversal", "absolute_path", "unsupported_schema", "truncated", "digest_mismatch")) {
            refused { repository.inspect(File(fixtures, "$name.lexpack")) }
        }
        refused {
            staging.begin(ImportStaging.Session(ImportStaging.Kind.LIST, "x"), ByteArrayInputStream("a".toByteArray()), 10) {
                throw CancellationException("stop")
            }
        }
        assertNull(staging.current())

        assertEquals(events, db.dao().eventCount())
        assertEquals(listOf("vs.s.000001"), content.collectionSenseIds(result.collectionId))
        assertTrue(db.dao().packages().isEmpty())
    }

    @Test
    fun aVerbRowAndAPhrasalVerbSenseMatchEitherWay() = runBlocking {
        suspend fun status(line: String, pos: String) = ImportPlanner.plan(
            WordLists.parse("word,pos\n$line\n".toByteArray(), ListFormat.CSV),
            emptyMap(),
            { term -> listOf(Sense("x", 1, term, pos, "phrase", "meaning", null, null, null, null, null, emptyList(), emptyList(), true, "Pack", false)) },
        ).single()

        assertEquals(RowStatus.MATCHED, status("carry out,phrasal verb", "verb").status)
        assertEquals(RowStatus.MATCHED, status("carry out,verb", "phrasal verb").status)
        assertEquals(RowStatus.NEW, status("carry out,noun", "verb").status)
        assertEquals(false, status("carry out,verb", "verb").candidates.single().practisable)
    }

    @Test
    fun ownCollectionsAndEntriesCanBeChangedAndDeleted() = runBlocking {
        val first = repository.createCollection("One")
        clock.now += 1_000
        val second = repository.createCollection("Two")
        val entry = repository.addEntry(first, "quorvex", "n.", "a made-up tool")
        repository.addSense(first, "vs.s.000001")
        repository.addSense(first, "vs.s.000001")
        repository.addSense(second, entry)
        assertEquals(listOf(entry, "vs.s.000001"), content.collectionSenseIds(first))
        assertEquals(listOf("One", "Two"), repository.collections().map { it.title })

        repository.saveEntry(entry, EntryDraft(" quorvex ", "N", "a made-up tool", "The quorvex is sharp.", null, reviewed = true))
        assertEquals("noun", content.senses(listOf(entry)).getValue(entry).pos)
        assertTrue(content.exercisesFor(entry).isNotEmpty())
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repository.saveEntry(entry, EntryDraft("quorvex", null, null, null, null, reviewed = true)) }
        }

        repository.removeWord(first, "vs.s.000001")
        repository.removeCollection(first, deleteOwnEntries = true)
        assertEquals("still in the other list", listOf(entry), content.collectionSenseIds(second))
        assertEquals(listOf("Two"), repository.collections().map { it.title })

        repository.deleteEntry(entry)
        assertTrue(content.collectionSenseIds(second).isEmpty())
        assertNull(repository.entry(entry))
        assertTrue(content.matches("quorvex").isEmpty())
        assertTrue(content.exercisesFor(entry).isEmpty())
    }

    @Test
    fun editsDuplicatesAndDeferredRowsBehaveAsShown() = runBlocking {
        val list = "word,meaning\nmitigate,\nmitigates,\nbad<b>row</b>,\naddress,\nquorvex,a made-up tool\n"
        var preview = repository.preview(list.toByteArray(), ListFormat.CSV)
        assertEquals(ImportCounts(matched = 1, duplicate = 1, ambiguous = 1, invalid = 1, new = 1), preview.counts)
        assertEquals(2, preview.rows[1].duplicateOf)

        preview = repository.preview(
            list.toByteArray(), ListFormat.CSV,
            edits = mapOf(preview.rows[2].line to RowEdit("drainage")),
        )
        assertEquals(RowStatus.MATCHED, preview.rows[2].status)

        val result = repository.commit(preview.choose(preview.rows[4].line, Choice.Exclude), "  ", originalOrder = true)
        assertEquals(2, result.words)
        assertEquals("My words", content.collections().single { it.id == result.collectionId }.title)
        val deferred = repository.deferred(result.collectionId).single()
        assertEquals("address", deferred.term)

        val senses = content.matches(deferred.term)
        repository.resolve(deferred, Choice.Use(listOf(senses.first().id)))
        assertTrue(repository.deferred(result.collectionId).isEmpty())
        assertEquals(3, content.collectionSenseIds(result.collectionId).size)
    }
}
