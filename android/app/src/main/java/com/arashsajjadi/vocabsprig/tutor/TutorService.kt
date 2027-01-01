package com.arashsajjadi.vocabsprig.tutor

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.fold

sealed interface TutorStatus {
    /** The phone's processor cannot run the runtime. */
    data object Unsupported : TutorStatus

    /** No accepted model file is installed. */
    data object NoModel : TutorStatus

    /** The installed model needs more memory than this phone has. */
    data class TooLittleMemory(val model: ModelSpec) : TutorStatus

    /** A high-end model that has not yet passed the test on this phone. */
    data class Untested(val model: ModelSpec) : TutorStatus

    /** The app closed while loading the model the way it would load it now, so it waits for a new test. */
    data object Stopped : TutorStatus

    data class Ready(val model: InstalledModel, val settings: ModelSettings, val tuned: Boolean) : TutorStatus
}

sealed interface Assessment {
    data class Judged(val evaluation: Evaluation, val model: String, val promptVersion: String) : Assessment
    /** [verb] is set when a phrasal verb was used without its particle. */
    data class MissingTarget(val word: TargetWord, val verb: String? = null) : Assessment

    /** Longer than the model can be shown whole, so no part of it is judged. */
    data class TooLong(val limit: Int) : Assessment

    /** The model's answer could not be checked, so no verdict is shown. */
    data class Unresolved(val reason: String) : Assessment
    data object Unavailable : Assessment
}

class TutorUnavailable : IllegalStateException("No sentence checker is ready.")

/** Checks writing and answers about the feedback with the one installed model. It changes no learning records. */
class TutorService(
    val models: ModelStore,
    private val loader: ModelLoader,
    private val coordinator: ResourceCoordinator,
    private val prompts: PromptRegistry,
    private val context: ContextBuilder,
    private val state: TutorStateStore,
    private val osBuild: String,
    private val supported: () -> Boolean,
    /** Overrides the model's own [ModelSpec.secondLook], so measurements can compare. */
    private val secondLook: Boolean? = null,
    /** Why no check should start now, such as a hot phone; see [DeviceConditions.checkDeferReason]. */
    private val deferReason: (loadingBytes: Long?) -> String? = { null },
) {
    private var recovered = false

    /** A setup that failed to load; it isn't tried again until the model is tested or replaced. */
    @Volatile private var failedLoad: ModelKey? = null

    /** Lets a model that failed to load be tried again, after a test or a new file. */
    fun forgetFailedLoad() {
        failedLoad = null
    }

    val promptVersion: String get() = prompts.version

    fun status(): TutorStatus {
        if (!supported()) return TutorStatus.Unsupported
        if (!recovered) {
            recovered = true
            state.recover()?.let { models.clearRuntimeCache(it.modelSha) }
        }
        val saved = state.read()
        val model = inUse() ?: return TutorStatus.NoModel
        val tuning = tuningFor(model.spec.sha256, saved)
        val tuned = model.takeIf { tuning != null }
        if (!models.fits(model.spec)) return TutorStatus.TooLittleMemory(model.spec)
        if (tuned == null && model.spec.highEnd) return TutorStatus.Untested(model.spec)
        val status = if (tuned != null && tuning != null) {
            TutorStatus.Ready(tuned, tuning.settings, tuned = true)
        } else {
            // Untuned: the main processor is the safe choice.
            TutorStatus.Ready(model, ModelSettings(Compute.CPU), tuned = false)
        }
        // A high-end model runs only on a processor it passed the test on.
        val cpuAllowed = !model.spec.highEnd || tuning?.measurements?.any { it.compute == Compute.CPU && it.usable } == true
        val cpu = ModelSettings(Compute.CPU)
        val useCpu = saved.preferCpu && cpuAllowed && status.settings.compute != Compute.CPU &&
            Setup(model.spec.sha256, cpu) !in saved.unsafe
        val settings = if (useCpu) cpu else status.settings
        return if (Setup(model.spec.sha256, settings) in saved.unsafe) TutorStatus.Stopped else status.copy(settings = settings)
    }

    /**
     * The installed model checks use: the one chosen last while its test still holds, else another that passed,
     * else one that needs no test, else the high-end one waiting for its test.
     */
    fun inUse(): InstalledModel? {
        val installed = models.installed()
        val saved = state.read()
        val chosen = saved.tuning?.takeIf(::isCurrent)?.modelSha
        return installed.firstOrNull { it.spec.sha256 == chosen }
            ?: installed.firstOrNull { tuningFor(it.spec.sha256, saved) != null }
            ?: installed.firstOrNull { !it.spec.highEnd }
            ?: installed.firstOrNull()
    }

    /** Whether the check of this model still holds on this system. */
    fun passed(sha256: String): Boolean = tuningFor(sha256, state.read()) != null

    fun failed(sha256: String): Boolean = failureKey(sha256) in state.read().failed

    fun markFailed(sha256: String) = state.update { it.copy(failed = it.failed + failureKey(sha256)) }

    /** Makes a model that already passed its check the one in use; false when it has to be checked first. */
    fun switchTo(sha256: String): Boolean {
        val saved = state.read()
        val tuning = tuningFor(sha256, saved) ?: return false
        if (saved.tuning?.modelSha != sha256) {
            state.update {
                val previous = it.tuning
                val earlier = if (previous == null) it.earlier else it.earlier + (previous.modelSha to previous)
                it.copy(tuning = tuning, earlier = earlier - sha256, preferCpu = false)
            }
            coordinator.closeWhenFree()
        }
        return true
    }

    private fun tuningFor(sha256: String, saved: TutorDeviceState): Tuning? =
        listOfNotNull(saved.tuning?.takeIf { it.modelSha == sha256 }, saved.earlier[sha256]).firstOrNull(::isCurrent)

    private fun isCurrent(tuning: Tuning): Boolean =
        tuning.runtime == models.catalog.runtime && tuning.osBuild == osBuild && tuning.policy == TUNING_POLICY

    private fun failureKey(sha256: String) = "$sha256|${models.catalog.runtime}|$osBuild|$TUNING_POLICY"

    /** Streams a short answer about feedback. Cancelling the collector stops generation. */
    fun reply(request: TutorRequest): Flow<String> = channelFlow {
        val ready = status() as? TutorStatus.Ready ?: throw TutorUnavailable()
        val prompt = context.build(request)
        use(ready) { model -> model.generate(prompt, temperature = ANSWER_TEMPERATURE).collect { send(it) } }
    }

    /**
     * Judges one sentence or paragraph. A missing target is found without the model; a model answer that
     * fails validation gets one retry and is otherwise left unresolved.
     */
    suspend fun assess(request: TutorRequest, targets: List<TargetWord>): Assessment {
        val attempt = InputGuard.sanitise(request.attempt.orEmpty())
        if (attempt.length > InputGuard.MAX_CHECK_CHARS) return Assessment.TooLong(InputGuard.MAX_CHECK_CHARS)
        InputGuard.missingTarget(attempt, targets)?.let { return Assessment.MissingTarget(it, it.verbWithoutParticle(attempt)) }
        val ready = status() as? TutorStatus.Ready ?: return Assessment.Unavailable
        var reason = "no answer"
        var constrained = true
        repeat(ATTEMPTS) { round ->
            // At zero temperature the same request gets the same answer, so the retry says what was wrong.
            val ask = if (round == 0) CHECK else "$CHECK ${EvaluationParser.retryAdvice(reason)}"
            val prompt = context.build(request.copy(attempt = attempt, message = ask, history = emptyList()))
            val raw = try {
                use(ready) { model ->
                    model.generate(prompt, EvaluationParser.schema.takeIf { constrained }, CHECK_TEMPERATURE)
                        .fold(StringBuilder()) { text, piece -> text.append(piece) }.toString()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (interrupted: TutorInterrupted) {
                throw interrupted
            } catch (failure: Exception) {
                // Some runtimes cannot constrain decoding; the retry then asks without it, with a new engine.
                constrained = false
                coordinator.closeWhenFree()
                reason = failure.message ?: "the model failed"
                return@repeat
            }
            val expected = Verdict.expectedClass(request.word?.pos)
            when (val parsed = EvaluationParser.parse(raw, attempt, targets, expected)) {
                is Parsed.Valid -> {
                    var evaluation = parsed.evaluation
                    if ((secondLook ?: ready.model.spec.secondLook) && evaluation.correctionRequired &&
                        acceptableAsWritten(ready, request, attempt, constrained)
                    ) {
                        evaluation = evaluation.disputed()
                    }
                    return Assessment.Judged(evaluation, ready.model.spec.id, prompts.version)
                }
                is Parsed.Invalid -> reason = parsed.reason
            }
        }
        return Assessment.Unresolved(reason)
    }

    /** A fresh judgement of the learner's text alone; anything unreadable keeps the correction. */
    private suspend fun acceptableAsWritten(
        ready: TutorStatus.Ready,
        request: TutorRequest,
        attempt: String,
        constrained: Boolean,
    ): Boolean {
        val prompt = context.build(
            request.copy(task = TutorTask.VERIFY_CORRECTION, attempt = attempt, message = SECOND_LOOK, history = emptyList()),
        )
        val raw = try {
            use(ready) { model ->
                model.generate(prompt, EvaluationParser.verdictSchema.takeIf { constrained }, CHECK_TEMPERATURE)
                    .fold(StringBuilder()) { text, piece -> text.append(piece) }.toString()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (interrupted: TutorInterrupted) {
            throw interrupted
        } catch (failure: Exception) {
            return false
        }
        return EvaluationParser.acceptable(raw) == true
    }

    private suspend fun <T> use(ready: TutorStatus.Ready, work: suspend (LoadedModel) -> T): T {
        val key = ModelKey(ready.model.spec.sha256, ready.settings)
        if (key == failedLoad) throw TutorDeferred(NOT_STARTING)
        deferReason(ready.model.spec.bytes.takeIf { coordinator.loadedKey != key })?.let { throw TutorDeferred(it) }
        return coordinator.withResource(key, load = {
            state.update { it.copy(loading = Setup(key.sha256, ready.settings)) }
            try {
                loader.load(ready.model.file, ready.settings)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                failedLoad = key
                throw failure
            } finally {
                state.update { it.copy(loading = null) }
            }
        }, work = work)
    }

    private companion object {
        const val ATTEMPTS = 2
        const val ANSWER_TEMPERATURE = 0.2
        const val CHECK_TEMPERATURE = 0.0
        const val CHECK = "Check the learner's text. Reply with the JSON record only."
        const val SECOND_LOOK = "Is the learner's text acceptable exactly as written? Reply with the JSON record only."
        const val NOT_STARTING = "Sentence feedback couldn't start. Check it again under Settings, Sentence feedback."
    }
}
