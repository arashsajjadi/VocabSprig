package com.arashsajjadi.vocabsprig.ui

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.data.learner.AnswerInput
import com.arashsajjadi.vocabsprig.learning.AnswerResult
import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.Purpose
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.ui.library.SenseScreen
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import android.os.Looper

/** U18: the meaning and its company, the learner's evidence and history, the source and targeted practice. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h4000dp")
class SenseScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val graph = ApplicationProvider.getApplicationContext<VocabSprigApp>().graph

    private fun await(text: String) = compose.waitUntil("“$text” is shown", 30_000) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun click(text: String) {
        await(text)
        compose.onNode(hasText(text) and hasClickAction()).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun settle(what: String, condition: () -> Boolean) = compose.waitUntil(what, 30_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    @Test
    fun itShowsTheWordEvidenceHistoryAndSourceWithoutTheCheckSentences() {
        val sense = runBlocking {
            val today = StudyDay.of(graph.clock.nowMs(), graph.clock.zone())
            graph.store.setGoal(GoalSpec("g", 0, "general", GoalMetric.RETAINED, 100, 30, 127, today))
            val id = graph.content.collectionSenseIds("starter-flood").first()
            graph.store.introduce(id, 1)
            graph.store.recordAnswer(
                AnswerInput(
                    senseId = id, senseRevision = 1, questionId = "q", questionRevision = 1, exercise = "E03",
                    channel = Channel.PRODUCTIVE, skill = null, purpose = Purpose.LEARNING, result = AnswerResult.CORRECT,
                    hintUsed = false, attemptIndex = 1, independent = true, activeMs = 4_000, stemId = "s",
                    responseMode = "typed", attemptToken = "t",
                ),
            )
            id
        }
        val detail = runBlocking { graph.content.detail(sense)!! }
        val source = runBlocking { graph.content.sourceOf(detail.sense)!! }
        val checkSentences = runBlocking { graph.content.database().dao().examples(sense) }.filter { it.role != "study" }
        var practised: String? = null
        var spoken: String? = null
        compose.setContent {
            VocabSprigTheme(ThemeMode.LIGHT) {
                SenseScreen(
                    graph, sense, onBack = {}, onOpen = {}, onEdit = {}, onAskTutor = {},
                    onPronounce = { spoken = it }, onPractise = { practised = it },
                )
            }
        }
        await(detail.sense.definition!!)
        await(detail.studyExamples.first())
        await("Your progress")
        await("Producing")
        await("History")
        await("right")
        await(source.title)
        await("Entry revision ${detail.sense.revision}.")
        assertTrue(checkSentences.isNotEmpty())
        checkSentences.forEach { assertTrue(compose.onAllNodes(hasText(it.text, substring = true)).fetchSemanticsNodes().isEmpty()) }
        click("Practise this word")
        click("Pronunciation practice")
        assertEquals(sense, practised)
        assertEquals(sense, spoken)
        click("Save word")
        settle("the word is saved") { runBlocking { graph.store.senseState(sense).saved } }
        await("Remove from saved words")
    }
}
