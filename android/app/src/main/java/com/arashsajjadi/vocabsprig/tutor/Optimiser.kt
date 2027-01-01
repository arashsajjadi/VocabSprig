package com.arashsajjadi.vocabsprig.tutor

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.fold
import kotlinx.coroutines.withTimeoutOrNull

/** What the device allows right now; read before and between tests. */
interface DeviceConditions {
    /** Why testing should wait, or null. */
    fun deferReason(): String?

    fun severeHeat(): Boolean

    /** Why a sentence check should not start now, or null; [loading] when the model isn't in memory yet. */
    fun checkDeferReason(loading: Boolean): String? = null

    fun cpuThreads(): Int

    /** The phone's total memory, or 0 when unknown. */
    fun totalMemoryMb(): Long = 0
}

sealed interface OptimiseOutcome {
    data class Done(val tuning: Tuning) : OptimiseOutcome
    data class Deferred(val reason: String) : OptimiseOutcome
    data class NothingWorked(val measurements: List<Measurement>) : OptimiseOutcome
}

/** A short check of the job the model is for: judging a learner's sentence. */
private data class Probe(val word: WordFacts, val attempt: String, val passes: (Evaluation) -> Boolean)

/** A grammar error, a correct sentence and a right sentence with the wrong word class. */
private val PROBES = listOf(
    Probe(WordFacts("probe-1", "mitigate", pos = "verb", meaning = "make something less severe"),
        "Trees helps to mitigate the heat.") { it.correctionRequired },
    Probe(WordFacts("probe-2", "discuss", pos = "verb", meaning = "talk about something in detail"),
        "We discussed the plan yesterday.") { !it.correctionRequired },
    Probe(WordFacts("probe-3", "appeal", pos = "noun", meaning = "a formal request to change a decision"),
        "We appealed the decision.") { !it.correctionRequired && it.usedAs == WordClass.VERB },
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
     * Tries the graphics and main processors and keeps the fastest setup that answered every test
     * correctly. [retest] forgets processors that were marked unsafe after a crash; [extended] allows more
     * time and also tries another number of threads.
     */
    suspend fun run(
        model: InstalledModel,
        retest: Boolean = false,
        extended: Boolean = false,
        progress: (String) -> Unit,
    ): OptimiseOutcome {
        conditions.deferReason()?.let { return OptimiseOutcome.Deferred(it) }
        if (retest) state.update { it.copy(unsafe = emptySet()) }
        val threads = conditions.cpuThreads()
        val all = listOfNotNull(
            ModelSettings(Compute.GPU),
            ModelSettings(Compute.CPU, threads),
            ModelSettings(Compute.CPU, if (threads <= 4) threads + 2 else threads - 2).takeIf { extended },
        )
        // When the app has closed on every processor, asking to test again is the way out, so all are tried once more.
        if (all.all { it.compute in state.read().unsafe }) state.update { it.copy(unsafe = emptySet()) }
        // The order alternates between tests, so warming up doesn't always count against the same processor. A
        // high-end model tries the graphics processor first, which is far more likely to run it, with more time.
        val large = model.spec.highEnd
        val session = state.read().sessions
        state.update { it.copy(sessions = session + 1) }
        val (skipped, candidates) = (if (large || session % 2 == 0) all else all.reversed())
            .partition { it.compute in state.read().unsafe }

        val deadline = elapsed() + if (extended || large) EXTENDED_BUDGET_MS else budgetMs
        val trials = skipped.mapTo(mutableListOf()) {
            Trial(it, Measurement(it.compute, it.threads, failure = SKIPPED_AFTER_CRASH))
        }
        var complete = skipped.isEmpty()
        for (candidate in candidates) {
            if (deadline - elapsed() <= 0 || conditions.severeHeat()) {
                complete = false
                break
            }
            progress("Testing the ${name(candidate)}")
            val trial = timed(model, candidate, PROBES, deadline)
            trials += trial ?: Trial(candidate, Measurement(candidate.compute, candidate.threads, failure = OUT_OF_TIME))
            if (trial == null) complete = false
        }
        confirmCloseCall(model, trials, deadline, progress)

        val measurements = trials.map { it.measurement }
        val best = chosen(measurements)
        if (best == null) {
            // An earlier choice no longer holds; without one the model runs on the main processor.
            state.update { it.copy(tuning = null) }
            return OptimiseOutcome.NothingWorked(measurements)
        }
        progress("Saying hello")
        val settings = ModelSettings(best.compute, best.threads)
        val greeting = runCatching { ask(model, settings, TutorTask.GREET, "Please greet me.") }
            .getOrElse { if (it is CancellationException || it is TutorInterrupted) throw it else null }
            ?.let(OutputGuard::clean)?.trim()?.takeIf { it.isNotEmpty() }
        coordinator.closeWhenFree()
        val tuning = Tuning(
            modelSha = model.spec.sha256, runtime = runtime, osBuild = osBuild, compute = best.compute,
            threads = best.threads, medianMs = best.medianMs!!, coldMs = best.coldMs ?: 0, measuredAt = now(),
            complete = complete, measurements = measurements, greeting = greeting, policy = TUNING_POLICY,
        )
        state.update { it.copy(tuning = tuning) }
        return OptimiseOutcome.Done(tuning)
    }

    /** One setup's times; the measurement summarises them. */
    private class Trial(val settings: ModelSettings, val measurement: Measurement, val times: List<Long> = emptyList())

    /** Two more runs of each of the two fastest setups when they are within a tenth and time allows. */
    private suspend fun confirmCloseCall(
        model: InstalledModel,
        trials: MutableList<Trial>,
        deadline: Long,
        progress: (String) -> Unit,
    ) {
        val (first, second) = trials.filter { it.measurement.usable }.sortedBy { it.measurement.medianMs }
            .takeIf { it.size >= 2 }?.let { it[0] to it[1] } ?: return
        if (second.measurement.medianMs!! * 10 >= first.measurement.medianMs!! * 11) return
        for (trial in listOf(first, second)) {
            val cost = (trial.measurement.coldMs ?: 0) + 4 * trial.measurement.medianMs!!
            if (deadline - elapsed() < cost || conditions.severeHeat()) return
            progress("Timing the ${name(trial.settings)} again")
            val extra = timed(model, trial.settings, PROBES.take(EXTRA_RUNS), deadline) ?: return
            if (extra.measurement.failure != null) return
            val times = (trial.times + extra.times).sorted()
            trials[trials.indexOf(trial)] = Trial(
                trial.settings,
                trial.measurement.copy(
                    medianMs = times[times.size / 2],
                    correct = trial.measurement.correct + extra.measurement.correct,
                    total = trial.measurement.total + extra.measurement.total,
                ),
                times,
            )
        }
    }

    /** The fastest correct setup; within a tenth the main processor wins, as the more dependable one. */
    private fun chosen(measurements: List<Measurement>): Measurement? {
        val usable = measurements.filter { it.usable }
        val fastest = usable.minOfOrNull { it.medianMs!! } ?: return null
        return usable.filter { it.medianMs == fastest || it.medianMs!! * 10 < fastest * 11 }
            .minWith(compareBy({ it.compute != Compute.CPU }, { it.medianMs }))
    }

    /** [measure] within what is left of the time, marking the load so that a crash is noticed; null if time ran out. */
    private suspend fun timed(model: InstalledModel, settings: ModelSettings, probes: List<Probe>, deadline: Long): Trial? =
        try {
            state.update { it.copy(loading = settings.compute) }
            withTimeoutOrNull(deadline - elapsed()) { measure(model, settings, probes, deadline) }
        } finally {
            state.update { it.copy(loading = null) }
        }

    /** Cold load, one warm-up, then one timed run of every probe, and two more when the times vary a lot. */
    private suspend fun measure(model: InstalledModel, settings: ModelSettings, probes: List<Probe>, deadline: Long): Trial {
        var coldMs = 0L
        return try {
            val times = mutableListOf<Long>()
            var correct = 0
            coordinator.withResource(ModelKey(model.spec.sha256, settings), fresh = true, load = {
                val started = elapsed()
                loader.load(model.file, settings).also { coldMs = elapsed() - started }
            }) { loaded ->
                suspend fun run(probe: Probe) {
                    val started = elapsed()
                    val reply = check(loaded, probe)
                    times += elapsed() - started
                    val expected = Verdict.expectedClass(probe.word.pos)
                    val parsed = EvaluationParser.parse(reply, probe.attempt, listOf(probe.word.target), expected)
                    if (parsed is Parsed.Valid && probe.passes(parsed.evaluation)) correct++
                }
                check(loaded, PROBES.first())
                probes.forEach { run(it) }
                val sorted = times.sorted()
                val uneven = (sorted.last() - sorted.first()) * 4 > sorted[sorted.size / 2]
                if (probes.size == PROBES.size && uneven && deadline - elapsed() > EXTRA_RUNS * sorted.last()) {
                    PROBES.take(EXTRA_RUNS).forEach { run(it) }
                }
            }
            val sorted = times.sorted()
            Trial(
                settings,
                Measurement(settings.compute, settings.threads, coldMs, sorted[sorted.size / 2], correct, sorted.size),
                sorted,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (interrupted: TutorInterrupted) {
            throw interrupted
        } catch (failure: Exception) {
            coordinator.closeWhenFree()
            val reason = failure.message?.take(200) ?: "failed to load"
            Trial(settings, Measurement(settings.compute, settings.threads, failure = reason))
        }
    }

    private fun name(settings: ModelSettings) =
        if (settings.compute == Compute.GPU) "graphics processor" else "main processor"

    private suspend fun ask(model: InstalledModel, settings: ModelSettings, task: TutorTask, message: String): String =
        coordinator.withResource(ModelKey(model.spec.sha256, settings), load = {
            loader.load(model.file, settings)
        }) { collect(it, task, message) }

    private suspend fun check(model: LoadedModel, probe: Probe): String {
        val request = TutorRequest(
            TutorTask.EVALUATE_SENTENCE, "Check the learner's text. Reply with the JSON record only.",
            word = probe.word, attempt = probe.attempt,
        )
        return model.generate(context.build(request), EvaluationParser.schema, temperature = 0.0)
            .fold(StringBuilder()) { text, piece -> text.append(piece) }.toString()
    }

    private suspend fun collect(model: LoadedModel, task: TutorTask, message: String): String =
        model.generate(context.build(TutorRequest(task, message)), temperature = 0.0)
            .fold(StringBuilder()) { text, piece -> text.append(piece) }.toString()

    companion object {
        /** A measurement's failure when the time ran out first. */
        const val OUT_OF_TIME = "did not finish within the time budget"
        const val SKIPPED_AFTER_CRASH = "skipped: the app closed while loading it before"
        private const val BUDGET_MS = 90_000L
        private const val EXTENDED_BUDGET_MS = 300_000L
        private const val EXTRA_RUNS = 2
    }
}
