package com.arashsajjadi.vocabsprig.ui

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
import com.arashsajjadi.vocabsprig.session.SessionRequest
import com.arashsajjadi.vocabsprig.ui.onboarding.FirstPlanScreen
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** U07: what the first lesson holds, its two actions, and a topic with nothing new. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp")
class FirstPlanScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val graph = ApplicationProvider.getApplicationContext<VocabSprigApp>().graph
    private val calls = mutableListOf<String>()

    @Before
    fun goal() = runBlocking {
        val today = StudyDay.of(graph.clock.nowMs(), graph.clock.zone())
        graph.store.setGoal(GoalSpec("g", 0, "general", GoalMetric.RETAINED, 100, 30, 127, today))
    }

    private fun show(request: SessionRequest) = compose.setContent {
        VocabSprigTheme(ThemeMode.LIGHT) {
            FirstPlanScreen(
                graph, request,
                onStart = { calls += "start" },
                onCheckLevel = { calls += "level" },
                onChangeTopic = { calls += "topic" },
            )
        }
    }

    private fun await(text: String) = compose.waitUntil("“$text” is shown", 30_000) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun click(text: String) {
        await(text)
        compose.onNode(hasText(text) and hasClickAction()).performScrollTo().performClick()
        compose.waitForIdle()
    }

    @Test
    fun theFirstLessonShowsItsSizeAndBothWaysOn() {
        // Nothing is known yet, so the next lesson is the curated one.
        val preview = runBlocking { graph.sessions.preview(SessionRequest())!! }
        assertEquals(runBlocking { graph.sessions.preview(SessionRequest(collectionId = "starter-flood")) }, preview)
        show(SessionRequest())
        await("Your first lesson")
        listOfNotNull(preview.title, preview.scenario).forEach(::await)
        await("${preview.newWords} new words")
        await("about ${preview.minutes} min")
        click("Start learning")
        click("Find my starting point")
        click("Change topic")
        assertEquals(listOf("start", "level", "topic"), calls)
    }

    @Test
    fun aTopicWithNothingNewSaysSoAndOffersAnother() {
        runBlocking { graph.content.collectionSenseIds("starter-flood").forEach { graph.store.introduce(it, 1) } }
        show(SessionRequest(collectionId = "starter-flood"))
        await("Nothing new here")
        click("Change topic")
        assertEquals(listOf("topic"), calls)
    }
}
