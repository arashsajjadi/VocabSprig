package com.arashsajjadi.vocabsprig.tutor

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest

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
        deferReason: (Long?) -> String? = { null },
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
        assertTrue(loader.loads.isEmpty())
    }

    @Test
    fun aHighEndModelIsUsedOnlyWithEnoughMemoryAndAfterPassingTheTest() = runTest {
        install()
        val spec = FakeModelFiles.highEnd.models.single()
        val small = ModelStore(File(folder.root, "models"), ModelCatalog(
            """{"version":1,"runtime":"fake 1","models":[{"id":"fake","name":"Fake model","role":"default",""" +
                """"fileName":"fake.litertlm","bytes":${spec.bytes},"sha256":"${spec.sha256}",""" +
                """"revision":"0000000000","licence":"Apache-2.0","source":"nowhere","minimumRamMb":16000,""" +
                """"highEnd":true}]}""",
        ), totalMemoryMb = { 8_000 })
        assertEquals("fake", (service(store = small).status() as TutorStatus.TooLittleMemory).model.id)

        val store = ModelStore(File(folder.root, "models"), FakeModelFiles.highEnd)
        val service = service(store = store)
        assertEquals(spec, (service.status() as TutorStatus.Untested).model)
        assertEquals(Assessment.Unavailable, service.assess(request("Trees mitigate heat."), target))
        assertTrue(loader.loads.isEmpty())

        fun passed(compute: Compute) = Measurement(compute, coldMs = 10, medianMs = 10, correct = 3, total = 3)
        fun tuned(vararg measurements: Measurement) = state.update {
            it.copy(
                tuning = Tuning(
                    spec.sha256, "fake 1", "os-1", Compute.GPU, null, 10, 10, 0, true, measurements.toList(),
                    policy = TUNING_POLICY,
                ),
                preferCpu = true,
            )
        }
        // The main processor didn't pass, so asking for it keeps the graphics processor.
        tuned(passed(Compute.GPU), Measurement(Compute.CPU, failure = "out of memory"))
        assertEquals(Compute.GPU, (service.status() as TutorStatus.Ready).settings.compute)
        tuned(passed(Compute.GPU), passed(Compute.CPU))
        assertEquals(Compute.CPU, (service.status() as TutorStatus.Ready).settings.compute)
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
        val sha = FakeModelFiles.catalog.models.single().sha256
        state.update { it.copy(tuning = null, preferCpu = false, unsafe = setOf(Setup(sha, Compute.CPU, false))) }
        assertEquals(TutorStatus.Stopped, service.status())
        assertEquals(Assessment.Unavailable, service.assess(request("Trees mitigate heat."), target))
    }

    @Test
    fun aModelThatFailedToLoadIsNotTriedAgainUntilItIsTested() = runTest {
        install()
        loader.failLoad = setOf(Compute.CPU)
        val service = service()
        val error = runCatching { service.assess(request("Trees mitigate heat."), target) }.exceptionOrNull()
        assertTrue("$error", error is TutorDeferred)
        assertTrue(runCatching { service.assess(request("Trees mitigate heat."), target) }.exceptionOrNull() is TutorDeferred)
        assertEquals(1, loader.loads.size)
        loader.failLoad = emptySet()
        loader.answer(record())
        service.forgetFailedLoad()
        assertTrue(service.assess(request("Trees mitigate heat."), target) is Assessment.Judged)
    }

    @Test
    fun aModelThatNeedsNoTestIsUsedBeforeAHighEndOneUntilItsTestPasses() = runTest {
        val large = "a much larger fake model".encodeToByteArray()
        fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        fun entry(id: String, bytes: ByteArray, extra: String) = """{"id":"$id","name":"$id","role":"default",""" +
            """"fileName":"$id.litertlm","bytes":${bytes.size},"sha256":"${sha(bytes)}","revision":"0000000000",""" +
            """"licence":"Apache-2.0","source":"nowhere","minimumRamMb":1$extra}"""
        val catalog = ModelCatalog(
            """{"version":1,"runtime":"fake 1","models":[${entry("large", large, ",\"highEnd\":true")},""" +
                """${entry("fake", FakeModelFiles.bytes, "")}]}""",
        )
        val store = ModelStore(File(folder.root, "both"), catalog) { Long.MAX_VALUE / 2 }
        runBlocking { listOf(FakeModelFiles.bytes, large).forEach { store.install(ByteArrayInputStream(it), null) } }
        val service = service(store = store)
        assertEquals("fake", (service.status() as TutorStatus.Ready).model.spec.id)
        state.update {
            val measured = Measurement(Compute.GPU, medianMs = 10, correct = 3, total = 3)
            it.copy(
                tuning = Tuning(
                    sha(large), "fake 1", "os-1", Compute.GPU, null, 10, 10, 0, true, listOf(measured), policy = TUNING_POLICY,
                ),
            )
        }
        assertEquals("large", (service.status() as TutorStatus.Ready).model.spec.id)
    }

    @Test
    fun aLoadTheAppDiedInLeavesNothingHalfBuilt() = runTest {
        val cache = folder.newFolder("cache")
        val store = ModelStore(File(folder.root, "crash"), FakeModelFiles.catalog, cache) { Long.MAX_VALUE / 2 }
        runBlocking { store.install(ByteArrayInputStream(FakeModelFiles.bytes), null) }
        val sha = FakeModelFiles.catalog.models.single().sha256
        val half = File(cache, "$sha.litertlm_1_2.xnnpack_cache").apply { writeText("half") }
        state.update { it.copy(loading = Setup(sha, Compute.CPU, false)) }
        assertEquals(TutorStatus.Stopped, service(store = store).status())
        assertFalse(half.exists())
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
    fun anotherMeaningIsClaimedOnlyWhenASecondLookAgrees() = runTest {
        install()
        var verdict = """{"acceptable":true}"""
        loader.reply = { _, prompt, _ ->
            flow { emit(if ("given Meaning?" in prompt.message) verdict else record(usedAs = "adjective", meaning = "different")) }
        }
        val word = WordFacts("s-viable", "viable", pos = "adjective", meaning = "able to work successfully")
        val request = request("We need a viable plan.").copy(word = word)
        suspend fun judged() = (service().assess(request, listOf(word.target)) as Assessment.Judged).evaluation

        // Disputed, so the learner is told it is uncertain rather than wrong.
        assertEquals(SenseMatch.UNSURE, judged().meaning)
        verdict = """{"acceptable":false}"""
        assertEquals(SenseMatch.DIFFERENT, judged().meaning)
        verdict = "nonsense"
        assertEquals(SenseMatch.DIFFERENT, judged().meaning)
    }

    @Test
    fun aRewriteInTheAskedWordClassIsShownOnlyWhenItHoldsUp() = runTest {
        install()
        val sentence = "The policy impacted local businesses."
        val noun = "The policy had an impact on local businesses."
        var rewrite = noun
        var verdict = """{"acceptable":true}"""
        loader.reply = { _, prompt, _ ->
            flow {
                emit(if ("Rewrite:" in prompt.message) verdict else record(usedAs = "verb", improvement = rewrite))
            }
        }
        val word = WordFacts("s-impact", "impact", pos = "noun", meaning = "a strong effect", forms = listOf("impacted"))
        val request = request(sentence).copy(word = word)
        suspend fun shown() =
            (service().assess(request, listOf(word.target)) as Assessment.Judged).evaluation.optionalImprovement
        assertEquals(noun, shown())
        assertTrue("Rewrite: \"$noun\"" in loader.prompts.last().first.message)

        verdict = """{"acceptable":false}"""
        assertNull(shown())
        verdict = """{"acceptable":true}"""
        for (notARewrite in listOf(sentence, "Use it as a noun: an effect.", "It had an effect on shops.")) {
            rewrite = notARewrite
            assertNull(notARewrite, shown())
        }
    }

    @Test
    fun anotherWordClassIsNotAnErrorWhenTheEnglishAloneIsAcceptable() = runTest {
        install()
        val sentence = "The policy impacted local businesses."
        val noun = "The policy had an impact on local businesses."
        var alone = """{"acceptable":true}"""
        loader.reply = { _, prompt, _ ->
            flow {
                emit(
                    when {
                        "Rewrite:" in prompt.message -> """{"acceptable":true}"""
                        "acceptable exactly as written" in prompt.message -> alone
                        else -> record(usedAs = "verb", grammar = "incorrect", required = true, corrected = noun)
                    },
                )
            }
        }
        val word = WordFacts("s-impact", "impact", pos = "noun", meaning = "a strong effect", forms = listOf("impacted"))
        val request = request(sentence).copy(word = word, exercise = "Use impact as a noun.")
        suspend fun judged() = (service().assess(request, listOf(word.target)) as Assessment.Judged).evaluation

        val offTask = judged()
        assertEquals(Outcome.OTHER_CLASS, Verdict.of(offTask, WordClass.NOUN, targeted = true))
        assertEquals(noun, offTask.optionalImprovement)
        assertEquals(false, offTask.correctionRequired)
        // The English was judged without the task that asked for a noun.
        val asked = loader.prompts.map { it.first.message }.first { "acceptable exactly as written" in it }
        assertTrue(asked, "Selected word" !in asked && "Use impact" !in asked)

        alone = """{"acceptable":false}"""
        assertEquals(true, judged().correctionRequired)
    }
}
