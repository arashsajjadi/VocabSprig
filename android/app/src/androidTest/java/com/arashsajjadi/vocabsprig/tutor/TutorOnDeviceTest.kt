package com.arashsajjadi.vocabsprig.tutor

import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.ui.tutor.ModelState
import com.arashsajjadi.vocabsprig.ui.tutor.TutorViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

private const val TAG = "VocabSprigTutor"

/**
 * The mandatory tutor thread on a device with the real model, through the app's screen logic and
 * database. Run by hand; it deletes saved tutor threads. Push the model first:
 * `adb push model.litertlm /data/local/tmp/vocabsprig/model.litertlm`. The transcript and timings are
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

    private fun open(senseId: String?): TutorViewModel {
        lateinit var model: TutorViewModel
        onMain { model = TutorViewModel(graph, senseId) }
        await("the thread to open") { !model.ui.value.loading && model.ui.value.model == ModelState.READY }
        return model
    }

    /** Sends a message and records the reply with the time to the first words and to the end. */
    private fun TutorViewModel.say(text: String): String {
        val before = ui.value.messages.size
        val started = SystemClock.elapsedRealtime()
        var first: Long? = null
        onMain { send(text) }
        await("a reply to \"$text\"") {
            val last = ui.value.messages.lastOrNull()
            if (first == null && ui.value.messages.size >= before + 2 && last != null && !last.fromLearner &&
                last.text.isNotEmpty() && !last.text.startsWith("Checking")
            ) {
                first = SystemClock.elapsedRealtime() - started
            }
            !ui.value.busy && ui.value.messages.size >= before + 2
        }
        val reply = ui.value.messages.last().text
        log("> $text")
        log("< ${reply.replace("\n", " / ")}")
        log("  first words ${first ?: "-"} ms, done ${SystemClock.elapsedRealtime() - started} ms, awaiting=${ui.value.awaitingAnswer}")
        return reply
    }

    private fun sense(word: String) = runBlocking { graph.content.matches(word).first { it.lemma == word }.id }

    @Test
    fun theRegressionThreadWorksWithTheRealModel() = runBlocking {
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

        val imply = sense("imply")
        val thread = open(imply)
        thread.say("How are imply and infer different?")
        thread.say("I still don't understand.")
        log("Memory with the model loaded: ${Debug.getPss() / 1024} MB PSS")

        // Unloaded and reopened: the thread comes back from the database.
        tutor.coordinator.release()
        await("the model to unload") { !tutor.coordinator.isLoaded }
        log("Memory after release: ${Debug.getPss() / 1024} MB PSS")
        val reopened = open(imply)
        assertEquals(thread.ui.value.messages.map { it.text }, reopened.ui.value.messages.map { it.text })

        reopened.say("Can you test me?")
        assertTrue(reopened.ui.value.awaitingAnswer)
        val confirmation = reopened.say("By checking her watch, she implied that it was time to leave.")
        assertTrue(confirmation, confirmation.startsWith("Correct"))
        reopened.say("Please explain it in detail.")
        reopened.say("Test me.")
        assertTrue("doesn't use" in reopened.say("The sky was dark and heavy."))

        // Stopping midway keeps the partial answer and it can be asked again.
        val before = reopened.ui.value.messages.size
        onMain { reopened.send("What does infer mean?") }
        await("the first words") {
            reopened.ui.value.messages.size >= before + 2 && reopened.ui.value.messages.last().text.isNotEmpty()
        }
        onMain { reopened.stop() }
        await("the stop") { !reopened.ui.value.busy }
        val stopped = reopened.ui.value.messages.last().text
        log("Stopped midway: $stopped")
        if (reopened.ui.value.canRetry) {
            onMain { reopened.retry() }
            await("the retry") { !reopened.ui.value.busy }
            log("Retried: ${reopened.ui.value.messages.last().text.replace("\n", " / ")}")
        }

        val mitigate = open(sense("mitigate"))
        assertTrue(mitigate.ui.value.messages.isEmpty())
        mitigate.say("What does this word mean?")
        mitigate.say("Test me.")
        mitigate.say("Our neighbourhood planted trees to mitigate the summer heat.")

        val general = open(null)
        general.say("I assisted to a conference last week. Is that right?")
        general.say("Why?")

        // Everything shown was saved, so it is there after a restart.
        val saved = tutor.threads.latest(imply)?.second.orEmpty()
        assertEquals(reopened.ui.value.messages.map { it.text }, saved.map { it.text })
        tutor.coordinator.release()
        log("Done.")
    }
}
