package com.arashsajjadi.vocabsprig.ui

import android.os.BatteryManager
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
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
        await("Add a model")
        await("Fake model")
        await("Apache-2.0")
        await("SHA-256:")
        await("free on this phone")
        await("Install from file")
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
        await("Add a model")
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
