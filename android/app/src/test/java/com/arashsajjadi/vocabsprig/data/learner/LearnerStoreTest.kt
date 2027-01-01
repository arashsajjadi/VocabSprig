package com.arashsajjadi.vocabsprig.data.learner

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.data.AppClock
import com.arashsajjadi.vocabsprig.data.IdSource
import com.arashsajjadi.vocabsprig.learning.AnswerResult
import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.Lifecycle
import com.arashsajjadi.vocabsprig.learning.Origin
import com.arashsajjadi.vocabsprig.learning.Projector
import com.arashsajjadi.vocabsprig.learning.Purpose
import com.arashsajjadi.vocabsprig.learning.Rating
import com.arashsajjadi.vocabsprig.learning.StudyDay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDateTime
import java.time.ZoneId

/** Runs the store against real Room and SQLite, including the transaction and projection tables. */
@RunWith(RobolectricTestRunner::class)
class LearnerStoreTest {
    private val zone = ZoneId.of("America/Regina")

    private class Calendar(private val zoneId: ZoneId) : AppClock {
        var now = 0L
        fun at(day: Int, hour: Int = 10) {
            now = LocalDateTime.of(2027, 3, 1, hour, 0).plusDays((day - 1).toLong()).atZone(zoneId).toInstant().toEpochMilli()
        }
        override fun nowMs(): Long = now
        override fun zone(): ZoneId = zoneId
    }

    private val calendar = Calendar(zone).apply { at(1) }
    private lateinit var db: LearnerDatabase
    private lateinit var store: LearnerStore
    private var counter = 0

    @Before
    fun open() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, LearnerDatabase::class.java).allowMainThreadQueries().build()
        store = LearnerStore(db, calendar, IdSource { "id-%04d".format(++counter) })
    }

    @After
    fun close() = db.close()

    private fun input(token: String, result: AnswerResult = AnswerResult.CORRECT, question: String = "q-$token") = AnswerInput(
        senseId = "s1", senseRevision = 1, questionId = question, questionRevision = 1, exercise = "E03",
        channel = Channel.PRODUCTIVE, skill = null, purpose = Purpose.SCHEDULED_REVIEW, result = result,
        hintUsed = false, attemptIndex = 1, independent = true, activeMs = 9000, stemId = question,
        responseMode = "typed", attemptToken = token,
    )

    @Test
    fun aRepeatedSubmissionIsRecordedOnce() = runBlocking {
        store.introduce("s1", 1)
        val first = store.recordAnswer(input("a"))
        val again = store.recordAnswer(input("a"))
        assertTrue(!first.duplicate && again.duplicate)
        assertEquals(1, db.dao().allAttempts().size)
        assertEquals(1, store.senseState("s1").memory.getValue(Channel.PRODUCTIVE).reps)
    }

    @Test
    fun theStoredProjectionsEqualAReplayOfTheEvents() = runBlocking {
        store.setGoal(GoalSpec("g", 0, "celpip-general", GoalMetric.RETAINED, 10, 30, 127, StudyDay.of(calendar.now, zone)))
        store.introduce("s1", 1)
        store.recordAnswer(input("a", AnswerResult.DONT_KNOW))
        calendar.at(3)
        store.recordAnswer(input("b"))
        calendar.at(8, 11)
        store.recordAnswer(input("c"))
        calendar.at(9)
        store.recordAnswer(input("d"))
        val live = store.senseState("s1")
        val replayed = Projector.project(store.events()).sense("s1")
        assertEquals(replayed, live)
        assertEquals(Lifecycle.RETAINED, live.lifecycle)
        assertEquals(Origin.PREVIOUSLY_EXPOSED, live.origin) // Taught without a baseline check.

        store.rebuild()
        assertEquals(live, store.senseState("s1"))
        assertEquals(1, db.dao().goals().size)
        assertEquals("GOOD".lowercase(), db.dao().attemptByToken("d")!!.rating!!.lowercase())
    }

    @Test
    fun aClockMovedBackwardsDoesNotCreateEvidence() = runBlocking {
        calendar.at(5)
        store.introduce("s1", 1)
        calendar.at(2)
        store.recordAnswer(input("a"))
        assertTrue(store.senseState("s1").memory.isEmpty())
        assertTrue(store.senseState("s1").successDays.isEmpty())
    }

    @Test
    fun aReportedQuestionStopsCountingEverywhere() = runBlocking {
        store.introduce("s1", 1)
        store.recordAnswer(input("a", question = "bad"))
        store.invalidate("bad", 1, "learner_report")
        assertTrue(store.senseState("s1").memory.isEmpty())
        assertEquals(1, db.dao().allAttempts().size) // History is kept, evidence is removed.
    }

    @Test
    fun learnerRatingsAdjustOnlyCorrectIndependentAnswers() = runBlocking {
        store.introduce("s1", 1)
        store.recordAnswer(input("a").copy(learnerRating = Rating.Easy))
        store.recordAnswer(input("b", AnswerResult.INCORRECT).copy(learnerRating = Rating.Easy, attemptToken = "b"))
        assertEquals("Easy", db.dao().attemptByToken("a")!!.rating)
        assertEquals("Again", db.dao().attemptByToken("b")!!.rating)
    }

    @Test
    fun wordsTaughtBeforeAnyCheckEarnTheSameMilestonesAsAReplay() = runBlocking {
        val words = (1..10).map { "w$it" }
        words.forEach { store.introduce(it, 1) }
        for ((day, purpose) in listOf(2 to Purpose.LEARNING, 4 to Purpose.SCHEDULED_REVIEW, 9 to Purpose.DELAYED_CHECK)) {
            calendar.at(day)
            words.forEach { store.recordAnswer(input("$it-$day").copy(senseId = it, purpose = purpose)) }
        }
        val earned = db.dao().milestones().map { it.key }
        assertEquals(listOf("retained.10"), earned)
        store.rebuild()
        assertEquals(earned, db.dao().milestones().map { it.key })
    }

    @Test
    fun goalRevisionsReplaceEachOtherWithoutConflict() = runBlocking {
        val goal = GoalSpec("g", 0, "celpip-general", GoalMetric.RETAINED, 1200, 60, 127, 0, deadlineDay = 29)
        store.setGoal(goal)
        store.setGoal(goal.copy(target = 800))
        val active = store.activeGoal()!!
        assertEquals(800, active.target)
        assertEquals(2, active.revision)
        assertEquals(null, db.dao().activeGoal()!!.conflictJson)
    }
}
