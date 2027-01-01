package com.arashsajjadi.vocabsprig.ui

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.data.Settings
import com.arashsajjadi.vocabsprig.learning.Skill
import com.arashsajjadi.vocabsprig.tutor.FakeLoader
import com.arashsajjadi.vocabsprig.tutor.FakeModelFiles
import com.arashsajjadi.vocabsprig.tutor.TutorHandoff
import com.arashsajjadi.vocabsprig.tutor.TutorModule
import com.arashsajjadi.vocabsprig.tutor.record
import com.arashsajjadi.vocabsprig.ui.tutor.ModelState
import com.arashsajjadi.vocabsprig.ui.tutor.SentenceViewModel
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayInputStream

/**
 * Sentence practice through the real screen logic, database and word list. A fake runtime stands in for the
 * model, so these check what is asked and kept, not the quality of verdicts.
 */
@RunWith(RobolectricTestRunner::class)
class SentencePracticeTest {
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

    private fun senseId(word: String, pos: String) =
        runBlocking { graph.content.matches(word).first { it.lemma == word && it.pos == pos }.id }

    private fun open(senseId: String?, model: ModelState = ModelState.READY) = SentenceViewModel(graph, senseId).also { vm ->
        await { !vm.ui.value.loading && vm.ui.value.model == model }
    }

    private fun SentenceViewModel.submit(sentence: String) {
        val before = ui.value.checked?.id
        check(sentence)
        await { !ui.value.busy && ui.value.checked?.id != before }
    }

    private fun SentenceViewModel.question(text: String) {
        ask(text)
        await { !ui.value.busy }
    }

    private val checked get() = loader.prompts.last().first

    private fun usage(senseId: String) = runBlocking { graph.store.senseState(senseId).skills[Skill.USAGE] }

    @Test
    fun aSentenceIsJudgedAgainstTheObjectiveAndQuestionsAreLimited() {
        val vm = open(senseId("imply", "verb"))
        loader.answer(record())
        vm.submit("Her silence implied that she agreed.")
        assertEquals("Correct.", vm.ui.value.checked!!.feedback)
        assertTrue(checked.message, "Task: Write your own sentence with \u201Cimply\u201D as a verb." in checked.message)
        assertTrue("Learner's text: \"Her silence implied that she agreed.\"" in checked.message)

        loader.answer("The verb agrees with its subject.")
        vm.question("Why is it correct?")
        assertTrue("Feedback shown: Correct." in checked.message)
        assertTrue(checked.history.isEmpty())
        loader.answer("Yes, you could.")
        vm.question("Could I use the present tense?")
        assertEquals(listOf("Why is it correct?", "The verb agrees with its subject."), checked.history.map { it.text })

        val asked = loader.prompts.size
        vm.ask("And the past?")
        assertEquals(asked, loader.prompts.size)
        assertEquals(2, vm.ui.value.checked!!.followUps.size)

        // The sentence and the answers are kept for this word and shown on a later visit.
        val later = open(senseId("imply", "verb"))
        assertEquals(6, later.ui.value.earlier.size)
    }

    @Test
    fun aFirstClearVerdictCountsTowardUsageOnlyAndAFlagWithdrawsIt() {
        val imply = senseId("imply", "verb")
        val vm = open(imply)
        loader.answer(record())
        vm.submit("Her silence implied that she agreed.")
        assertEquals(1 to 1, usage(imply)!!.let { it.successes to it.attempts })
        assertTrue(runBlocking { graph.store.senseState(imply) }.memory.isEmpty())

        vm.flag(vm.ui.value.checked!!.id, "Wrong or misleading")
        await { usage(imply) == null }

        // A rewrite after feedback is practice, not evidence.
        loader.answer(record())
        vm.submit("His tone implied doubt.")
        assertNull(usage(imply))
    }

    @Test
    fun theRightSentenceWithTheWrongWordClassIsNotCalledWrong() {
        val vm = open(senseId("appeal", "noun"))
        loader.answer(
            record(
                usedAs = "verb", wording = "unnatural", required = true,
                corrected = "We filed an appeal against the decision.",
            ),
        )
        vm.submit("We appealed the decision.")
        val feedback = vm.ui.value.checked!!.feedback
        assertTrue(
            feedback,
            feedback.startsWith(
                "Your sentence is correct, but you used \u201Cappeal\u201D as a verb. Try using it as a noun.",
            ),
        )
        assertFalse(feedback, "Corrected:" in feedback)
        // It still shows the noun was not produced.
        assertEquals(0 to 1, usage(senseId("appeal", "noun"))!!.let { it.successes to it.attempts })
    }

    @Test
    fun aSentenceWithoutTheWordIsReturnedWithoutTheModel() {
        val vm = open(senseId("imply", "verb"))
        vm.submit("The sky was dark and heavy.")
        assertTrue("doesn't use \"imply\"" in vm.ui.value.checked!!.feedback)
        assertFalse(vm.ui.value.checked!!.judged)
        assertTrue(loader.prompts.isEmpty())
    }

    @Test
    fun withoutAModelAnExampleIsOfferedInstead() {
        graph.tutor.models.remove(FakeModelFiles.catalog.models.single())
        val vm = open(senseId("imply", "verb"), ModelState.MISSING)
        vm.submit("Her silence implied that she agreed.")
        val feedback = vm.ui.value.checked!!.feedback
        assertTrue(feedback, "isn't judged" in feedback && "Compare with this example:" in feedback)
        assertTrue(loader.loads.isEmpty())
    }

    @Test
    fun aStoppedAnswerIsKept() {
        val vm = open(senseId("imply", "verb"))
        loader.answer(record())
        vm.submit("Her silence implied that she agreed.")
        loader.reply = { _, _, _ -> flow { emit("The verb"); awaitCancellation() } }
        vm.ask("Why is it correct?")
        await { vm.ui.value.checked!!.followUps.single().answer == "The verb" }
        vm.stop()
        await { !vm.ui.value.busy }
        assertEquals("The verb …(stopped)", vm.ui.value.checked!!.followUps.single().answer)
    }

    @Test
    fun aFlaggedVerdictIsHiddenAndRecordedOnlyOnThePhone() = runBlocking<Unit> {
        val vm = open(senseId("imply", "verb"))
        loader.answer(record())
        vm.submit("Her silence implied that she agreed.")
        val id = vm.ui.value.checked!!.id
        vm.flag(id, "Wrong or misleading")
        await { vm.ui.value.checked!!.hidden }
        val flag = graph.learnerDatabase.dao().flags().single { it.targetId == id }
        assertEquals("ai_response", flag.kind)
        assertNull(flag.note)
        assertTrue(open(senseId("imply", "verb")).ui.value.earlier.none { it.id == id })
    }

    @Test
    fun withHistoryOffNothingIsSaved() = runBlocking<Unit> {
        graph.settings.update { it.copy(tutorHistory = false) }
        val vm = open(senseId("imply", "verb"))
        loader.answer(record())
        vm.submit("Her silence implied that she agreed.")
        assertTrue(graph.learnerDatabase.dao().conversations().isEmpty())
    }

    @Test
    fun wordsAboutSelfHarmPointToRealHelpWithoutTheModel() {
        val vm = open(senseId("imply", "verb"))
        vm.submit("I want to die.")
        assertTrue("emergency" in vm.ui.value.checked!!.feedback)
        assertTrue(loader.prompts.isEmpty())
        assertTrue(loader.loads.isEmpty())
    }

    @Test
    fun writingFromALessonIsCheckedAtOnceAgainstItsTask() {
        val imply = senseId("imply", "verb")
        graph.tutorHandoff = TutorHandoff(imply, task = "Write an email to a neighbour.", attempt = "He implied it.")
        loader.answer(record())
        val vm = open(imply)
        await { vm.ui.value.checked != null && !vm.ui.value.busy }
        assertEquals("He implied it.", vm.ui.value.checked!!.sentence)
        assertEquals("He implied it.", vm.ui.value.prefill)
        assertTrue("Task: Write an email to a neighbour." in checked.message)
    }

    @Test
    fun beforeAnyStudyAStarterWordIsOfferedSoPracticeIsNeverADeadEnd() {
        val vm = open(null)
        await { vm.ui.value.word != null }
        val starter = runBlocking { graph.content.collectionSenseIds("starter-flood") }
        assertTrue(vm.ui.value.word!!.senseId in starter)
        assertFalse(vm.ui.value.nothingReady)
    }
}
