package com.arashsajjadi.vocabsprig.ui.tutor

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.tutor.Compute
import com.arashsajjadi.vocabsprig.tutor.InstallResult
import com.arashsajjadi.vocabsprig.tutor.InstalledModel
import com.arashsajjadi.vocabsprig.tutor.ModelSpec
import com.arashsajjadi.vocabsprig.tutor.OptimiseOutcome
import com.arashsajjadi.vocabsprig.tutor.Optimiser
import com.arashsajjadi.vocabsprig.tutor.TutorInterrupted
import com.arashsajjadi.vocabsprig.tutor.TutorStatus
import com.arashsajjadi.vocabsprig.tutor.Tuning
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

data class ModelUi(
    val loading: Boolean = true,
    val supported: Boolean = true,
    val models: List<ModelSpec> = emptyList(),
    val installed: List<InstalledModel> = emptyList(),
    val tuning: Tuning? = null,
    /** The compute the tutor will use now; null without a model. */
    val compute: Compute? = null,
    val preferCpu: Boolean = false,
    val totalMemoryMb: Long = 0,
    /** The id of the model best suited to this phone's memory. */
    val recommended: String? = null,
    /** Bytes copied of the file being installed. */
    val installing: Long? = null,
    val installSize: Long? = null,
    /** The test running now. */
    val testing: String? = null,
    val message: String? = null,
    /** The last test ran out of time before trying everything. */
    val offerLonger: Boolean = false,
) {
    val busy: Boolean get() = installing != null || testing != null
}

/** Installing, testing and removing the tutor model. */
class ModelViewModel(private val graph: AppGraph) : ViewModel() {
    private val tutor = graph.tutor
    private val _ui = MutableStateFlow(ModelUi())
    val ui: StateFlow<ModelUi> = _ui.asStateFlow()
    private var job: Job? = null

    fun refresh() {
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                val status = tutor.service.status()
                val memory = tutor.conditions.totalMemoryMb()
                ModelUi(
                    loading = false,
                    supported = status != TutorStatus.Unsupported,
                    models = tutor.catalog.models,
                    installed = tutor.models.installed(),
                    tuning = tutor.state.read().tuning,
                    compute = (status as? TutorStatus.Ready)?.settings?.compute,
                    preferCpu = tutor.state.read().preferCpu,
                    totalMemoryMb = memory,
                    recommended = tutor.models.recommended(memory).id,
                )
            }
            _ui.update {
                snapshot.copy(installing = it.installing, installSize = it.installSize, testing = it.testing, message = it.message)
            }
        }
    }

    fun install(resolver: ContentResolver, uri: Uri) {
        if (_ui.value.busy) return
        job = viewModelScope.launch {
            _ui.update { it.copy(installing = 0, installSize = null, message = null) }
            val message = try {
                val size = withContext(Dispatchers.IO) { sizeOf(resolver, uri) }
                _ui.update { it.copy(installSize = size) }
                // Opened and used in one block, so cancelling cannot leave the stream open.
                val result = withContext(Dispatchers.IO) {
                    resolver.openInputStream(uri)?.use { source ->
                        tutor.models.install(source, size) { copied -> _ui.update { it.copy(installing = copied) } }
                    }
                } ?: throw IOException("no data")
                when (result) {
                    is InstallResult.Installed -> "Installed ${result.model.spec.name}. Test it next."
                    InstallResult.UnknownFile ->
                        "This isn't one of the accepted model files: its size or checksum differs. Nothing was kept."
                    is InstallResult.NotEnoughSpace ->
                        "Not enough space: ${gigabytes(result.needed)} is needed and ${gigabytes(result.free)} is free."
                    is InstallResult.TooLittleMemory -> "${result.model.name} needs a phone with " +
                        "${result.model.memoryGb} GB of memory, so it wasn't added." + instead()
                }
            } catch (cancelled: CancellationException) {
                _ui.update { it.copy(installing = null, message = "Stopped. Nothing was kept.") }
                throw cancelled
            } catch (failure: Exception) {
                "The file couldn't be read. Choose it again."
            }
            _ui.update { it.copy(installing = null, message = message) }
            refresh()
        }
    }

    /** [retest] also retries a processor that crashed before; [extended] allows the test more time. */
    fun optimise(retest: Boolean, extended: Boolean = false) {
        val model = _ui.value.installed.firstOrNull() ?: return
        if (_ui.value.busy) return
        job = viewModelScope.launch {
            _ui.update { it.copy(testing = "Starting", message = null, offerLonger = false) }
            // A test may choose again, but a test that never happens keeps the learner's own choice.
            val preferred = tutor.state.read().preferCpu
            fun keepChoice() = tutor.state.update { it.copy(preferCpu = preferred) }
            val message = try {
                if (retest) tutor.state.update { it.copy(preferCpu = false) }
                val outcome = tutor.optimiser.run(model, retest, extended) { step -> _ui.update { it.copy(testing = step) } }
                when (outcome) {
                    is OptimiseOutcome.Done -> if (outcome.tuning.greeting != null) {
                        "Ready. The checker is set to use the ${processor(outcome.tuning.compute)}."
                    } else {
                        "The checker passed the test but wrote no greeting. Test it again, or use the main processor."
                    }
                    is OptimiseOutcome.Deferred -> outcome.reason.also { keepChoice() }
                    is OptimiseOutcome.NothingWorked -> {
                        keepChoice()
                        if (outcome.measurements.any { it.failure == Optimiser.OUT_OF_TIME }) {
                            _ui.update { it.copy(offerLonger = !extended) }
                            "The test ran out of time on this phone."
                        } else if (model.spec.highEnd) {
                            "${model.spec.name} didn't pass the test on this phone, so it isn't used." + instead()
                        } else {
                            "No setup judged the test sentences correctly, so the checker stays on the main processor."
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                keepChoice()
                _ui.update { it.copy(testing = null, message = "Testing stopped.") }
                throw cancelled
            } catch (interrupted: TutorInterrupted) {
                keepChoice()
                interrupted.message
            } catch (failure: Exception) {
                keepChoice()
                tutor.state.update { it.copy(tuning = null) }
                "Testing failed. The checker stays on the main processor."
            }
            _ui.update { it.copy(testing = null, message = message) }
            refresh()
        }
    }

    fun cancel() {
        job?.cancel()
    }

    fun useCpu(preferred: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            tutor.state.update { it.copy(preferCpu = preferred) }
            tutor.coordinator.closeWhenFree()
            refresh()
        }
    }

    fun remove(spec: ModelSpec) {
        viewModelScope.launch {
            tutor.coordinator.release()
            withContext(Dispatchers.IO) {
                tutor.models.remove(spec)
                tutor.state.update { s -> s.copy(tuning = s.tuning?.takeIf { it.modelSha != spec.sha256 }) }
            }
            _ui.update { it.copy(message = "Removed ${spec.name}.") }
            refresh()
        }
    }

    private fun instead() = tutor.catalog.compatibility?.let { " Add ${it.name} instead." }.orEmpty()

    private fun sizeOf(resolver: ContentResolver, uri: Uri): Long? =
        resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
        }

    companion object {
        fun processor(compute: Compute): String = if (compute == Compute.GPU) "graphics processor" else "main processor"

        fun gigabytes(bytes: Long): String = "%.1f GB".format(bytes / 1_000_000_000.0)
    }
}
