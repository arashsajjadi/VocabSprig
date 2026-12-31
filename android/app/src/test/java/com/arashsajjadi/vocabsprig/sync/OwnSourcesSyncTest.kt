package com.arashsajjadi.vocabsprig.sync

import com.arashsajjadi.vocabsprig.data.content.ContentRepository
import com.arashsajjadi.vocabsprig.data.sources.Choice
import com.arashsajjadi.vocabsprig.data.sources.EntryDraft
import com.arashsajjadi.vocabsprig.data.sources.ListFormat
import com.arashsajjadi.vocabsprig.data.sources.SourceRepository
import com.arashsajjadi.vocabsprig.data.sources.TrustList
import com.arashsajjadi.vocabsprig.learning.MembershipAdded
import com.arashsajjadi.vocabsprig.sync.erase.DataControls
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The learner's own lists and words, made with the Library's calls, across deletion, backup and exchange. */
@RunWith(RobolectricTestRunner::class)
class OwnSourcesSyncTest {
    private val phone = TestDevice("phone", onDisk = true)
    private val tablet = TestDevice("tablet", onDisk = true)

    @After
    fun close() {
        phone.close()
        tablet.close()
    }

    private fun content(device: TestDevice) = ContentRepository(device.context, device.db.dao(), device.db.sources())

    private fun library(device: TestDevice) =
        SourceRepository(device.db, device.store, content(device), device.clock, { TrustList.EMPTY }, { Long.MAX_VALUE })

    private fun controls(device: TestDevice) = DataControls(device.db, device.store, {}, { device.backups.discardSafetyCopy() }) { true }

    private suspend fun history(device: TestDevice) = device.db.dao().allEventJson().joinToString()

    private suspend fun listTitles(device: TestDevice) = library(device).collections().map { it.title }

    @Test
    fun aWordDeletedInTheLibraryLeavesNoTextInHistory() = runBlocking {
        val list = library(phone).createCollection("Workshop")
        val one = library(phone).addEntry(list, "quorvex", "n.", "a made-up tool")
        library(phone).addEntry(list, "blivet", "n.", "another made-up thing")
        phone.store.introduce(one, 1)

        library(phone).deleteEntry(one)
        assertFalse("quorvex" in history(phone))
        assertFalse("a made-up tool" in history(phone))
        assertTrue("blivet" in history(phone))

        library(phone).removeCollection(list, deleteOwnEntries = true)
        assertFalse("blivet" in history(phone))
    }

    @Test
    fun aListDeletedUnderBackupAndEraseGoesFromBothDevices() = runBlocking {
        val list = library(phone).createCollection("Secret trip")
        library(phone).addEntry(list, "quorvex", "n.", "a made-up tool")
        tablet.receive(phone.file())
        library(tablet).setOrder(list, false) // The tablet now keeps its own row for the list.
        assertEquals(listOf("Secret trip"), listTitles(tablet))

        controls(phone).deleteWordList(list)
        assertEquals(emptyList<String>(), listTitles(phone))

        tablet.receive(phone.file())
        assertEquals(emptyList<String>(), listTitles(tablet))
        assertTrue(tablet.db.sources().sources().isEmpty())
        // The learner's own word stays, with the list's name as its source note; the list itself keeps no title.
        val memberships = tablet.store.events().filterIsInstance<MembershipAdded>()
        assertEquals(listOf(""), memberships.map { it.collectionTitle })
    }

    /** How many rows outside the history still hold an entry's words. */
    private fun copies(device: TestDevice, entry: String): Int =
        listOf("overlay_sense" to "id", "overlay_search" to "senseId", "overlay_exercise" to "senseId").sumOf { (table, id) ->
            device.db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM $table WHERE $id = ?", arrayOf<Any?>(entry))
                .use { it.moveToFirst(); it.getInt(0) }
        }

    @Test
    fun aDeletionArrivingByFileOrOutlivingARestoreLeavesNoCopies() = runBlocking {
        val list = library(phone).createCollection("Workshop")
        val entry = library(phone).addEntry(list, "quorvex", "n.", "a made-up tool")
        library(phone).saveEntry(
            entry,
            EntryDraft("quorvex", "n.", "a made-up tool", "The quorvex is sharp.", null, reviewed = true),
        )
        tablet.receive(phone.file())
        assertTrue(copies(tablet, entry) > 2)
        val before = phone.backup()
        library(phone).deleteEntry(entry)

        tablet.receive(phone.file())
        assertEquals(0, copies(tablet, entry))
        assertFalse("quorvex" in history(tablet))

        phone.backups.restore(phone.inspect(before))
        assertEquals(0, copies(phone, entry))
        assertFalse("quorvex" in history(phone))
    }

    @Test
    fun aListHoldingOnlySetAsideRowsCanBeDeleted() = runBlocking {
        val preview = library(phone).preview("word,meaning\naddress,\n".toByteArray(), ListFormat.CSV)
        assertEquals(Choice.Later, preview.choiceFor(preview.rows.single()))
        val list = library(phone).commit(preview, "Later words", originalOrder = true).collectionId

        assertEquals(listOf("Later words"), controls(phone).wordLists().map { it.title })
        controls(phone).deleteWordList(list)
        assertTrue(phone.db.sources().sources().isEmpty())
        assertTrue(phone.db.sources().deferred(list).isEmpty())
    }

    @Test
    fun aBackupCarriesListsSetAsideRowsAndSearchToANewPhone() = runBlocking {
        val preview = library(phone).preview("word,meaning\nquorvex,a made-up tool\naddress,\n".toByteArray(), ListFormat.CSV)
        val list = library(phone).commit(preview, "Workshop", originalOrder = true).collectionId
        val entry = content(phone).collectionSenseIds(list).single()
        phone.store.introduce(entry, 1)
        tablet.missingWords = setOf(entry)

        val staged = tablet.inspect(phone.backup())
        assertEquals("the backup brings its own words", 0, staged.preview.unknownWords)
        tablet.backups.restore(staged)

        assertEquals(listOf("Workshop"), listTitles(tablet))
        assertEquals("address", tablet.db.sources().deferred(list).single().term)
        assertEquals(listOf(entry), content(tablet).matches("quorvex").map { it.id })
    }

    @Test
    fun aProgressFileThatDefinesAWordDoesNotCallItMissing() = runBlocking {
        val list = library(phone).createCollection("Workshop")
        val entry = library(phone).addEntry(list, "quorvex", "n.", "a made-up tool")
        phone.store.introduce(entry, 1)
        tablet.missingWords = setOf(entry)

        assertEquals(0, tablet.engine.preview(tablet.open(phone.file())).unknownWords)
    }

    @Test
    fun aDeletedWordIsNotReportedAsMissing() = runBlocking {
        val list = library(phone).createCollection("Workshop")
        val entry = library(phone).addEntry(list, "quorvex", "n.", "a made-up tool")
        phone.store.introduce(entry, 1)
        library(phone).deleteEntry(entry)
        phone.missingWords = setOf(entry) // Nothing can show it any more.

        assertEquals(0, phone.engine.overview().unknownWords)
        assertEquals(0, tablet.engine.preview(tablet.open(phone.file())).unknownWords)
        tablet.missingWords = setOf(entry)
        assertEquals(0, tablet.inspect(phone.backup()).preview.unknownWords)
    }
}
