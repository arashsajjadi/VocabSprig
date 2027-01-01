package com.arashsajjadi.vocabsprig.ui

import android.os.Looper
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
import com.arashsajjadi.vocabsprig.tutor.FakeLoader
import com.arashsajjadi.vocabsprig.tutor.FakeModelFiles
import com.arashsajjadi.vocabsprig.tutor.TutorModule
import com.arashsajjadi.vocabsprig.ui.session.SessionScreen
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import java.io.ByteArrayInputStream
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** U10: the meaning stays hidden until asked for, and a known word can be claimed before or after. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp", shadows = [WorkingTextToSpeech::class])
class StudyCardTest {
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

    private fun state(senseId: String) = runBlocking { graph.store.senseState(senseId) }

    /** Waits for what the screen does not show, running the main-thread work that brings it about. */
    private fun settle(what: String, condition: () -> Boolean) = compose.waitUntil(what, 30_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    /** A lesson session of two study cards. */
    private fun twoCards(): List<String> = runBlocking {
        val today = StudyDay.of(graph.clock.nowMs(), graph.clock.zone())
        graph.store.setGoal(GoalSpec("g", 0, "general", GoalMetric.RETAINED, 100, 30, 127, today))
        val senses = graph.content.collectionSenseIds("starter-flood").take(2)
        val dao = graph.learnerDatabase.dao()
        dao.saveSession(
            SessionEntity("cards", "lesson", graph.clock.nowMs(), null, graph.store.today(), "active", 1, "Cards", null, 0),
        )
        dao.saveItems(
            senses.mapIndexed { position, sense ->
                val step = PlannedStep(StepKind.STUDY, Reason.NEW_TO_YOU, Purpose.LEARNING, senseId = sense)
                SessionItemEntity(
                    sessionId = "cards", position = position, kind = step.kind.name, exerciseId = null,
                    senseId = sense, purpose = step.purpose.name, attemptToken = "cards:$position",
                    status = "pending", payload = Json.encodeToString(ItemState.serializer(), ItemState(step)),
                )
            },
        )
        senses
    }

    @Test
    fun theMeaningIsRevealedSavedAndPractisedOrClaimedBlind() {
        val senses = twoCards()
        val first = runBlocking { graph.content.detail(senses[0])!! }
        val spoken = mutableListOf<String>()
        var finished = false
        compose.setContent {
            VocabSprigTheme(ThemeMode.LIGHT) {
                SessionScreen(
                    graph, "cards", onFinished = { finished = true }, onExit = {}, onCheckWriting = {},
                    onPronounce = { spoken += it },
                    onAskTutor = {},
                )
            }
        }

        await("Show the meaning")
        assertTrue(!exists(first.sense.definition!!))
        click("Show the meaning")
        await(first.sense.definition!!)
        click("Save")
        await("Saved ✓")
        click("More examples")
        click("Practise saying it")
        assertEquals(listOf(senses[0]), spoken)
        click("Practise")

        val second = runBlocking { graph.content.detail(senses[1])!! }
        await(second.sense.lemma)
        await("If you say you already know it, a check in a later session confirms it.")
        click("I already know this")
        settle("the session ends") { finished }

        assertTrue(state(senses[0]).saved)
        assertNotNull(state(senses[0]).instructedAtMs)
        assertTrue(state(senses[1]).blindCheckPending)
        assertEquals(null, state(senses[1]).instructedAtMs)
    }

    @Test
    fun theWordAndItsExampleCanBeHeardAndPutInASentence() {
        addOfflineVoice()
        graph.tutorFactory = { TutorModule(graph, FakeLoader(), FakeModelFiles.catalog, supported = { true }) }
        runBlocking { graph.tutor.models.install(ByteArrayInputStream(FakeModelFiles.bytes), null) }
        val senses = twoCards()
        val first = runBlocking { graph.content.detail(senses[0])!! }
        var asked: String? = null
        compose.setContent {
            VocabSprigTheme(ThemeMode.LIGHT) {
                SessionScreen(graph, "cards", {}, {}, {}, {}, { asked = it })
            }
        }

        click("Play")
        settle("the word is said") { spokenAloud().lastOrNull() == first.sense.lemma }
        click("Play slowly")
        click("Show the meaning")
        click(first.studyExamples.first())
        settle("the example is said") { spokenAloud().lastOrNull() == first.studyExamples.first() }
        click("Use it in a sentence")
        assertEquals(senses[0], asked)
    }
}
