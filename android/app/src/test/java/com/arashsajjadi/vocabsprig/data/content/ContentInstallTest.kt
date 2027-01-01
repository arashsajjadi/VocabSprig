package com.arashsajjadi.vocabsprig.data.content

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.data.learner.LearnerDatabase
import com.arashsajjadi.vocabsprig.exercises.ExercisePayload
import com.arashsajjadi.vocabsprig.exercises.ExerciseType
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The database written by dataset-builder must be accepted by Room exactly as packaged. */
@RunWith(RobolectricTestRunner::class)
class ContentInstallTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun open(): ContentDatabase {
        val version = context.assets.open(ContentDatabase.VERSION_PATH).bufferedReader().use { it.readText().trim() }
        return ContentInstaller.open(context, version = version)
    }

    @Test
    fun thePackagedCatalogueInstallsAndAnswersTheQueriesTheAppUses() = runBlocking {
        val db = open()
        val dao = db.dao()
        val count = dao.senseCount()
        assertTrue(count > 0)
        assertEquals(count.toString(), dao.meta("sense_count"))

        val starter = dao.collectionItems("starter-flood").map { it.senseId }
        assertTrue(starter.size >= 5)
        val mitigate = dao.sense(starter.first())!!
        assertEquals("mitigate", mitigate.lemma)
        assertNotNull(mitigate.ipa)
        // Two to study, two kept for later checks, and one to practise plus any further review sentences.
        val roles = dao.examples(mitigate.id).groupingBy { it.role }.eachCount()
        assertEquals(2, roles["study"])
        assertEquals(2, roles["evaluation"])
        assertTrue(roles.getValue("practice") in 1..3)

        val found = dao.searchIds("miti*", 10)
        assertTrue(mitigate.id in found)
        assertTrue(dao.candidates("celpip-general").any { it.id == mitigate.id })
        assertTrue(dao.sensesByForm("mitigated").any { it.id == mitigate.id })
        db.close()
    }

    @Test
    fun aBrokenUpdateKeepsTheWorkingCatalogueAndAGoodOneReplacesIt() = runBlocking {
        val count = open().run { dao().senseCount().also { close() } }
        // An update whose asset can't be read leaves the installed catalogue in use.
        val kept = ContentInstaller.open(context, assetPath = "content/missing.db", version = "broken")
        assertEquals(count, kept.dao().senseCount())
        kept.close()
        val updated = ContentInstaller.open(context, version = "next")
        assertEquals(count, updated.dao().senseCount())
        updated.close()
        val files = context.databaseList().filter { it.startsWith("content-") && it.endsWith(".db") }
        assertEquals(listOf("content-next.db"), files)
    }

    @Test
    fun everyPackagedExerciseDecodesWithAKnownType() = runBlocking {
        val db = open()
        val cursor = db.openHelper.readableDatabase.query("SELECT type, payload FROM exercise")
        var checked = 0
        cursor.use {
            while (it.moveToNext()) {
                assertNotNull(it.getString(0), ExerciseType.of(it.getString(0)))
                Json.decodeFromString(ExercisePayload.serializer(), it.getString(1))
                checked++
            }
        }
        assertTrue(checked > 0)
        db.close()
    }

    @Test
    fun examTasksListTheWordsTheyPractiseInProfileOrder() = runBlocking {
        val content = ContentRepository(context, Room.inMemoryDatabaseBuilder(context, LearnerDatabase::class.java).build().dao())
        val tasks = content.taskWords("celpip-general")
        assertEquals("W1 email", tasks.keys.first())
        val survey = tasks.getValue("W2 survey response")
        assertTrue(content.collectionSenseIds("starter-flood").take(5).all { it in survey })
    }
}
