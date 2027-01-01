package com.arashsajjadi.vocabsprig.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import com.arashsajjadi.vocabsprig.session.SessionRequest
import com.arashsajjadi.vocabsprig.session.StartResult
import com.arashsajjadi.vocabsprig.ui.learn.LearnScreen
import com.arashsajjadi.vocabsprig.ui.onboarding.GoalScreen
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** An exam the app does not model: its own name and the task kinds it needs, with no official mapping. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp")
class CustomGoalTest {
    @get:Rule
    val compose = createComposeRule()

    private val graph = ApplicationProvider.getApplicationContext<VocabSprigApp>().graph

    private fun await(text: String) = compose.waitUntil("“$text” is shown", 30_000) {
        compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun click(text: String) {
        await(text)
        compose.onNode(hasText(text) and hasClickAction()).performScrollTo().performClick()
        compose.waitForIdle()
    }

    @Test
    fun aCustomGoalTakesANameAndTaskKinds() {
        var name by mutableStateOf<String?>(null)
        var tags by mutableStateOf<List<String>?>(null)
        compose.setContent {
            VocabSprigTheme(ThemeMode.LIGHT) {
                GoalScreen(graph, "custom", {}, null, {}, name, { name = it }, tags, { tags = it }, {})
            }
        }
        await("Your exam or purpose")
        compose.onNode(hasSetTextAction() and hasText("Its name (optional)")).performTextInput("CLB 9")
        click("Speaking")
        click("Reading")
        click("Speaking")
        click("Speaking")
        assertEquals("CLB 9", name)
        assertEquals(listOf("reading", "speaking"), tags)
    }

    @Test
    fun learnOffersPracticeOfTheChosenKinds() {
        runBlocking {
            val today = StudyDay.of(graph.clock.nowMs(), graph.clock.zone())
            graph.store.setGoal(
                GoalSpec(
                    "g", 0, "custom", GoalMetric.OPEN_PRACTICE, 0, 20, 127, today,
                    examName = "CLB 9", taskTags = listOf("speaking", "reading"),
                ),
            )
        }
        var chosen: Practice? = null
        compose.setContent {
            VocabSprigTheme(ThemeMode.LIGHT) {
                LearnScreen(graph, { _, _ -> }, {}, { chosen = it }, {}, {}, {}, {})
            }
        }
        await("CLB 9 tasks")
        click("Speaking")
        assertEquals(Practice.Tagged(TaskTag.SPEAKING), chosen)

        runBlocking {
            val started = graph.sessions.start(SessionRequest(practice = Practice.Tagged(TaskTag.SPEAKING)))
            val items = graph.learnerDatabase.dao().items((started as StartResult.Started).sessionId)
            assertTrue(items.isNotEmpty())
            val byId = graph.content.taggedItems(listOf(TaskTag.SPEAKING)).getValue(TaskTag.SPEAKING).associateBy { it.id }
            assertTrue(items.all { it.exerciseId in byId })
        }
    }
}
