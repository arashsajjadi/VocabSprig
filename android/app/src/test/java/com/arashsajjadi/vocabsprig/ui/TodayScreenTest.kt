package com.arashsajjadi.vocabsprig.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.data.AppClock
import com.arashsajjadi.vocabsprig.data.DeviceClock
import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.data.learner.AnswerInput
import com.arashsajjadi.vocabsprig.data.learner.LearnerStore
import com.arashsajjadi.vocabsprig.data.learner.SessionEntity
import com.arashsajjadi.vocabsprig.learning.AnswerResult
import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.Purpose
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.session.SessionRequest
import com.arashsajjadi.vocabsprig.session.StartResult
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import com.arashsajjadi.vocabsprig.ui.today.TodayScreen
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

/** U08: review, assessment and the next lesson; going back to an open one; and a finished day. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp")
class TodayScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val graph = ApplicationProvider.getApplicationContext<VocabSprigApp>().graph
    private val calls = mutableListOf<String>()
    private var reload by mutableIntStateOf(0)

    private fun show() = compose.setContent {
        VocabSprigTheme(ThemeMode.LIGHT) {
            key(reload) {
                TodayScreen(
                    graph,
                    onStartLesson = { calls += "lesson" },
                    onReview = { calls += "review" },
                    onContinue = { calls += "continue $it" },
                    onPlacement = { calls += "assessment" },
                    onAudit = { calls += "audit" },
                    onEditGoal = { calls += "goal" },
                    onBrowse = { calls += "browse" },
                )
            }
        }
    }

    private fun click(text: String) {
        compose.waitUntil("“$text” is shown", 30_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasText(text) and hasClickAction()).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun goal(clock: AppClock) = GoalSpec(
        "g", 0, "celpip-general", GoalMetric.RETAINED, 100, 30, 127, StudyDay.of(clock.nowMs(), clock.zone()),
    )

    /** Two words studied three weeks ago, so they are due now. */
    private fun studiedBefore() = runBlocking {
        val earlier = object : AppClock {
            override fun nowMs(): Long = DeviceClock.nowMs() - 21L * 24 * 60 * 60 * 1000
            override fun zone(): ZoneId = DeviceClock.zone()
        }
        val past = LearnerStore(graph.learnerDatabase, earlier)
        past.setGoal(goal(earlier))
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

    @Test
    fun aNewLearnerIsOfferedOneThingToStartAndALevelCheck() {
        runBlocking { graph.store.setGoal(goal(graph.clock)) }
        show()
        click("Start learning")
        click("Find my starting point")
        assertEquals(listOf("lesson", "assessment"), calls)
        // No totals of nothing before anything has been studied.
        compose.onNode(hasText("Today:", substring = true)).assertDoesNotExist()
        compose.onNode(hasText("New today", substring = true)).assertDoesNotExist()
    }

    @Test
    fun itShowsTodaysShareAndStartsTheNextLessonThenTheOpenOne() {
        studiedBefore()
        show()
        click("Start")
        assertEquals(listOf("lesson"), calls)
        compose.onNode(hasText("Today: 0 of", substring = true)).assertExists()

        val session = runBlocking { graph.sessions.start(SessionRequest()) } as StartResult.Started
        reload++
        compose.waitUntil(30_000) {
            compose.onAllNodes(hasText("You have a lesson in progress")).fetchSemanticsNodes().isNotEmpty()
        }
        click("Continue")
        assertEquals("continue ${session.sessionId}", calls.last())
    }

    @Test
    fun aFinishedDayOffersToStopOrStudyALittleMore() {
        runBlocking {
            graph.store.setGoal(goal(graph.clock))
            val now = graph.clock.nowMs()
            graph.learnerDatabase.dao().saveSession(
                SessionEntity("done", "lesson", now, now, graph.store.today(), "completed", 1, "Lesson", null, 0),
            )
        }
        show()
        click("Study a little more")
        click("Finish for today")
        assertEquals(listOf("lesson"), calls)
    }
}
