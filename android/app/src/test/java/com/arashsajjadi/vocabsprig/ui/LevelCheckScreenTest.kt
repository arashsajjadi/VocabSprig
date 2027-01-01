package com.arashsajjadi.vocabsprig.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.session.ItemView
import com.arashsajjadi.vocabsprig.session.SessionRequest
import com.arashsajjadi.vocabsprig.exercises.Response
import com.arashsajjadi.vocabsprig.session.StartResult
import com.arashsajjadi.vocabsprig.ui.onboarding.PlacementScreen
import com.arashsajjadi.vocabsprig.ui.session.SessionEndScreen
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** U05: what the starting-point check is before it starts, and what it reports afterwards. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp")
class LevelCheckScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val graph = ApplicationProvider.getApplicationContext<VocabSprigApp>().graph

    private fun await(text: String) = compose.waitUntil("“$text” is shown", 30_000) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun click(text: String) {
        await(text)
        compose.onNode(hasText(text, substring = true) and hasClickAction()).performScrollTo().performClick()
        compose.waitForIdle()
    }

    /** A finished check in which only recognition questions were answered correctly. */
    private fun finishedCheck(): String = runBlocking {
        val today = StudyDay.of(graph.clock.nowMs(), graph.clock.zone())
        graph.store.setGoal(GoalSpec("g", 0, "general", GoalMetric.RETAINED, 100, 30, 127, today))
        val id = (graph.sessions.startPlacement() as StartResult.Started).sessionId
        while (true) {
            val item = graph.sessions.view(id)!!.item as ItemView.Question? ?: break
            val choice = item.exercise.payload.correct
            if (item.feedback == null) {
                graph.sessions.answer(id, if (choice != null) Response.Choice(choice) else Response.DontKnow, 3_000)
            } else {
                graph.sessions.proceed(id)
            }
        }
        id
    }

    @Test
    fun theCheckIsExplainedAndThenReportedInPlainWords() {
        val calls = mutableListOf<String>()
        var finished by mutableStateOf<String?>(null)
        compose.setContent {
            VocabSprigTheme(ThemeMode.LIGHT) {
                val id = finished
                if (id == null) {
                    PlacementScreen(graph, onBegin = { calls += "begin" }, onResume = {}, onSkip = { calls += "skip" })
                } else {
                    SessionEndScreen(graph, id, onDone = { calls += "done" }, onMore = {}, onStartLearning = { calls += "start" })
                }
            }
        }
        await("You see the result at the end")
        click("Begin")
        click("Start learning instead")
        assertEquals(listOf("begin", "skip"), calls)

        finished = finishedCheck()
        await("Your starting point")
        await("New words will start with ")
        await(" right")
        await("It is not a test score")
        click("Start learning")
        assertEquals("start", calls.last())
    }

    @Test
    fun aPausedLessonIsOnlyEndedWhenTheLearnerChoosesThat() {
        val lesson = runBlocking {
            val today = StudyDay.of(graph.clock.nowMs(), graph.clock.zone())
            graph.store.setGoal(GoalSpec("g", 0, "general", GoalMetric.RETAINED, 100, 30, 127, today))
            (graph.sessions.start(SessionRequest()) as StartResult.Started).sessionId
        }
        val calls = mutableListOf<String>()
        compose.setContent {
            VocabSprigTheme(ThemeMode.LIGHT) {
                PlacementScreen(graph, onBegin = { calls += "begin" }, onResume = { calls += it }, onSkip = {})
            }
        }
        await("A lesson is paused")
        click("Resume lesson")
        assertEquals(listOf(lesson), calls)
        assertEquals(lesson, runBlocking { graph.sessions.openSession()?.id })

        click("End lesson and start the check")
        compose.waitUntil("the check begins", 30_000) { calls.last() == "begin" }
        assertNull(runBlocking { graph.sessions.openSession() })
    }
}
