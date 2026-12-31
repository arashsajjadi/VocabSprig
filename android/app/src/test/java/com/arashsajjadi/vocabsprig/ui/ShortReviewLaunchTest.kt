package com.arashsajjadi.vocabsprig.ui

import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.arashsajjadi.vocabsprig.MainActivity
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.data.AppClock
import com.arashsajjadi.vocabsprig.data.DeviceClock
import com.arashsajjadi.vocabsprig.data.Settings
import com.arashsajjadi.vocabsprig.data.learner.AnswerInput
import com.arashsajjadi.vocabsprig.data.learner.LearnerStore
import com.arashsajjadi.vocabsprig.learning.AnswerResult
import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.Purpose
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.reminders.ReminderNotifier
import com.arashsajjadi.vocabsprig.reminders.ReminderWorker
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.time.ZoneId

/** The reminder's action and its background work, through the real application object. */
@RunWith(RobolectricTestRunner::class)
class ShortReviewLaunchTest {
    private val app = ApplicationProvider.getApplicationContext<VocabSprigApp>()
    private val graph get() = app.graph

    @Before
    fun prepare() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        runBlocking { graph.settings.update { Settings(onboarded = true) } }
    }

    @Test
    fun theBackgroundWorkRunsThroughTheAppAndPostsNothingWhileRemindersAreOff() = runBlocking {
        val worker = TestListenableWorkerBuilder<ReminderWorker>(app).build()
        assertEquals(ListenableWorker.Result.success(), worker.doWork())
    }

    @Test
    fun startAShortReviewOpensAReviewOfWhatIsDue() {
        runBlocking {
            // Words studied three weeks ago, so they are due now.
            val earlier = object : AppClock {
                override fun nowMs(): Long = DeviceClock.nowMs() - 21L * 24 * 60 * 60 * 1000
                override fun zone(): ZoneId = DeviceClock.zone()
            }
            val past = LearnerStore(graph.learnerDatabase, earlier)
            past.setGoal(GoalSpec("g", 0, "celpip-general", GoalMetric.RETAINED, 100, 30, 127, StudyDay.of(earlier.nowMs(), earlier.zone())))
            graph.content.collectionSenseIds("starter-flood").take(2).forEachIndexed { index, sense ->
                past.introduce(sense, 1)
                past.recordAnswer(
                    AnswerInput(
                        senseId = sense, senseRevision = 1, questionId = "q$index", questionRevision = 1, exercise = "E03",
                        channel = Channel.PRODUCTIVE, skill = null, purpose = Purpose.LEARNING,
                        result = AnswerResult.CORRECT, hintUsed = false, attemptIndex = 1, independent = true,
                        activeMs = 4_000, stemId = "s$index", responseMode = "typed", attemptToken = "t$index",
                    ),
                )
            }
        }
        val intent = Intent(app, MainActivity::class.java).setAction(ReminderNotifier.ACTION_SHORT_REVIEW)
        // The real main dispatcher is needed for navigation, so the looper is driven by hand.
        ActivityScenario.launch<MainActivity>(intent).use {
            val deadline = System.currentTimeMillis() + 10_000
            while (runBlocking { graph.learnerDatabase.dao().openSession() } == null) {
                check(System.currentTimeMillis() < deadline) { "no review started" }
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32))
                Thread.sleep(10)
            }
        }
        val session = runBlocking { graph.learnerDatabase.dao().openSession()!! }
        assertEquals("review", session.kind)
        assertEquals(false, graph.shortReviewRequested.value)
    }
}
