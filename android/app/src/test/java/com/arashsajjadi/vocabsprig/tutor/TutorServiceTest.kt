package com.arashsajjadi.vocabsprig.tutor

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class TutorServiceTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val loader = FakeLoader()
    private val target = listOf(TargetWord("mitigate", listOf("mitigates", "mitigated")))
    private val state by lazy { TutorStateStore(File(folder.root, "state.json")) }
    private val models by lazy { ModelStore(File(folder.root, "models"), FakeModelFiles.catalog) { Long.MAX_VALUE / 2 } }

    private fun install() = runBlocking { models.install(ByteArrayInputStream(FakeModelFiles.bytes), null) }

    private fun TestScope.service(
        supported: Boolean = true,
        secondLook: Boolean? = null,
        store: ModelStore = models,
        deferReason: (Boolean) -> String? = { null },
    ): TutorService {
        val prompts = PromptRegistry(File("src/main/assets/tutor/prompts.json").readText())
        val coordinator = ResourceCoordinator(backgroundScope, closing = StandardTestDispatcher(testScheduler))
        return TutorService(
            store, loader, coordinator, prompts, ContextBuilder(prompts), state, "os-1", { supported }, secondLook, deferReason,
        )
    }

    private fun request(attempt: String) =
        TutorRequest(TutorTask.EVALUATE_SENTENCE, "Check.", attempt = attempt)

    @Test
    fun withoutASupportedProcessorOrModelNothingIsLoaded() = runTest {
        assertEquals(TutorStatus.Unsupported, service(supported = false).status())
        val service = service()
        assertEquals(TutorStatus.NoModel, service.status())
        assertEquals(Assessment.Unavailable, service.assess(request("Trees mitigate heat."), target))
        assertTrue(runCatching { service.reply(TutorRequest(TutorTask.FOLLOW_UP, "Why?")).toList() }.exceptionOrNull() is TutorUnavailable)
        assertTrue(loader.loads.isEmpty())
    }

    @Test
    fun anUntunedModelUsesTheMainProcessorAndATunedOneItsChoice() = runTest {
        install()
        val service = service()
        assertEquals(ModelSettings(Compute.CPU), (service.status() as TutorStatus.Ready).settings)
        state.update {
            it.copy(
                tuning = Tuning(
                    FakeModelFiles.catalog.models.single().sha256, "fake 1", "os-1", Compute.GPU, null, 10, 10, 0,
                    true, emptyList(), policy = TUNING_POLICY,
                ),
            )
        }
        assertEquals(Compute.GPU, (service.status() as TutorStatus.Ready).settings.compute)
        state.update { it.copy(preferCpu = true) }
        assertEquals(Compute.CPU, (service.status() as TutorStatus.Ready).settings.compute)
        // A processor the app closed on is not used until tested again.
        state.update { it.copy(tuning = null, preferCpu = false, unsafe = setOf(Compute.CPU)) }
        assertEquals(TutorStatus.Stopped, service.status())
        assertEquals(Assessment.Unavailable, service.assess(request("Trees mitigate heat."), target))
    }

    @Test
    fun aHotPhoneStartsNoCheckAndLoadsNothing() = runTest {
        install()
        val service = service(deferReason = { "Too warm." })
        val error = runCatching { service.assess(request("Trees mitigate heat."), target) }.exceptionOrNull()
        assertTrue(error is TutorDeferred)
        assertEquals("Too warm.", error?.message)
        assertTrue(loader.loads.isEmpty())
    }

    @Test
    fun aMissingTargetIsFoundWithoutTheModel() = runTest {
        install()
        val result = service().assess(request("The dam helped."), target)
        assertEquals(Assessment.MissingTarget(target.single()), result)
        assertTrue(loader.loads.isEmpty())
    }

    @Test
    fun writingTooLongToCheckWholeIsNotJudged() = runTest {
        install()
        val long = "Trees can mitigate heat. ".repeat(70)
        val result = service().assess(request(long), listOf(TargetWord("mitigate", emptyList(), null)))
        assertEquals(Assessment.TooLong(InputGuard.MAX_CHECK_CHARS), result)
        assertTrue(loader.loads.isEmpty())
    }

    @Test
    fun anAnswerThatFailsValidationIsRetriedOnce() = runTest {
        install()
        var calls = 0
        loader.reply = { _, _, _ -> flow { emit(if (calls++ == 0) "{ nonsense" else record()) } }
        val judged = service().assess(request("Trees mitigate heat."), target) as Assessment.Judged
        assertEquals(2, calls)
        assertEquals("fake", judged.model)
        assertNotNull(loader.prompts.first().second)
        assertEquals(listOf(Compute.CPU), loader.loads.map { it.compute })
    }

    @Test
    fun theRetrySaysWhyTheFirstRecordWasRejected() = runTest {
        install()
        var calls = 0
        loader.reply = { _, _, _ ->
            val unchanged = record(grammar = "incorrect", required = true, corrected = "Trees mitigate heat.")
            flow { emit(if (calls++ == 0) unchanged else record()) }
        }
        assertTrue(service().assess(request("Trees mitigate heat."), target) is Assessment.Judged)
        val (first, second) = loader.prompts.map { it.first.message }
        assertTrue(first, "repeated the learner's words" !in first)
        assertTrue(second, "repeated the learner's words" in second)
    }

    @Test
    fun twoBadAnswersLeaveTheSentenceUnresolved() = runTest {
        install()
        loader.answer("I think it is good.")
        val result = service().assess(request("Trees mitigate heat."), target)
        assertTrue("$result", result is Assessment.Unresolved)
        assertEquals(2, loader.prompts.size)
    }

    @Test
    fun aRuntimeThatCannotConstrainOutputIsAskedWithoutTheSchema() = runTest {
        install()
        loader.reply = { _, _, schema -> flow { if (schema != null) error("no constraint support") else emit(record()) } }
        assertTrue(service().assess(request("Trees mitigate heat."), target) is Assessment.Judged)
        assertNull(loader.prompts.last().second)
    }

    @Test
    fun theModelsOwnSettingDecidesOnASecondLook() = runTest {
        install()
        loader.reply = { _, prompt, _ ->
            flow {
                val second = "acceptable exactly as written" in prompt.message
                emit(if (second) """{"acceptable":true}""" else record(grammar = "incorrect", required = true, corrected = "Trees mitigate the heat."))
            }
        }
        val attempt = request("Trees mitigates the heat.")
        val once = (service().assess(attempt, emptyList()) as Assessment.Judged).evaluation
        assertEquals(true, once.correctionRequired)

        val checkingTwice = ModelStore(File(folder.root, "models"), FakeModelFiles.checkingTwice) { Long.MAX_VALUE / 2 }
        val twice = (service(store = checkingTwice).assess(attempt, emptyList()) as Assessment.Judged).evaluation
        assertEquals(false, twice.correctionRequired)
        assertTrue(checkingTwice.catalog.models.single().secondLook)
    }

    @Test
    fun aSecondLookThatAcceptsTheTextTurnsACorrectionIntoDoubt() = runTest {
        install()
        var verdict = """{"acceptable":true}"""
        loader.reply = { _, prompt, _ ->
            flow {
                val second = "acceptable exactly as written" in prompt.message
                emit(if (second) verdict else record(grammar = "incorrect", required = true, corrected = "Trees mitigate the heat."))
            }
        }
        val service = service(secondLook = true)
        val attempt = request("Trees mitigates the heat.")
        val doubted = (service.assess(attempt, emptyList()) as Assessment.Judged).evaluation
        assertEquals(false, doubted.correctionRequired)
        assertEquals(Judgement.UNCERTAIN, doubted.grammar)
        assertEquals("Trees mitigate the heat.", doubted.optionalImprovement)
        assertTrue("Trees mitigates the heat." in loader.prompts.last().first.message)

        for (other in listOf("""{"acceptable":false}""", "no idea")) {
            verdict = other
            val kept = (service.assess(attempt, emptyList()) as Assessment.Judged).evaluation
            assertEquals(true, kept.correctionRequired)
        }
    }

    @Test
    fun repliesStreamPieceByPiece() = runTest {
        install()
        loader.answer("Imply ", "means suggest.")
        val pieces = service().reply(TutorRequest(TutorTask.FOLLOW_UP, "Why is that?")).toList()
        assertEquals(listOf("Imply ", "means suggest."), pieces)
        assertNull(state.read().loading)
    }
}
