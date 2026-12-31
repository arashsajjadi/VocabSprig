package com.arashsajjadi.vocabsprig.reports

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.data.AppClock
import com.arashsajjadi.vocabsprig.data.content.ContentRepository
import com.arashsajjadi.vocabsprig.data.learner.AnswerInput
import com.arashsajjadi.vocabsprig.data.learner.LearnerDatabase
import com.arashsajjadi.vocabsprig.data.learner.LearnerStore
import com.arashsajjadi.vocabsprig.learning.AnswerResult
import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.Purpose
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.session.ItemView
import com.arashsajjadi.vocabsprig.session.SessionEngine
import com.arashsajjadi.vocabsprig.session.SessionRequest
import com.arashsajjadi.vocabsprig.session.StartResult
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

/** The report against the packaged catalogue, and the review its action launches. */
@RunWith(RobolectricTestRunner::class)
class ReportServiceTest {
    private val zone = ZoneId.of("America/Regina")

    private class Calendar(private val zoneId: ZoneId) : AppClock {
        var now = 0L
        fun at(day: Int, minute: Int = 0) {
            now = LocalDateTime.of(2027, 3, 1, 9, minute).plusDays((day - 1).toLong()).atZone(zoneId).toInstant().toEpochMilli()
        }
        override fun nowMs(): Long = now
        override fun zone(): ZoneId = zoneId
    }

    private val calendar = Calendar(zone).apply { at(1) }
    private lateinit var db: LearnerDatabase
    private lateinit var store: LearnerStore
    private lateinit var content: ContentRepository
    private lateinit var service: ReportService
    private var token = 0

    @Before
    fun open() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, LearnerDatabase::class.java).allowMainThreadQueries().build()
        store = LearnerStore(db, calendar)
        content = ContentRepository(context, db.dao())
        service = ReportService(store, content, db.dao(), calendar)
    }

    @After
    fun close() = db.close()

    private suspend fun answer(sense: String, correct: Boolean, purpose: Purpose = Purpose.SCHEDULED_REVIEW) {
        token++
        store.recordAnswer(
            AnswerInput(
                senseId = sense, senseRevision = 1, questionId = "q$token", questionRevision = 1, exercise = "E03",
                channel = Channel.PRODUCTIVE, skill = null, purpose = purpose,
                result = if (correct) AnswerResult.CORRECT else AnswerResult.INCORRECT, hintUsed = false,
                attemptIndex = 1, independent = true, activeMs = 4_000, stemId = "stem$token", responseMode = "typed",
                attemptToken = "t$token",
            ),
        )
    }

    private suspend fun environmentWords(count: Int): List<String> = content.database().dao().allSenseTopics()
        .filter { it.isPrimary && it.topicId == "environment" }.map { it.senseId }.sorted().take(count)

    private suspend fun teach(senses: List<String>) {
        senses.forEach { answer(it, correct = false, purpose = Purpose.DIAGNOSTIC) }
        senses.forEach { store.introduce(it, 1) }
        senses.forEach { answer(it, correct = true, purpose = Purpose.LEARNING) }
    }

    @Test
    fun theActionLaunchesExactlyTheDuePromptsItCounts() = runBlocking {
        store.setGoal(
            GoalSpec("g", 0, "celpip-general", GoalMetric.RETAINED, 1200, 60, 127, StudyDay.of(calendar.now, zone)),
        )
        val words = environmentWords(3)
        teach(words)
        calendar.at(20)

        val report = service.report(service.load(), ReportRange.Days(30))
        val action = report.action as ReportAction.Practise
        assertEquals(words.sorted(), action.senseIds.sorted())
        assertEquals("3 reviews due", ReportText.focusLine(report))
        assertEquals("Environment", report.topics.single().title)

        // Another device's answer arrives for one word before the tap; only two prompts remain.
        answer(words.first(), correct = true)
        val fresh = service.report(service.load(), ReportRange.Days(30)).action as ReportAction.Practise
        assertEquals(words.drop(1).sorted(), fresh.senseIds.sorted())

        val engine = SessionEngine(store, content, db.dao(), calendar)
        val session = (engine.start(SessionRequest(reviewOnly = true, senses = fresh.senseIds.toSet())) as StartResult.Started)
        val items = db.dao().items(session.sessionId)
        assertEquals(words.drop(1).sorted(), items.map { it.senseId!! }.sorted())
        assertTrue(engine.view(session.sessionId)!!.item is ItemView.Question)

        // While it is open, the report offers to continue it rather than starting another.
        assertEquals(ReportAction.Resume(session.sessionId), service.report(service.load(), ReportRange.Days(30)).action)
    }

    @Test
    fun profileAndTopicChoicesResolveToCatalogueWords() = runBlocking {
        val words = environmentWords(2)
        teach(words)
        calendar.at(2)
        val all = service.report(service.load(), ReportRange.Today)
        val other = service.report(service.load(), ReportRange.Days(7), ReportChoice(topicId = "housing"))
        assertEquals(2, service.report(service.load(), ReportRange.Days(7)).words.introduced)
        assertEquals(0, other.words.introduced)
        assertEquals(0, all.movement.retainedEnd)
        assertTrue(service.options().profiles.any { it.id == "celpip-general" })
    }
}
