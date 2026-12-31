package com.arashsajjadi.vocabsprig.data.learner

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.data.AppClock
import com.arashsajjadi.vocabsprig.learning.DataErased
import com.arashsajjadi.vocabsprig.learning.MembershipAdded
import com.arashsajjadi.vocabsprig.learning.PersonalEntrySaved
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class PersonalEntryTest {
    private val clock = object : AppClock {
        override fun nowMs() = 1_800_000_000_000L
        override fun zone(): ZoneId = ZoneId.of("America/Regina")
    }
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), LearnerDatabase::class.java)
        .allowMainThreadQueries().build()
    private val store = LearnerStore(db, clock)

    @After
    fun close() = db.close()

    private fun entry(
        reviewed: Boolean,
        gloss: String? = "a hoe for breaking up hard soil",
        check: String? = null,
    ): (EventStamp) -> PersonalEntrySaved = { e ->
        PersonalEntrySaved(
            eventId = e.eventId, learnerId = e.learnerId, originId = e.originId, originSeq = e.originSeq,
            occurredAtUtcMs = e.atMs, studyZone = e.zone, offsetMinutes = e.offsetMinutes,
            entryId = "local:one", lemma = "mattock", pos = "noun", gloss = gloss,
            example = "He swung the mattock into the clay.", checkExample = check, reviewed = reviewed,
        )
    }

    private fun membership(): (EventStamp) -> MembershipAdded = { e ->
        MembershipAdded(
            eventId = e.eventId, learnerId = e.learnerId, originId = e.originId, originSeq = e.originSeq,
            occurredAtUtcMs = e.atMs, studyZone = e.zone, offsetMinutes = e.offsetMinutes,
            collectionId = "local:list", collectionTitle = "Tools", ref = "local:one", position = 1,
        )
    }

    private suspend fun codes() = db.dao().overlayExercises("local:one").map { it.type }.sorted()

    @Test
    fun unreviewedEntriesAreSearchableButNeverTested() = runBlocking {
        val events = store.appendAll(listOf(entry(reviewed = false), membership()))
        assertEquals(listOf(1L, 2L), events.map { it.originSeq })
        assertEquals("provisional", db.dao().overlaySense("local:one")!!.status)
        assertEquals(listOf("local:one"), db.sources().searchIds("matt*", 10))
        assertEquals(listOf("local:one"), db.dao().memberships().map { it.ref })
        assertEquals(emptyList<String>(), codes())
    }

    @Test
    fun aReviewedMeaningBecomesRecallQuestionsAndADelayedCheckNeedsASecondSentence() = runBlocking {
        store.appendAll(listOf(entry(reviewed = false)))
        store.appendAll(listOf(entry(reviewed = true)))
        assertEquals("reviewed", db.dao().overlaySense("local:one")!!.status)
        assertEquals(listOf("E03", "E06", "E21"), codes())
        assertTrue("the gap hides the word", "He swung the _____ into the clay." in db.dao().overlayExercise("local:one:E06")!!.payload)

        store.appendAll(listOf(entry(reviewed = true, check = "Two mattocks leaned on the wall.")))
        assertEquals(listOf("E03", "E06", "E21", "E27"), codes())
        assertEquals("verification", db.dao().overlayExercise("local:one:E27")!!.partition)

        store.appendAll(listOf(entry(reviewed = true, gloss = null)))
        assertEquals("no meaning, nothing to test", emptyList<String>(), codes())
    }

    @Test
    fun rebuildingFromHistoryGivesTheSameEntryAndErasureRemovesIt() = runBlocking {
        store.appendAll(listOf(entry(reviewed = true), membership()))
        store.introduce("local:one", 1)
        val before = db.dao().overlaySense("local:one")
        store.rebuild()
        assertEquals(before, db.dao().overlaySense("local:one"))
        assertEquals(1, db.sources().searchIds("mattock", 10).size)

        store.appendAll(
            listOf { e ->
                DataErased(
                    eventId = e.eventId, learnerId = e.learnerId, originId = e.originId, originSeq = e.originSeq,
                    occurredAtUtcMs = e.atMs, studyZone = e.zone, offsetMinutes = e.offsetMinutes,
                    kind = "personal_entry", ids = listOf("local:one"),
                )
            },
        )
        assertNull(db.dao().overlaySense("local:one"))
        assertEquals(emptyList<String>(), codes())
        assertEquals(emptyList<String>(), db.sources().searchIds("mattock", 10))
        assertTrue("a deleted word is not reviewed again", db.dao().senseStates().isEmpty())
    }
}
