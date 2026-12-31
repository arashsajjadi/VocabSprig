package com.arashsajjadi.vocabsprig.ui

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.data.Settings
import com.arashsajjadi.vocabsprig.tutor.FakeLoader
import com.arashsajjadi.vocabsprig.tutor.FakeModelFiles
import com.arashsajjadi.vocabsprig.tutor.TutorHandoff
import com.arashsajjadi.vocabsprig.tutor.TutorModule
import com.arashsajjadi.vocabsprig.tutor.record
import com.arashsajjadi.vocabsprig.ui.tutor.ModelState
import com.arashsajjadi.vocabsprig.ui.tutor.TutorViewModel
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayInputStream

/**
 * The mandatory multi-turn thread through the real screen logic, database and word list. A fake runtime
 * stands in for the model, so these check context and record keeping, not the quality of answers.
 */
@RunWith(RobolectricTestRunner::class)
class TutorConversationTest {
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

    private fun await(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 20_000
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "timed out" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    private fun senseId(word: String) = runBlocking { graph.content.matches(word).first { it.lemma == word }.id }

    private fun open(senseId: String?) = TutorViewModel(graph, senseId).also { vm ->
        await { !vm.ui.value.loading && vm.ui.value.model == ModelState.READY }
    }

    private fun TutorViewModel.say(text: String) {
        val before = ui.value.messages.size
        send(text)
        await { !ui.value.busy && ui.value.messages.size >= before + 2 }
    }

    private fun lastPrompt() = loader.prompts.last().first

    @Test
    fun aThreadKeepsItsContextAcrossUnloadAndAnotherWordStartsClean() {
        val imply = senseId("imply")
        val thread = open(imply)

        loader.answer("Imply means to suggest; infer means to conclude.")
        thread.say("How are imply and infer different?")
        assertTrue("Word 1: imply" in lastPrompt().message)
        assertTrue("Word 2: infer" in lastPrompt().message)
        assertTrue("decisive difference" in lastPrompt().system)
        assertTrue(lastPrompt().history.isEmpty())

        loader.answer("A speaker hints. A listener works it out.")
        thread.say("I still don't understand.")
        assertTrue("simpler language" in lastPrompt().system)
        assertEquals("How are imply and infer different?", lastPrompt().history.first().text)

        // The model is unloaded and the screen opened again; the thread comes back from the database.
        graph.tutor.coordinator.release()
        await { !graph.tutor.coordinator.isLoaded }
        val reopened = open(imply)
        assertEquals(thread.ui.value.messages.map { it.text }, reopened.ui.value.messages.map { it.text })

        loader.answer("Write one sentence using imply.")
        reopened.say("Can you test me?")
        assertTrue(reopened.ui.value.awaitingAnswer)
        assertTrue("Request an original sentence" in lastPrompt().system)
        assertEquals(4, lastPrompt().history.size)

        loader.answer(record())
        reopened.say("Her silence implied that she agreed.")
        assertEquals("Correct.", reopened.ui.value.messages.last().text)
        assertTrue("Learner's text: \"Her silence implied that she agreed.\"" in lastPrompt().message)
        assertTrue(!reopened.ui.value.awaitingAnswer)

        val other = open(senseId("mitigate"))
        assertTrue(other.ui.value.messages.isEmpty())
        loader.answer("It means to make something less severe.")
        other.say("What does this word mean?")
        assertTrue(lastPrompt().history.isEmpty())
        assertTrue("mitigate" in lastPrompt().message)
        assertTrue("imply" !in lastPrompt().message)
    }

    @Test
    fun aQuestionDuringATaskDoesNotDropIt() {
        val thread = open(senseId("imply"))
        loader.answer("Write one sentence using imply.")
        thread.say("Test me")
        loader.answer("To suggest something without saying it.")
        thread.say("What does imply mean?")
        assertTrue(thread.ui.value.awaitingAnswer)

        loader.answer(record())
        thread.say("His tone implied that the answer was no.")
        assertEquals("Correct.", thread.ui.value.messages.last().text)
        assertTrue(!thread.ui.value.awaitingAnswer)
    }

    @Test
    fun aSentenceWithoutTheWordIsReturnedWithoutTheModel() {
        val thread = open(senseId("imply"))
        loader.answer("Write one sentence using imply.")
        thread.say("Test me")
        val asked = loader.prompts.size
        thread.say("The sky was dark and heavy.")
        assertEquals(asked, loader.prompts.size)
        assertTrue("doesn't use \"imply\"" in thread.ui.value.messages.last().text)
        assertTrue(thread.ui.value.awaitingAnswer)
        assertTrue(!thread.ui.value.messages.last().flaggable)
    }

    @Test
    fun aStoppedAnswerIsKeptAndCanBeAskedAgain() {
        val thread = open(senseId("imply"))
        loader.reply = { _, _, _ -> flow { emit("Imply means to"); awaitCancellation() } }
        thread.send("What does this word mean?")
        await { thread.ui.value.messages.lastOrNull()?.text == "Imply means to" }
        thread.stop()
        await { !thread.ui.value.busy }
        assertEquals("Imply means to …(stopped)", thread.ui.value.messages.last().text)
        assertTrue(thread.ui.value.canRetry)

        loader.answer("Imply means to suggest.")
        thread.retry()
        await { !thread.ui.value.busy && thread.ui.value.messages.last().text == "Imply means to suggest." }
        assertEquals(1, thread.ui.value.messages.count { it.fromLearner })
        assertTrue(lastPrompt().history.isEmpty())
    }

    @Test
    fun aLongerAnswerIsGivenOnlyWhenAsked() {
        val thread = open(senseId("imply"))
        thread.say("Please explain it in detail")
        assertEquals(256, lastPrompt().maxOutputTokens)
        thread.say("Why?")
        assertEquals(96, lastPrompt().maxOutputTokens)
    }

    @Test
    fun aFlaggedAnswerIsHiddenAndRecordedLocally() = runBlocking<Unit> {
        val thread = open(senseId("imply"))
        loader.answer("Something wrong.")
        thread.say("What does this word mean?")
        val answer = thread.ui.value.messages.last()
        thread.flag(answer.id, "Wrong or misleading")
        await { thread.ui.value.messages.none { it.id == answer.id } }
        val flag = graph.learnerDatabase.dao().flags().single { it.targetId == answer.id }
        assertEquals("ai_response", flag.kind)
        assertNull(flag.note)
        assertTrue(open(senseId("imply")).ui.value.messages.none { it.id == answer.id })
    }

    @Test
    fun withHistoryOffNothingIsSaved() = runBlocking<Unit> {
        graph.settings.update { it.copy(tutorHistory = false) }
        val thread = open(senseId("imply"))
        thread.say("What does this word mean?")
        assertTrue(graph.learnerDatabase.dao().conversations().isEmpty())
        assertTrue(open(senseId("imply")).ui.value.messages.isEmpty())
    }

    @Test
    fun aMessageAboutSelfHarmPointsToRealHelpWithoutTheModel() {
        val thread = open(null)
        thread.say("I want to die")
        assertTrue("emergency" in thread.ui.value.messages.last().text)
        assertTrue(loader.prompts.isEmpty())
        assertTrue(loader.loads.isEmpty())
    }

    @Test
    fun aFollowUpAfterAQuizWaitsForTheQuestionAndKeepsTheExercise() {
        val imply = senseId("imply")
        graph.tutorHandoff = TutorHandoff(imply, exercise = "Her silence ___ agreement. Expected answer: implied", attempt = "inferred")
        val thread = open(imply)
        assertTrue("the quiz answer is not graded as the learner's writing", loader.prompts.isEmpty())
        loader.answer("Infer is what a listener does.")
        thread.say("Why is inferred wrong?")
        assertTrue("Current exercise: Her silence ___ agreement." in lastPrompt().message)
        assertTrue("Learner's text: \"inferred\"" in lastPrompt().message)
        loader.answer("A speaker implies.")
        thread.say("Can you show me another way?")
        assertTrue("Current exercise:" in lastPrompt().message)
        loader.answer("Write a sentence with imply.")
        thread.say("Test me")
        assertTrue("a new task replaces the quiz item", "Current exercise:" !in lastPrompt().message)
    }

    @Test
    fun aHandedOverSentenceAboutSelfHarmIsNotGraded() {
        val imply = senseId("imply")
        graph.tutorHandoff = TutorHandoff(imply, exercise = "Write one sentence.", attempt = "I want to die.", checkAttempt = true)
        val thread = open(imply)
        await { thread.ui.value.messages.size == 2 && !thread.ui.value.busy }
        assertTrue("emergency" in thread.ui.value.messages.last().text)
        assertTrue(loader.prompts.isEmpty())
    }
}
