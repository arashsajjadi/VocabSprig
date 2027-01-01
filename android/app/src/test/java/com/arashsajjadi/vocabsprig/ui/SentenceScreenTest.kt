package com.arashsajjadi.vocabsprig.ui

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.data.Settings
import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.tutor.FakeLoader
import com.arashsajjadi.vocabsprig.tutor.FakeModelFiles
import com.arashsajjadi.vocabsprig.tutor.SavedMessage
import com.arashsajjadi.vocabsprig.tutor.TutorModule
import com.arashsajjadi.vocabsprig.tutor.record
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import com.arashsajjadi.vocabsprig.ui.tutor.SentenceScreen
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import android.os.Looper

/** U15: a sentence is judged, can be flagged or questioned, a slow check can be stopped, history deleted. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp")
class SentenceScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val graph = ApplicationProvider.getApplicationContext<VocabSprigApp>().graph
    private val loader = FakeLoader()

    @Before
    fun model() = runBlocking {
        graph.tutorFactory = { TutorModule(graph, loader, FakeModelFiles.catalog, supported = { true }) }
        graph.settings.update { Settings() }
        graph.tutor.models.install(ByteArrayInputStream(FakeModelFiles.bytes), null)
        graph.learnerDatabase.dao().deleteAllMessages()
        graph.learnerDatabase.dao().deleteAllConversations()
    }

    private fun await(text: String) = compose.waitUntil("“$text” is shown", 30_000) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun click(text: String) {
        await(text)
        val node = compose.onNode(hasText(text) and hasClickAction())
        runCatching { node.performScrollTo() } // A dialog's buttons have nothing to scroll.
        node.performClick()
        compose.waitForIdle()
    }

    private fun settle(what: String, condition: () -> Boolean) = compose.waitUntil(what, 30_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun imply() = runBlocking { graph.content.matches("imply").first { it.lemma == "imply" && it.pos == "verb" }.id }

    private fun show(senseId: String) = compose.setContent {
        VocabSprigTheme(ThemeMode.LIGHT) { SentenceScreen(graph, senseId, onSetUp = {}, onToday = {}) }
    }

    private fun write(sentence: String) {
        await("Your sentence")
        compose.onNode(hasSetTextAction() and hasText("Your sentence")).performTextInput(sentence)
        click("Check")
    }

    @Test
    fun aVerdictCanBeQuestionedFlaggedAndForgotten() {
        loader.answer(record())
        runBlocking {
            val earlier = graph.tutor.threads.create(imply(), "imply")
            graph.tutor.threads.add(earlier, SavedMessage("m1", true, "An earlier try.", graph.clock.nowMs()), null)
        }
        show(imply())
        write("Her silence implied that she agreed.")
        await("Correct.")
        await("Judged by a model on this phone, which can be wrong.")
        loader.answer("It means she agreed without saying so.")
        click("Simpler")
        await("It means she agreed without saying so.")
        assertTrue(loader.prompts.last().first.message.endsWith("Explain the feedback in simpler words."))
        loader.answer("The verb agrees with its subject.")
        compose.onNode(hasSetTextAction() and hasText("Question about this feedback")).performTextInput("Why?")
        click("Ask")
        await("The verb agrees with its subject.")
        compose.onAllNodes(hasText("Flag response") and hasClickAction()).onFirst().performScrollTo().performClick()
        await("Flag this response")
        click("Hide and record")
        await("Hidden. The report stays on this phone")
        click("Earlier sentences (1)")
        await("An earlier try.")
        click("Delete these")
        await("Delete these sentences?")
        click("Delete")
        settle("the sentences are gone") { runBlocking { graph.tutor.threads.latest(imply()) } == null }
    }

    @Test
    fun aSlowCheckCanBeStopped() {
        val gate = CompletableDeferred<Unit>()
        loader.reply = { _, _, _ ->
            flow {
                gate.await()
                emit("late")
            }
        }
        show(imply())
        write("Her silence implied that she agreed.")
        await("Checking your sentence…")
        click("Stop")
        await("Check")
        assertEquals(0, compose.onAllNodes(hasText("Correct.")).fetchSemanticsNodes().size)
    }
}
