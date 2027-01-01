package com.arashsajjadi.vocabsprig.ui

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.Practice
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.learning.TaskTag
import com.arashsajjadi.vocabsprig.session.ItemView
import com.arashsajjadi.vocabsprig.session.SessionRequest
import com.arashsajjadi.vocabsprig.session.StartResult
import com.arashsajjadi.vocabsprig.tutor.FakeLoader
import com.arashsajjadi.vocabsprig.tutor.FakeModelFiles
import com.arashsajjadi.vocabsprig.tutor.TutorModule
import com.arashsajjadi.vocabsprig.ui.session.SessionScreen
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import com.arashsajjadi.vocabsprig.tutor.TutorHandoff
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream

/** U13: a scenario and its target, an answer that is kept as written, a model answer and the checker. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp")
class ProductionViewTest {
    @get:Rule
    val compose = createComposeRule()

    private val graph = ApplicationProvider.getApplicationContext<VocabSprigApp>().graph

    @Before
    fun checker() {
        graph.tutorFactory = { TutorModule(graph, FakeLoader(), FakeModelFiles.catalog, supported = { true }) }
        runBlocking { graph.tutor.models.install(ByteArrayInputStream(FakeModelFiles.bytes), null) }
    }

    private fun await(text: String) = compose.waitUntil("“$text” is shown", 30_000) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun click(text: String) {
        await(text)
        val node = compose.onNode(hasText(text) and hasClickAction())
        runCatching { node.performScrollTo() } // Buttons pinned below the content need no scrolling.
        node.performClick()
        compose.waitForIdle()
    }

    @Test
    fun aWrittenAnswerIsKeptAsWrittenComparedAndCanBeChecked() {
        val session = runBlocking {
            val today = StudyDay.of(graph.clock.nowMs(), graph.clock.zone())
            graph.store.setGoal(GoalSpec("g", 0, "general", GoalMetric.RETAINED, 100, 30, 127, today))
            (graph.sessions.start(SessionRequest(practice = Practice.Tagged(TaskTag.WRITING))) as StartResult.Started)
                .sessionId
        }
        val item = runBlocking { graph.sessions.view(session)!!.item } as ItemView.Production
        var handoff: TutorHandoff? = null
        compose.setContent {
            VocabSprigTheme(ThemeMode.LIGHT) {
                SessionScreen(graph, session, {}, {}, { handoff = it }, {}, {})
            }
        }

        val answer = "Trees mitigate the heat in crowded streets."
        await(item.exercise.payload.prompt)
        compose.onNode(hasSetTextAction() and hasText("Your answer")).performTextInput(answer)
        click("Done")
        item.exercise.payload.points.firstOrNull()?.let { await(it) }
        item.exercise.payload.reference?.let { await("One good answer") }
        await(answer)
        click("Check my writing")
        assertEquals(answer, handoff?.attempt)
        assertEquals(item.exercise.payload.prompt, handoff?.task)
    }

    @Test
    fun skippingAsksFirstOnceSomethingIsTyped() {
        val session = runBlocking {
            val today = StudyDay.of(graph.clock.nowMs(), graph.clock.zone())
            graph.store.setGoal(GoalSpec("g", 0, "general", GoalMetric.RETAINED, 100, 30, 127, today))
            (graph.sessions.start(SessionRequest(practice = Practice.Tagged(TaskTag.WRITING))) as StartResult.Started)
                .sessionId
        }
        val item = runBlocking { graph.sessions.view(session)!!.item } as ItemView.Production
        fun current() = runBlocking { graph.sessions.view(session)?.item as? ItemView.Production }?.token
        compose.setContent {
            VocabSprigTheme(ThemeMode.LIGHT) { SessionScreen(graph, session, {}, {}, {}, {}, {}) }
        }
        await(item.exercise.payload.prompt)
        compose.onNode(hasSetTextAction() and hasText("Your answer")).performTextInput("Trees give shade.")

        click("Skip")
        await("Skip this task?")
        click("Keep writing")
        compose.onNode(hasSetTextAction() and hasText("Trees give shade.")).assertExists()
        assertEquals(item.token, current())

        click("Skip")
        click("Skip task")
        // Waited for on screen: asking the engine from this thread while it is skipping would block both.
        compose.waitUntil("the task is gone", 30_000) {
            compose.onAllNodes(hasText(item.exercise.payload.prompt)).fetchSemanticsNodes().isEmpty()
        }
        compose.waitForIdle()
        assertNotEquals(item.token, current())
    }
}
