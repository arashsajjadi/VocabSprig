package com.arashsajjadi.vocabsprig.tutor

import com.arashsajjadi.vocabsprig.AppGraph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class CheckStatus(
    /** The digest of the model being checked, or null. */
    val checking: String? = null,
    /** Why the last check could not run or finish, such as a hot phone. */
    val problem: String? = null,
    /** Counts finished checks and removals, so screens can look again. */
    val changes: Int = 0,
)

/**
 * Checks a model on this phone after it arrives, and makes it the one in use once it passes. A check runs only
 * while the app is on screen; leaving it pauses the check, which starts again on return.
 */
class FeedbackSetup(private val graph: AppGraph) {
    private val _status = MutableStateFlow(CheckStatus())
    val status: StateFlow<CheckStatus> = _status.asStateFlow()
    private var job: Job? = null

    /** Remembers the learner's choice, to be checked as soon as it is on the phone. */
    fun want(spec: ModelSpec) {
        graph.tutor.state.update { it.copy(wanted = spec.sha256) }
    }

    /** Uses an installed model, checking it first if it hasn't passed here. */
    fun use(spec: ModelSpec) {
        if (graph.tutor.service.switchTo(spec.sha256)) {
            changed()
        } else {
            want(spec)
            checkPending()
        }
    }

    /**
     * Starts the check the learner is waiting for, if its model is installed. One that closed the app before
     * waits to be asked again.
     */
    fun checkPending() {
        if (job?.isActive == true) return
        job = graph.scope.launch {
            val model = withContext(Dispatchers.IO) {
                if (!graph.tutor.used) return@withContext null
                // Reading the status records a load that closed the app, before anything loads it again.
                graph.tutor.service.status()
                val wanted = graph.tutor.state.read().wanted ?: return@withContext null
                graph.tutor.models.installed().firstOrNull { it.spec.sha256 == wanted }
            } ?: return@launch
            if (graph.tutor.state.read().unsafe.any { it.modelSha == model.spec.sha256 }) {
                graph.tutor.state.update { it.copy(wanted = null) }
                graph.tutor.service.markFailed(model.spec.sha256)
                changed()
                return@launch
            }
            check(model, retest = false)
        }
    }

    /** The learner asks for another check of a model that did not pass. */
    fun checkAgain(spec: ModelSpec) {
        if (job?.isActive == true) return
        val model = graph.tutor.models.installed(spec) ?: return
        want(spec)
        job = graph.scope.launch { check(model, retest = true) }
    }

    /** Stops the check until the app is on screen again. */
    fun pause() {
        job?.cancel()
    }

    /** The learner stops the check. */
    fun cancel() {
        graph.tutor.state.update { it.copy(wanted = null) }
        job?.cancel()
    }

    suspend fun remove(spec: ModelSpec) {
        val tutor = graph.tutor
        if (_status.value.checking == spec.sha256) cancel()
        tutor.coordinator.release()
        withContext(Dispatchers.IO) {
            tutor.models.remove(spec)
            tutor.state.update {
                it.copy(
                    tuning = it.tuning?.takeIf { t -> t.modelSha != spec.sha256 },
                    earlier = it.earlier - spec.sha256,
                    unsafe = it.unsafe.filterTo(mutableSetOf()) { s -> s.modelSha != spec.sha256 },
                    failed = it.failed.filterNot { f -> f.startsWith("${spec.sha256}|") }.toSet(),
                    wanted = it.wanted?.takeIf { sha -> sha != spec.sha256 },
                )
            }
        }
        tutor.service.forgetFailedLoad()
        changed()
    }

    private suspend fun check(model: InstalledModel, retest: Boolean) {
        val tutor = graph.tutor
        val sha = model.spec.sha256
        _status.update { it.copy(checking = sha, problem = null) }
        var problem: String? = null
        try {
            var outcome = tutor.optimiser.run(model, retest, extended = false) {}
            if (outcome is OptimiseOutcome.NothingWorked && outcome.measurements.any { it.failure == Optimiser.OUT_OF_TIME }) {
                // A slow phone gets one longer check before the model is given up.
                outcome = tutor.optimiser.run(model, retest = false, extended = true) {}
            }
            tutor.service.forgetFailedLoad()
            when (outcome) {
                is OptimiseOutcome.Done -> tutor.state.update { it.copy(wanted = null, preferCpu = false) }
                is OptimiseOutcome.Deferred -> problem = outcome.reason
                is OptimiseOutcome.NothingWorked -> {
                    tutor.state.update { it.copy(wanted = null) }
                    tutor.service.markFailed(sha)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (interrupted: TutorInterrupted) {
            problem = interrupted.message
        } catch (failure: Exception) {
            problem = "The check didn't finish. Try again."
            tutor.state.update { it.copy(wanted = null) }
        } finally {
            _status.update { it.copy(checking = null, problem = problem, changes = it.changes + 1) }
        }
    }

    private fun changed() {
        _status.update { it.copy(problem = null, changes = it.changes + 1) }
    }
}
