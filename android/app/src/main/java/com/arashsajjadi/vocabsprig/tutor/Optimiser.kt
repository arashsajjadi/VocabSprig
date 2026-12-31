package com.arashsajjadi.vocabsprig.tutor

import com.arashsajjadi.vocabsprig.exercises.Grader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.fold
import kotlinx.coroutines.withTimeoutOrNull

/** What the device allows right now; read before and between tests. */
interface DeviceConditions {
    /** Why testing should wait, or null. */
    fun deferReason(): String?

    fun severeHeat(): Boolean

    fun cpuThreads(): Int
}

sealed interface OptimiseOutcome {
    data class Done(val tuning: Tuning) : OptimiseOutcome
    data class Deferred(val reason: String) : OptimiseOutcome
    data class NothingWorked(val measurements: List<Measurement>) : OptimiseOutcome
}

private data class Probe(val question: String, val passes: (List<String>) -> Boolean)

/** A vocabulary choice, a grammar correction and a constrained instruction; correctness is checked before speed. */
private val PROBES = listOf(
    Probe("Which word means \"to make something less severe\": mitigate or imitate? Reply with that word only.") {
        "mitigate" in it && "imitate" !in it
    },
    Probe("Correct this sentence: \"She go to school every day.\" Reply with the corrected sentence only.") {
        "goes" in it
    },
    Probe("Reply with exactly one word: ready") { it.firstOrNull() == "ready" && it.size <= 2 },
)

class Optimiser(
    private val loader: ModelLoader,
    private val coordinator: ResourceCoordinator,
    private val context: ContextBuilder,
    private val state: TutorStateStore,
    private val conditions: DeviceConditions,
    private val runtime: String,
    private val osBuild: String,
    /** Monotonic milliseconds, for timing. */
    private val elapsed: () -> Long,
    /** Wall-clock time, to date the result. */
    private val now: () -> Long,
    private val budgetMs: Long = BUDGET_MS,
) {
    /**
     * Tries the GPU and then the CPU, keeping the fastest setup that answered every test correctly.
     * [retest] forgets backends that were marked unsafe after a crash.
     */
    suspend fun run(model: InstalledModel, retest: Boolean = false, progress: (String) -> Unit): OptimiseOutcome {
        conditions.deferReason()?.let { return OptimiseOutcome.Deferred(it) }
        if (retest) state.update { it.copy(unsafe = emptySet()) }
        val candidates = listOf(
            ModelSettings(Compute.GPU),
            ModelSettings(Compute.CPU, conditions.cpuThreads()),
        ).filterNot { it.compute in state.read().unsafe }

        val deadline = elapsed() + budgetMs
        val measurements = mutableListOf<Measurement>()
        var complete = true
        for (candidate in candidates) {
            val remaining = deadline - elapsed()
            if (remaining <= 0 || conditions.severeHeat()) {
                complete = false
                break
            }
            progress("Testing the ${if (candidate.compute == Compute.GPU) "graphics processor" else "main processor"}")
            val measured = try {
                state.update { it.copy(loading = candidate.compute) }
                withTimeoutOrNull(remaining) { measure(model, candidate) }
            } finally {
                state.update { it.copy(loading = null) }
            }
            measurements += measured ?: Measurement(
                candidate.compute, candidate.threads, failure = "did not finish within the time budget",
            )
            if (measured == null) complete = false
        }

        val best = measurements.filter { it.usable }.minByOrNull { it.medianMs!! }
            ?: return OptimiseOutcome.NothingWorked(measurements)
        progress("Saying hello")
        val settings = ModelSettings(best.compute, best.threads)
        val greeting = runCatching { ask(model, settings, TutorTask.GREET, "Please greet me.") }
            .getOrElse { if (it is CancellationException || it is TutorInterrupted) throw it else null }
            ?.let(OutputGuard::clean)?.trim()?.takeIf { it.isNotEmpty() }
        coordinator.closeWhenFree()
        val tuning = Tuning(
            modelSha = model.spec.sha256, runtime = runtime, osBuild = osBuild, compute = best.compute,
            threads = best.threads, medianMs = best.medianMs!!, coldMs = best.coldMs ?: 0, measuredAt = now(),
            complete = complete, measurements = measurements, greeting = greeting,
        )
        state.update { it.copy(tuning = tuning) }
        return OptimiseOutcome.Done(tuning)
    }

    /** Cold load, one warm-up, then one timed run of every test. */
    private suspend fun measure(model: InstalledModel, settings: ModelSettings): Measurement {
        var coldMs = 0L
        return try {
            val times = mutableListOf<Long>()
            var correct = 0
            coordinator.withResource(ModelKey(model.spec.sha256, settings), fresh = true, load = {
                val started = elapsed()
                loader.load(model.file, settings).also { coldMs = elapsed() - started }
            }) { loaded ->
                collect(loaded, TutorTask.CHAT, PROBES.first().question)
                for (probe in PROBES) {
                    val started = elapsed()
                    val reply = collect(loaded, TutorTask.CHAT, probe.question)
                    times += elapsed() - started
                    if (probe.passes(Grader.words(reply))) correct++
                }
            }
            times.sort()
            Measurement(
                settings.compute, settings.threads, coldMs, times[times.size / 2], correct, PROBES.size,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (interrupted: TutorInterrupted) {
            throw interrupted
        } catch (failure: Exception) {
            coordinator.closeWhenFree()
            Measurement(settings.compute, settings.threads, failure = failure.message?.take(200) ?: "failed to load")
        }
    }

    private suspend fun ask(model: InstalledModel, settings: ModelSettings, task: TutorTask, message: String): String =
        coordinator.withResource(ModelKey(model.spec.sha256, settings), load = {
            loader.load(model.file, settings)
        }) { collect(it, task, message) }

    private suspend fun collect(model: LoadedModel, task: TutorTask, message: String): String =
        model.generate(context.build(TutorRequest(task, message)), temperature = 0.0)
            .fold(StringBuilder()) { text, piece -> text.append(piece) }.toString()

    private companion object {
        const val BUDGET_MS = 90_000L
    }
}
