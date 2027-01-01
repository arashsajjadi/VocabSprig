package com.arashsajjadi.vocabsprig.ui

import android.content.Intent
import android.net.Uri
import android.os.BatteryManager
import android.os.Looper
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.tutor.Compute
import com.arashsajjadi.vocabsprig.tutor.FakeLoader
import com.arashsajjadi.vocabsprig.tutor.FakeModelFiles
import com.arashsajjadi.vocabsprig.tutor.TutorModule
import com.arashsajjadi.vocabsprig.tutor.record
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import com.arashsajjadi.vocabsprig.ui.tutor.ModelScreen
import com.arashsajjadi.vocabsprig.ui.tutor.ModelViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.io.ByteArrayInputStream
import java.time.Duration

/** U06 and U24: add a model, watch it being tested, read what was measured, choose a processor, remove it. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h4000dp")
class ModelScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<VocabSprigApp>()
    private val graph = app.graph
    private val loader = FakeLoader()
    private val gate = CompletableDeferred<Unit>()

    @Before
    fun model() {
        val battery = app.getSystemService(BatteryManager::class.java)
        shadowOf(battery).setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY, 90)
        shadowOf(battery).setIsCharging(true)
        graph.tutorFactory = { TutorModule(graph, loader, FakeModelFiles.catalog, supported = { true }) }
        loader.reply = { settings, prompt, _ ->
            flow {
                gate.await()
                // The test times the answers, so they take time: less on the graphics processor.
                ShadowSystemClock.advanceBy(Duration.ofMillis(if (settings.compute == Compute.GPU) 100 else 900))
                emit(
                    when {
                        "Trees helps" in prompt.message ->
                            record(grammar = "incorrect", required = true, corrected = "Trees help to mitigate the heat.")
                        "We discussed the plan" in prompt.message || "We appealed" in prompt.message -> record()
                        else -> "Hello! Write me a sentence."
                    },
                )
            }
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

    private fun show() = compose.setContent { VocabSprigTheme(ThemeMode.LIGHT) { ModelScreen(graph) } }

    private fun install() = runBlocking { graph.tutor.models.install(ByteArrayInputStream(FakeModelFiles.bytes), null) }

    @Test
    fun anEmptyPhoneShowsWhatCanBeAddedAndHow() {
        show()
        listOf("Add a model", "Choose the downloaded file", "Storage free", "Fake model", "Suits this phone", "No model",
            "In use now").forEach(::await)
        click("Details")
        await("SHA-256:")
        await("Apache-2.0")
    }

    @Test
    fun downloadingOpensThePinnedFileInTheBrowser() {
        show()
        click("Download Fake model")
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, opened.action)
        assertEquals("https://example.org/fake/resolve/0000000000/fake.litertlm?download=true", opened.dataString)
        await("choose it")
    }

    @Test
    fun aWorkingModelStaysUntilItsReplacementPassesTheTest() {
        gate.complete(Unit)
        val (model, second) = twoModels()
        model.refresh()
        until(model) { model.ui.value.current != null }
        model.optimise(model.ui.value.current!!, retest = false)
        until(model) { !model.ui.value.busy && model.ui.value.tuning != null }

        add(model, second)
        until(model) { !model.ui.value.busy && model.ui.value.waiting?.spec?.id == "second" }
        assertEquals("fake", model.ui.value.current?.spec?.id)

        model.optimise(model.ui.value.waiting!!, retest = false)
        until(model) { !model.ui.value.busy && model.ui.value.current?.spec?.id == "second" && model.ui.value.waiting == null }
        assertEquals(listOf("second"), graph.tutor.models.installed().map { it.spec.id })
    }

    @Test
    fun aModelNeverTestedStaysWhileItsHighEndReplacementWaitsForItsTest() {
        val (model, second) = twoModels(extra = ""","highEnd":true""")
        add(model, second)
        until(model) { !model.ui.value.busy && model.ui.value.waiting?.spec?.id == "second" }
        assertEquals("fake", model.ui.value.current?.spec?.id)
        assertEquals(setOf("fake", "second"), graph.tutor.models.installed().map { it.spec.id }.toSet())
    }

    /** The fake model installed, and a catalogue that also accepts a second one. */
    private fun twoModels(extra: String = ""): Pair<ModelViewModel, ByteArray> {
        val second = "a second fake model".encodeToByteArray()
        graph.tutorFactory = { TutorModule(graph, loader, FakeModelFiles.withSecond(second, extra), supported = { true }) }
        install()
        return ModelViewModel(graph) to second
    }

    private fun add(model: ModelViewModel, bytes: ByteArray) {
        val file = Uri.parse("content://downloads/second.litertlm")
        shadowOf(app.contentResolver).registerInputStream(file, ByteArrayInputStream(bytes))
        model.install(app.contentResolver, file)
    }

    private fun until(model: ModelViewModel, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 30_000
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "timed out: ${model.ui.value}" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    @Test
    fun aTestShowsItsStageAndCanBeCancelled() {
        install()
        show()
        click("Test on this phone")
        await("Testing on this phone")
        await("processor…")
        click("Cancel")
        await("Testing stopped.")
    }

    @Test
    fun aTestedModelShowsItsResultsAndCanBeKeptOnTheProcessorOrRemoved() {
        gate.complete(Unit)
        install()
        show()
        click("Test on this phone")
        await("Last test")
        listOf("Chosen", "First load", "Typical answer", "of 3 correct", "Hello! Write me a sentence.", "Listen").forEach(::await)
        click("Use the main processor instead")
        click("Let the app choose the processor")
        click("Remove model")
        await("Remove Fake model?")
        compose.onNode(hasText("Remove") and hasClickAction()).performClick()
        await("In use now")
    }

    @Test
    fun aProcessorThatFailsIsNamedWithoutTheRuntimesErrorText() {
        gate.complete(Unit)
        loader.failLoad = setOf(Compute.GPU)
        install()
        show()
        click("Test on this phone")
        await("Graphics processor: didn't work on this phone")
        compose.onNode(hasText("this processor failed", substring = true)).assertDoesNotExist()
    }

    @Test
    fun aMainProcessorThatFailedIsNotOfferedInstead() {
        gate.complete(Unit)
        loader.failLoad = setOf(Compute.CPU)
        install()
        show()
        click("Test on this phone")
        await("Main processor: didn't work on this phone")
        compose.onNode(hasText("Use the main processor instead")).assertDoesNotExist()
    }
}
