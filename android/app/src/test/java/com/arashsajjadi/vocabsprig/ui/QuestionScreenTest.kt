package com.arashsajjadi.vocabsprig.ui

import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.data.learner.SessionEntity
import com.arashsajjadi.vocabsprig.data.learner.SessionItemEntity
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.PlannedStep
import com.arashsajjadi.vocabsprig.learning.Purpose
import com.arashsajjadi.vocabsprig.learning.Reason
import com.arashsajjadi.vocabsprig.learning.StepKind
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.session.ItemState
import com.arashsajjadi.vocabsprig.ui.session.PassageBlock
import com.arashsajjadi.vocabsprig.ui.session.SessionScreen
import com.arashsajjadi.vocabsprig.ui.session.SessionViewModel
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** U11 and U12: a passage, a typed and a chosen answer, a hint, a report and a skip, on the exercise screen. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp")
class QuestionScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val graph = ApplicationProvider.getApplicationContext<VocabSprigApp>().graph

    private fun exists(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private fun await(text: String) = compose.waitUntil("“$text” is shown", 30_000) { exists(text) }

    private fun click(text: String) {
        await(text)
        val node = compose.onNode(hasText(text) and hasClickAction())
        runCatching { node.performScrollTo() } // Buttons pinned below the content need no scrolling.
        node.performClick()
        compose.waitForIdle()
    }

    private fun attempts() = runBlocking { graph.learnerDatabase.dao().allAttempts() }

    /** A practice session of exactly these questions. */
    private fun session(vararg questions: String): String = runBlocking {
        val today = StudyDay.of(graph.clock.nowMs(), graph.clock.zone())
        graph.store.setGoal(GoalSpec("g", 0, "general", GoalMetric.RETAINED, 100, 30, 127, today))
        val dao = graph.learnerDatabase.dao()
        val id = "screen"
        dao.saveSession(
            SessionEntity(id, "practice", graph.clock.nowMs(), null, graph.store.today(), "active", 1, "Practice", null, 0),
        )
        dao.saveItems(
            questions.mapIndexed { position, question ->
                val exercise = checkNotNull(graph.content.exercise(question)) { question }
                val step = PlannedStep(
                    StepKind.EXERCISE, Reason.PRACTISE_TASK, Purpose.PRACTICE,
                    senseId = exercise.senseId, type = exercise.type, exerciseId = exercise.id, targets = exercise.payload.targets,
                )
                SessionItemEntity(
                    sessionId = id, position = position, kind = step.kind.name, exerciseId = exercise.id,
                    senseId = step.senseId, purpose = step.purpose.name, attemptToken = "$id:$position",
                    status = "pending", payload = Json.encodeToString(ItemState.serializer(), ItemState(step, exercise.id)),
                )
            },
        )
        id
    }

    /** Waits for what the screen does not show, running the main-thread work that brings it about. */
    private fun settle(what: String, condition: () -> Boolean) = compose.waitUntil(what, 30_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    @Test
    fun aHintedAnswerAChoiceAndSkipsAreRecorded() {
        val id = session("vs.q.p000001.1", "vs.q.000001.e03", "vs.q.000001.e02", "vs.q.000001.e01", "vs.q.000001.e06")
        var finished = false
        compose.setContent {
            VocabSprigTheme(ThemeMode.LIGHT) {
                SessionScreen(graph, id, onFinished = { finished = true }, onExit = {}, onCheckWriting = {}, onPronounce = {}, onAskTutor = {})
            }
        }

        await("Notice: drainage upgrades on Maple and Cedar Streets")
        click("Planned work to reduce flooding")
        click("Check answer")
        await("Correct")
        click("Continue")

        await("Type the word or phrase that means:")
        click("Hint")
        await("Hint: m_______")
        compose.onNode(hasSetTextAction()).performTextInput("mitigate")
        click("Check answer")
        await("Correct")
        click("Continue")
        // An answer is stored with its rating, when the learner moves on.
        settle("both answers are stored") { attempts().size == 2 }
        assertEquals(listOf("CORRECT" to false, "CORRECT" to true), attempts().map { it.result to it.hintUsed })

        await("What does “mitigate” mean here?")
        click("to make a harmful effect less severe or less likely")
        click("Check answer")
        await("Correct")
        click("Continue")

        // The report form is covered on a device: Robolectric never finishes laying out its text field.
        await("Which one is a real English word?")
        click("Skip")
        // A typed gap shows its meaning, so that one word fits.
        await("Complete the sentence.")
        await("Meaning: to make a harmful effect less severe or less likely")
        click("Skip")
        settle("the session ends") { finished }
        assertEquals(listOf("CORRECT", "CORRECT", "CORRECT", "SKIPPED", "SKIPPED"), attempts().map { it.result })
        assertEquals("skipped", runBlocking { graph.learnerDatabase.dao().items(id) }.last().status)
    }

    @Test
    @Config(shadows = [WorkingTextToSpeech::class])
    fun aSpeechSpeedSavedEarlierCanBeSetBackToNormal() {
        addOfflineVoice()
        runBlocking { graph.settings.update { it.copy(speechRate = 0.75f, autoPlayAudio = false) } }
        val id = session("vs.q.000001.e02")
        compose.setContent {
            VocabSprigTheme(ThemeMode.LIGHT) {
                SessionScreen(graph, id, onFinished = {}, onExit = {}, onCheckWriting = {}, onPronounce = {}, onAskTutor = {})
            }
        }

        await("What does “mitigate” mean here?")
        compose.onNodeWithContentDescription("Question options").performClick()
        click("Normal speech speed")
        settle("the speed is saved") { runBlocking { graph.settings.current().speechRate } == 1f }
    }

    @Test
    fun aListeningTranscriptStaysHiddenUntilAnswered() {
        val model = SessionViewModel(graph, "none")
        var answered by mutableStateOf(false)
        var voice by mutableStateOf(true)
        compose.setContent {
            VocabSprigTheme(ThemeMode.LIGHT) {
                PassageBlock("Radio update", "The road reopens on Monday.", listening = true, answered, voice, model)
            }
        }
        await("Listen, then answer. The transcript appears afterwards.")
        assertTrue(!exists("The road reopens on Monday."))
        answered = true
        await("The road reopens on Monday.")
        answered = false
        voice = false
        await("Audio isn't available, so this is shown as text.")
        await("The road reopens on Monday.")
    }
}
