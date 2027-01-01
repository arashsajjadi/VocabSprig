package com.arashsajjadi.vocabsprig.tutor

import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.ui.tutor.ModelState
import com.arashsajjadi.vocabsprig.ui.tutor.SentenceViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

private const val TAG = "VocabSprigChecker"

/**
 * Sentence practice on a device with the real model, through the app's screen logic and database. Run by
 * hand; it deletes saved sentences. Push the model first:
 * `adb push model.litertlm /data/local/tmp/vocabsprig/model.litertlm`. The verdicts and timings are
 * written to files/tutor-device-report.txt (`adb shell run-as <package> cat files/tutor-device-report.txt`).
 */
@RunWith(AndroidJUnit4::class)
class TutorOnDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as VocabSprigApp
    private val graph = app.graph
    private val report = File(app.filesDir, "tutor-device-report.txt")

    private fun log(line: String) {
        Log.i(TAG, line)
        report.appendText(line + "\n")
    }

    private fun onMain(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private fun await(what: String, seconds: Long = 300, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + seconds * 1000
        while (!condition()) {
            check(SystemClock.elapsedRealtime() < deadline) { "Timed out waiting for $what" }
            SystemClock.sleep(50)
        }
    }

    private fun open(senseId: String): SentenceViewModel {
        lateinit var model: SentenceViewModel
        onMain { model = SentenceViewModel(graph, senseId) }
        await("sentence practice to open") { !model.ui.value.loading && model.ui.value.model == ModelState.READY }
        return model
    }

    /** Checks a sentence and records the feedback with the time it took. */
    private fun SentenceViewModel.submit(sentence: String): String {
        val before = ui.value.checked?.id
        val started = SystemClock.elapsedRealtime()
        onMain { check(sentence) }
        await("a verdict on \"$sentence\"") { !ui.value.busy && ui.value.checked?.id != before }
        val feedback = ui.value.checked!!.feedback
        log("> $sentence")
        log("< ${feedback.replace("\n", " / ")}")
        log("  done ${SystemClock.elapsedRealtime() - started} ms")
        return feedback
    }

    private fun SentenceViewModel.question(text: String) {
        val started = SystemClock.elapsedRealtime()
        var first: Long? = null
        onMain { ask(text) }
        await("an answer to \"$text\"") {
            if (first == null && !ui.value.checked?.followUps?.lastOrNull()?.answer.isNullOrEmpty()) {
                first = SystemClock.elapsedRealtime() - started
            }
            !ui.value.busy
        }
        log("? $text")
        log("< ${ui.value.checked!!.followUps.last().answer.replace("\n", " / ")}")
        log("  first words ${first ?: "-"} ms, done ${SystemClock.elapsedRealtime() - started} ms")
    }

    private fun sense(word: String, pos: String) =
        runBlocking { graph.content.matches(word).first { it.lemma == word && it.pos == pos }.id }

    @Test
    fun sentencePracticeWorksWithTheRealModel() = runBlocking {
        val source = File("/data/local/tmp/vocabsprig/model.litertlm")
        assumeTrue("no model pushed to ${source.path}", source.canRead())
        report.delete()
        log("Device: ${android.os.Build.MODEL}, API ${android.os.Build.VERSION.SDK_INT}, ${android.os.Build.SUPPORTED_ABIS.first()}")

        val tutor = graph.tutor
        if (tutor.models.installed().isEmpty()) {
            val started = SystemClock.elapsedRealtime()
            val result = source.inputStream().use { tutor.models.install(it, source.length()) }
            log("Install: $result in ${SystemClock.elapsedRealtime() - started} ms")
            assertTrue(result is InstallResult.Installed)
        }
        val outcome = tutor.optimiser.run(tutor.models.installed().first()) { log("Optimiser: $it") }
        log("Optimiser result: $outcome")
        log("Status: ${tutor.service.status()}")

        graph.learnerDatabase.dao().deleteAllMessages()
        graph.learnerDatabase.dao().deleteAllConversations()
        graph.settings.update { it.copy(tutorHistory = true) }

        val imply = sense("imply", "verb")
        val practice = open(imply)
        val right = practice.submit("By checking her watch, she implied that it was time to leave.")
        assertTrue(right, right.startsWith("Correct"))
        practice.question("Why is it correct?")
        assertTrue("doesn't use" in practice.submit("The sky was dark and heavy."))
        practice.submit("Her silence was implying us that she disagrees.")

        // Stopping midway keeps the partial answer.
        onMain { practice.ask("Can you explain the preposition?") }
        await("the first words") { !practice.ui.value.checked?.followUps?.lastOrNull()?.answer.isNullOrEmpty() }
        onMain { practice.stop() }
        await("the stop") { !practice.ui.value.busy }
        log("Stopped midway: ${practice.ui.value.checked!!.followUps.last().answer}")
        log("Memory with the model loaded: ${Debug.getPss() / 1024} MB PSS")

        // Unloaded and reopened: the checked sentences come back from the database.
        tutor.coordinator.release()
        val released = SystemClock.elapsedRealtime()
        tutor.coordinator.close() // Returns once the native close has finished.
        log("Model closed in ${SystemClock.elapsedRealtime() - released} ms")
        log("Memory after release: ${Debug.getPss() / 1024} MB PSS")
        val saved = tutor.threads.latest(imply)?.second.orEmpty()
        assertEquals(saved.map { it.text }, open(imply).ui.value.earlier.map { it.text })

        open(sense("appeal", "noun")).submit("We appealed the decision.")
        open(sense("mitigate", "verb")).submit("Our neighbourhood planted trees to mitigate the summer heat.")
        tutor.coordinator.release()
        log("Done.")
    }
}
