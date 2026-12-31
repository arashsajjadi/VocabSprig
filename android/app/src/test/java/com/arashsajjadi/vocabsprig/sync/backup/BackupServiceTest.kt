package com.arashsajjadi.vocabsprig.sync.backup

import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.data.learner.ConversationEntity
import com.arashsajjadi.vocabsprig.data.learner.FlagEntity
import com.arashsajjadi.vocabsprig.data.learner.Join
import com.arashsajjadi.vocabsprig.data.learner.MessageEntity
import com.arashsajjadi.vocabsprig.data.learner.erase
import com.arashsajjadi.vocabsprig.data.learner.merge
import com.arashsajjadi.vocabsprig.learning.PersonalEntrySaved
import com.arashsajjadi.vocabsprig.sync.Relation
import com.arashsajjadi.vocabsprig.sync.TestDevice
import com.arashsajjadi.vocabsprig.sync.erase.DataControls
import com.arashsajjadi.vocabsprig.sync.format.ArchiveWriter
import com.arashsajjadi.vocabsprig.sync.format.Manifest
import com.arashsajjadi.vocabsprig.sync.format.RecoveryKey
import com.arashsajjadi.vocabsprig.sync.format.SectionNames
import com.arashsajjadi.vocabsprig.sync.format.TransferCrypto
import com.arashsajjadi.vocabsprig.sync.format.TransferException
import com.arashsajjadi.vocabsprig.sync.format.TransferHeader
import com.arashsajjadi.vocabsprig.sync.format.TransferKind
import com.arashsajjadi.vocabsprig.sync.merge.Erasures
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
class BackupServiceTest {
    private val devices = mutableListOf<TestDevice>()

    private fun device(name: String) = TestDevice(name, onDisk = true).also { devices += it }

    @After
    fun close() = devices.forEach { it.close() }

    private suspend fun TestDevice.studied(vararg senses: String): TestDevice {
        goal(100)
        for ((day, sense) in senses.withIndex()) {
            clock.at(day + 2)
            store.introduce(sense, 1)
            clock.at(day + 2, 11)
            answer(sense)
        }
        return this
    }

    private fun staging(device: TestDevice) =
        File(device.context.noBackupFilesDir, "sync/staging").walk().filter { it.isFile }.toList()

    @Test
    fun aRestoreOnANewDeviceBringsEverythingUnderANewOrigin() = runBlocking {
        val phone = device("phone").studied("a", "b")
        phone.settings = phone.settings.copy(
            theme = ThemeMode.DARK, voiceName = "phone-voice", remindersEnabled = true, wakeMinute = 300,
        )
        phone.db.dao().saveConversation(ConversationEntity("chat", null, "Tutor", 1, 2))
        // Committed rows still in the write-ahead log must be part of the copy.
        val mode = phone.db.openHelper.writableDatabase.query("PRAGMA journal_mode").use { it.moveToFirst(); it.getString(0) }
        assertEquals("wal", mode.lowercase())

        val tablet = device("tablet")
        tablet.settings = tablet.settings.copy(voiceName = "tablet-voice")
        tablet.engine.rename("Kitchen tablet")
        val staged = tablet.inspect(phone.backup())
        with(staged.preview) {
            assertEquals("Phone phone", alias)
            assertEquals(2, words)
            assertEquals(5, events)
            assertEquals(1, conversations)
            assertEquals(0, onlyHere)
            assertTrue(remindersWereOn)
            assertFalse(differentHistory)
        }
        val result = tablet.backups.restore(staged)

        assertEquals(2, result.words)
        assertTrue(result.askAboutReminders)
        assertFalse("reminders wait for an answer", tablet.settings.remindersEnabled)
        assertEquals(ThemeMode.DARK, tablet.settings.theme)
        assertEquals(300, tablet.settings.wakeMinute)
        assertEquals("the voice belongs to the device", "tablet-voice", tablet.settings.voiceName)
        assertTrue(tablet.settings.onboarded)
        assertEquals(phone.canonical()["senses"], tablet.canonical()["senses"])
        assertEquals(phone.canonical()["events"], tablet.canonical()["events"])
        assertEquals(phone.canonical()["attempts"], tablet.canonical()["attempts"])
        assertEquals(phone.canonical()["learner"], tablet.canonical()["learner"])
        assertEquals(1, tablet.db.dao().conversations().size)
        assertEquals("Kitchen tablet", tablet.engine.deviceName())
        val origin = tablet.db.dao().currentDevice()!!.originId
        assertNotEquals(phone.db.dao().currentDevice()!!.originId, origin)
        assertTrue(staging(tablet).isEmpty())

        // Both keep studying; the restored copy never collides with the original.
        phone.clock.at(10)
        phone.answer("a")
        tablet.clock.at(11)
        tablet.answer("b")
        val back = phone.receive(tablet.file())
        assertEquals(1, back.added)
        assertEquals(0, back.conflicts)
        tablet.receive(phone.file())
        phone.clock.at(12)
        tablet.clock.at(12)
        assertEquals(phone.canonical()["senses"], tablet.canonical()["senses"])
        assertEquals(phone.canonical()["events"], tablet.canonical()["events"])
    }

    @Test
    fun badBackupsChangeNothing() = runBlocking {
        val phone = device("phone").studied("a")
        val tablet = device("tablet").studied("z")
        val before = tablet.canonical()
        val good = phone.backup()

        suspend fun failure(bytes: ByteArray) =
            runCatching { tablet.inspect(bytes) }.exceptionOrNull()!!.javaClass.simpleName

        val other = RecoveryKey.generate()
        assertEquals("MissingKey", failure(phone.backup(key = other)))
        // Encrypted with another key under this one's label: authentication fails as for any changed file.
        val forged = phone.backup(key = other).let { bytes ->
            val line = bytes.indexOf('\n'.code.toByte()) + 1
            TransferHeader(TransferKind.BACKUP, TestDevice.KEY.id).bytes() + bytes.copyOfRange(line, bytes.size)
        }
        assertEquals("Damaged", failure(forged))
        assertEquals("Damaged", failure(good.copyOf(good.size - 100)))
        assertEquals("Damaged", failure(good.copyOf(good.size / 2)))
        assertEquals("NotATransferFile", failure(phone.file()))
        assertEquals("NotATransferFile", failure("hello".toByteArray()))
        assertEquals("NewerVersion", failure(crafted(databaseSchema = 99, database = ByteArray(10))))
        assertEquals("Damaged", failure(crafted(database = "not a database".toByteArray())))

        assertEquals(before, tablet.canonical())
        assertTrue(staging(tablet).isEmpty())
        assertNull(tablet.backups.safetyCopyAt())
    }

    @Test
    fun aRestoreThatFailsPartWayKeepsTheOldData() = runBlocking {
        val phone = device("phone").studied("a", "b")
        val tablet = device("tablet").studied("z")
        val before = tablet.canonical()
        val staged = tablet.inspect(phone.backup())
        // Break the staged copy after it was checked, so replaying it fails inside the restore.
        android.database.sqlite.SQLiteDatabase.openDatabase(
            File(staged.directory, SectionNames.DATABASE).path, null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE,
        ).use { it.execSQL("UPDATE event SET json = 'broken'") }

        assertTrue(runCatching { tablet.backups.restore(staged) }.isFailure)
        assertEquals(before, tablet.canonical())
    }

    @Test
    fun undoingARestoreKeepsWhatWasDoneSince() = runBlocking {
        val phone = device("phone").studied("a", "b")
        val tablet = device("tablet").studied("z")
        tablet.backups.restore(tablet.inspect(phone.backup()))

        tablet.clock.at(10)
        tablet.store.introduce("c", 1)
        tablet.answer("c")
        tablet.db.dao().saveConversation(ConversationEntity("chat", null, "Tutor", 1, 2))
        tablet.db.dao().saveMessage(MessageEntity("m1", "chat", "learner", "Hello", 2, null, null, false, false))
        tablet.store.erase(Erasures.COLLECTION, listOf("unused"))

        tablet.backups.undoRestore()

        assertEquals(setOf("z", "c"), tablet.store.allSenseStates().keys)
        assertEquals(1, tablet.db.dao().conversations().size)
        assertEquals(listOf("m1"), tablet.db.dao().allMessages().map { it.id })
        assertTrue(tablet.db.dao().allAttempts().any { it.senseId == "c" })
        assertTrue(tablet.db.dao().allEventJson().any { "data_erased" in it })
    }

    @Test
    fun deletingDataRemovesTheCopyKeptForUndo() = runBlocking {
        val phone = device("phone").studied("a")
        val tablet = device("tablet").studied("z")
        tablet.db.dao().saveConversation(ConversationEntity("chat", null, "Tutor", 1, 2))
        tablet.backups.restore(tablet.inspect(phone.backup()))
        assertNotNull(tablet.backups.safetyCopyAt())

        DataControls(tablet.db, tablet.store, {}, { tablet.backups.discardSafetyCopy() }) { true }
            .deleteConversations(listOf("chat"))

        assertNull(tablet.backups.safetyCopyAt())
    }

    @Test
    fun theUndoCopyExpiresAfterAWeek() = runBlocking {
        val tablet = device("tablet").studied("z")
        tablet.backups.restore(tablet.inspect(device("phone").studied("a").backup()))
        tablet.clock.now += 6 * 24 * 60 * 60 * 1000L
        tablet.backups.cleanUp()
        assertNotNull(tablet.backups.safetyCopyAt())
        tablet.clock.now += 2 * 24 * 60 * 60 * 1000L
        tablet.backups.cleanUp()
        assertNull(tablet.backups.safetyCopyAt())
    }

    @Test
    fun aRestoreCanBeUndone() = runBlocking {
        val phone = device("phone").studied("a", "b")
        val tablet = device("tablet").studied("z")
        tablet.settings = tablet.settings.copy(remindersEnabled = true, theme = ThemeMode.LIGHT)
        val before = tablet.canonical()
        val staged = tablet.inspect(phone.backup())
        assertEquals("the records only this device has", 3, staged.preview.onlyHere)
        assertTrue(staged.preview.differentHistory)
        tablet.backups.restore(staged)
        assertEquals(setOf("a", "b"), tablet.store.allSenseStates().keys)

        tablet.backups.undoRestore()

        assertEquals(before["senses"], tablet.canonical()["senses"])
        assertEquals(before["events"], tablet.canonical()["events"])
        assertEquals(before["learner"], tablet.canonical()["learner"])
        assertTrue(tablet.settings.remindersEnabled)
        assertEquals(ThemeMode.LIGHT, tablet.settings.theme)
        assertNull(tablet.backups.safetyCopyAt())
    }

    @Test
    fun laterDeletionsStayUnlessTheLearnerWantsThemBack() = runBlocking {
        val phone = device("phone").studied("a")
        phone.store.merge(
            listOf(
                PersonalEntrySaved(
                    1, "p1", phone.db.dao().learner()!!.id, "lists", 1, phone.clock.now, "UTC", 0,
                    entryId = "mine", lemma = "secretword",
                ),
            ),
            join = { Join.Same },
        )
        val file = phone.backup()
        phone.clock.at(5)
        phone.store.erase(Erasures.PERSONAL_ENTRY, listOf("mine"))

        val staged = phone.inspect(file)
        assertEquals(1, staged.preview.deletedSince)
        phone.backups.restore(staged, keepDeletions = true)
        assertFalse("secretword" in phone.db.dao().allEventJson().joinToString())

        phone.backups.restore(phone.inspect(file), keepDeletions = false)
        assertTrue("secretword" in phone.db.dao().allEventJson().joinToString())
    }

    @Test
    fun conversationsLeftOutOfABackupAreLeftAloneByIt() = runBlocking {
        val phone = device("phone").studied("a")
        phone.db.dao().saveConversation(ConversationEntity("theirs", null, "Old", 1, 2))
        val tablet = device("tablet")
        tablet.db.dao().saveConversation(ConversationEntity("mine", null, "Here", 1, 2))
        val staged = tablet.inspect(phone.backup(includeConversations = false))
        assertNull(staged.preview.conversations)
        tablet.backups.restore(staged)
        assertEquals(listOf("mine"), tablet.db.dao().conversations().map { it.id })
    }

    @Test
    fun reportedQuestionsStayReportedWithoutChats() = runBlocking {
        val phone = device("phone").studied("a")
        phone.db.dao().insertFlag(FlagEntity("q", "question", "exercise-1", 1, "wrong", null, 5))
        phone.db.dao().insertFlag(FlagEntity("r", "ai_response", "message-1", 1, "wrong", null, 5))
        val tablet = device("tablet")
        tablet.db.dao().insertFlag(FlagEntity("t", "question", "exercise-2", 1, "wrong", null, 5))
        tablet.backups.restore(tablet.inspect(phone.backup(includeConversations = false)))
        assertEquals(setOf("q", "t"), tablet.db.dao().flags().map { it.id }.toSet())
    }

    @Test
    fun aRestoredDeviceCountsAsTheSameLearnerForLaterFiles() = runBlocking {
        val phone = device("phone").studied("a")
        val tablet = device("tablet")
        tablet.backups.restore(tablet.inspect(phone.backup()))
        assertEquals(Relation.SAME_LEARNER, tablet.engine.preview(tablet.open(phone.file())).relation)
    }

    private fun crafted(databaseSchema: Int = 1, database: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        val header = TransferHeader(TransferKind.BACKUP, TestDevice.KEY.id).bytes()
        output.write(header)
        TransferCrypto.encrypt(output, TestDevice.KEY, header).use { encrypted ->
            val writer = ArchiveWriter(encrypted)
            writer.binary(SectionNames.DATABASE, database.inputStream())
            writer.finish(
                Manifest(
                    format = TransferKind.BACKUP.format, formatVersion = 1, exportId = "x", createdAt = 1,
                    appVersion = "9", contentVersion = "9", eventSchema = 1, databaseSchema = databaseSchema,
                    learnerIds = listOf("l"), studyZone = "UTC", originId = "o", alias = "Crafted",
                ),
            )
        }
        return output.toByteArray()
    }
}
