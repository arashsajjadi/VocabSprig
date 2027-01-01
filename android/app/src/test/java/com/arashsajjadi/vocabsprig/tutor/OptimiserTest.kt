package com.arashsajjadi.vocabsprig.tutor

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

/** Right answers to every probe, in the form the optimiser checks. */
private fun correctReply(message: String): String = when {
    "Trees helps" in message -> record(grammar = "incorrect", required = true, corrected = "Trees help to mitigate the heat.")
    "We discussed the plan" in message -> record()
    "We appealed" in message -> record()
    else -> "Hello! Write me a sentence."
}

@OptIn(ExperimentalCoroutinesApi::class)
class OptimiserTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val loader = FakeLoader()
    private val conditions = FakeConditions()
    private lateinit var state: TutorStateStore
    private lateinit var model: InstalledModel

    private fun TestScope.optimiser(budgetMs: Long = 90_000): Optimiser {
        state = TutorStateStore(File(folder.root, "state.json"))
        val store = ModelStore(File(folder.root, "models"), FakeModelFiles.catalog) { Long.MAX_VALUE / 2 }
        kotlinx.coroutines.runBlocking { store.install(ByteArrayInputStream(FakeModelFiles.bytes), null) }
        model = store.installed().single()
        val coordinator = ResourceCoordinator(backgroundScope, closing = StandardTestDispatcher(testScheduler))
        return Optimiser(
            loader, coordinator, ContextBuilder(PromptRegistry(File("src/main/assets/tutor/prompts.json").readText())),
            state, conditions, "fake 1", "os-1", elapsed = { currentTime }, now = { 1_000 }, budgetMs = budgetMs,
        )
    }

    private fun replyByProcessor(gpuMs: Long, cpuMs: Long, gpuCorrect: Boolean = true) {
        loader.reply = { settings, prompt, _ ->
            flow {
                val gpu = settings.compute == Compute.GPU
                delay(if (gpu) gpuMs else cpuMs)
                emit(if (gpu && !gpuCorrect) "imitate" else correctReply(prompt.message))
            }
        }
    }

    @Test
    fun theFastestSetupThatAnswersEveryProbeIsKept() = runTest {
        val optimiser = optimiser()
        replyByProcessor(gpuMs = 500, cpuMs = 2_000)
        val outcome = optimiser.run(model) {} as OptimiseOutcome.Done
        advanceUntilIdle()
        assertEquals(Compute.GPU, outcome.tuning.compute)
        assertEquals(500, outcome.tuning.medianMs)
        assertTrue(outcome.tuning.complete)
        assertEquals("Hello! Write me a sentence.", outcome.tuning.greeting)
        assertEquals(outcome.tuning, state.read().tuning)
    }

    @Test
    fun answersTooQuickToTimeStillLeadToAChoice() = runTest {
        val optimiser = optimiser()
        replyByProcessor(gpuMs = 0, cpuMs = 0)
        val outcome = optimiser.run(model) {} as OptimiseOutcome.Done
        assertEquals(0, outcome.tuning.medianMs)
        assertEquals(Compute.CPU, outcome.tuning.compute)
    }

    @Test
    fun aFasterProcessorThatAnswersWronglyIsNotChosen() = runTest {
        val optimiser = optimiser()
        replyByProcessor(gpuMs = 100, cpuMs = 900, gpuCorrect = false)
        val outcome = optimiser.run(model) {} as OptimiseOutcome.Done
        assertEquals(Compute.CPU, outcome.tuning.compute)
        assertEquals(4, outcome.tuning.threads)
    }

    @Test
    fun aProcessorThatCrashedWhileLoadingIsSkippedUntilARetest() = runTest {
        val optimiser = optimiser()
        replyByProcessor(gpuMs = 100, cpuMs = 900)
        state.update { it.copy(loading = Compute.GPU) }
        state.recover()
        assertEquals(setOf(Compute.GPU), state.read().unsafe)
        val outcome = optimiser.run(model) {} as OptimiseOutcome.Done
        assertEquals(Compute.CPU, outcome.tuning.compute)
        assertTrue(loader.loads.none { it.compute == Compute.GPU })
        assertEquals(false, outcome.tuning.complete)
        assertEquals("skipped: the app closed while loading it before", outcome.tuning.measurements.first().failure)
        val again = optimiser.run(model, retest = true) {} as OptimiseOutcome.Done
        assertEquals(Compute.GPU, again.tuning.compute)
    }

    @Test
    fun aFailedLoadFallsBackAndNothingWorkingIsReported() = runTest {
        val optimiser = optimiser()
        replyByProcessor(gpuMs = 100, cpuMs = 900)
        loader.failLoad = setOf(Compute.GPU)
        val outcome = optimiser.run(model) {} as OptimiseOutcome.Done
        assertEquals(Compute.CPU, outcome.tuning.compute)
        assertEquals("this processor failed", outcome.tuning.measurements.first().failure)
        loader.failLoad = setOf(Compute.GPU, Compute.CPU)
        assertTrue(optimiser.run(model) {} is OptimiseOutcome.NothingWorked)
        assertEquals("an earlier choice is dropped", null, state.read().tuning)
    }

    @Test
    fun whenEveryProcessorClosedTheAppTestingTriesThemAllAgain() = runTest {
        val optimiser = optimiser()
        replyByProcessor(gpuMs = 100, cpuMs = 900)
        state.update { it.copy(unsafe = setOf(Compute.GPU, Compute.CPU)) }
        val outcome = optimiser.run(model) {} as OptimiseOutcome.Done
        assertEquals(Compute.GPU, outcome.tuning.compute)
        assertTrue(state.read().unsafe.isEmpty())
    }

    @Test
    fun testingStopsAtTheTimeBudget() = runTest {
        val optimiser = optimiser(budgetMs = 10_000)
        replyByProcessor(gpuMs = 1_000, cpuMs = 30_000)
        val outcome = optimiser.run(model) {} as OptimiseOutcome.Done
        assertEquals(Compute.GPU, outcome.tuning.compute)
        assertEquals(false, outcome.tuning.complete)
        assertEquals("did not finish within the time budget", outcome.tuning.measurements.last().failure)
        assertTrue(currentTime < 20_000)
    }

    @Test
    fun aCloseCallIsTimedAgainAndGoesToTheMainProcessor() = runTest {
        val optimiser = optimiser()
        replyByProcessor(gpuMs = 1_000, cpuMs = 1_050)
        val outcome = optimiser.run(model) {} as OptimiseOutcome.Done
        assertEquals(Compute.CPU, outcome.tuning.compute)
        assertTrue(outcome.tuning.measurements.all { it.total == 5 })
    }

    @Test
    fun theOrderAlternatesBetweenTests() = runTest {
        val optimiser = optimiser()
        replyByProcessor(gpuMs = 100, cpuMs = 900)
        optimiser.run(model) {}
        loader.loads.clear()
        optimiser.run(model) {}
        assertEquals(Compute.CPU, loader.loads.first().compute)
    }

    @Test
    fun aLongerTestAlsoTriesAnotherThreadCount() = runTest {
        val optimiser = optimiser(budgetMs = 1_000)
        replyByProcessor(gpuMs = 100, cpuMs = 900)
        val outcome = optimiser.run(model, extended = true) {} as OptimiseOutcome.Done
        assertEquals(listOf(null, 4, 6), outcome.tuning.measurements.map { it.threads })
        assertTrue(outcome.tuning.complete)
    }

    @Test
    fun aWarmOrSavingPhoneDefersTesting() = runTest {
        val optimiser = optimiser()
        conditions.defer = "The phone is warm."
        assertEquals(OptimiseOutcome.Deferred("The phone is warm."), optimiser.run(model) {})
        assertTrue(loader.loads.isEmpty())
    }
}
