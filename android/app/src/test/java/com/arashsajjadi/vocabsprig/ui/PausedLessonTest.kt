package com.arashsajjadi.vocabsprig.ui

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.arashsajjadi.vocabsprig.MainActivity
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.data.Settings
import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.AnswerResult
import com.arashsajjadi.vocabsprig.learning.Purpose
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.data.learner.AnswerInput
import com.arashsajjadi.vocabsprig.session.SessionRequest
import com.arashsajjadi.vocabsprig.session.StartResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Asking for other practice never reopens a paused lesson in its place, or ends it, without saying so. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp")
class PausedLessonTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<VocabSprigApp>()
    private val graph get() = app.graph

    @Before
    fun prepare() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        runBlocking { graph.settings.update { Settings(onboarded = true) } }
    }

    private fun await(text: String) = rule.waitUntil("“$text” is shown", 30_000) {
        rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun click(text: String) {
        await(text)
        val node = rule.onAllNodes(hasText(text) and hasClickAction()).onFirst()
        runCatching { node.performScrollTo() }
        node.performClick()
        rule.waitForIdle()
    }

    private suspend fun goal() {
        val today = StudyDay.of(graph.clock.nowMs(), graph.clock.zone())
        graph.store.setGoal(GoalSpec("g", 0, "general", GoalMetric.RETAINED, 100, 30, 127, today))
    }

    @Test
    fun anotherPracticeAsksBeforeItReplacesAPausedLesson() {
        val (paused, sense) = runBlocking {
            goal()
            val sense = checkNotNull(graph.content.sense(graph.content.collectionSenseIds("starter-flood").first()))
            graph.store.introduce(sense.id, sense.revision)
            graph.store.recordAnswer(
                AnswerInput(
                    senseId = sense.id, senseRevision = sense.revision, questionId = "q", questionRevision = 1,
                    exercise = "E03", channel = Channel.PRODUCTIVE, skill = null, purpose = Purpose.LEARNING,
                    result = AnswerResult.CORRECT, hintUsed = false, attemptIndex = 1, independent = true,
                    activeMs = 4_000, stemId = "s", responseMode = "typed", attemptToken = "t",
                ),
            )
            val id = (graph.sessions.start(SessionRequest(collectionId = "starter-flood")) as StartResult.Started).sessionId
            graph.sessions.interrupt(id)
            id to sense
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            click("Library")
            await("Add a learning source")
            rule.onNode(hasSetTextAction()).performTextInput(sense.lemma)
            click(checkNotNull(sense.definition))
            click("Practise this word")
            await("A lesson is paused")
            click("End it and start")
            rule.waitUntil("the practice starts", 30_000) {
                runBlocking { graph.learnerDatabase.dao().openSession()?.kind == "practice" }
            }
        }
        assertEquals("abandoned", runBlocking { graph.learnerDatabase.dao().session(paused)!!.status })
    }
}
