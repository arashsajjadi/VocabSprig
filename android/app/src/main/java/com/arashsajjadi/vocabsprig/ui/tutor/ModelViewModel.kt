package com.arashsajjadi.vocabsprig.ui.tutor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.download.Downloads
import com.arashsajjadi.vocabsprig.download.TransferState
import com.arashsajjadi.vocabsprig.tutor.CheckStatus
import com.arashsajjadi.vocabsprig.tutor.ModelFacts
import com.arashsajjadi.vocabsprig.tutor.ModelSpec
import com.arashsajjadi.vocabsprig.tutor.PhoneFacts
import com.arashsajjadi.vocabsprig.tutor.TierRow
import com.arashsajjadi.vocabsprig.tutor.TierState
import com.arashsajjadi.vocabsprig.tutor.tierRows
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ModelUi(
    val loading: Boolean = true,
    val rows: List<TierRow> = emptyList(),
    /** Why the last check could not run or finish. */
    val problem: String? = null,
) {
    /** A checked model is in use, so a sentence can be checked now. */
    val ready: Boolean get() = rows.any { it.state == TierState.InUse }

    val unsupported: Boolean get() = rows.isNotEmpty() && rows.all { it.state is TierState.Unsupported }
}

/** Downloading, checking, choosing and removing the sentence feedback models. */
class ModelViewModel(private val graph: AppGraph) : ViewModel() {
    private val tutor = graph.tutor
    private val downloads = graph.downloads
    private val _ui = MutableStateFlow(ModelUi())
    val ui: StateFlow<ModelUi> = _ui.asStateFlow()
    private val looks = MutableStateFlow(0)

    init {
        viewModelScope.launch {
            combine(
                downloads.transfers.states().onStart { emit(emptyMap()) },
                graph.feedback.status,
                downloads.finished,
                looks,
            ) { transfers, check, _, _ -> transfers to check }
                .collectLatest { (transfers, check) -> _ui.value = load(transfers, check) }
        }
    }

    /** Looks again, as when the screen returns, and starts a check that is waiting. */
    fun refresh() {
        graph.feedback.checkPending()
        look()
    }

    fun download(spec: ModelSpec) {
        graph.feedback.want(spec)
        downloads.transfers.start(id(spec))
        look()
    }

    fun stop(row: TierRow) {
        if (row.state == TierState.Checking) graph.feedback.cancel() else downloads.transfers.cancel(id(row.spec))
        look()
    }

    fun discard(spec: ModelSpec) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                downloads.discard(id(spec))
                tutor.state.update { it.copy(wanted = it.wanted?.takeIf { sha -> sha != spec.sha256 }) }
            }
            look()
        }
    }

    fun use(spec: ModelSpec) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { graph.feedback.use(spec) }
        }
    }

    fun checkAgain(spec: ModelSpec) = graph.feedback.checkAgain(spec)

    fun remove(spec: ModelSpec) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { downloads.discard(id(spec)) }
            graph.feedback.remove(spec)
        }
    }

    /** True on a network that may charge for data. */
    fun metered(): Boolean = downloads.metered()

    fun connected(): Boolean = downloads.connected()

    fun online(): Boolean = downloads.online()

    private fun look() = looks.update { it + 1 }

    private suspend fun load(transfers: Map<String, TransferState>, check: CheckStatus): ModelUi =
        withContext(Dispatchers.IO) {
            val service = tutor.service
            val inUse = service.inUse()?.spec
            val phone = PhoneFacts(
                tutor.deviceSupported,
                tutor.conditions.totalMemoryMb(),
                tutor.conditions.lowMemoryDevice(),
            )
            val rows = tierRows(tutor.catalog.models, phone, tutor.models.freeSpace()) { spec ->
                val download = tutor.download(spec.id)
                val installed = tutor.models.installed(spec) != null
                ModelFacts(
                    installed = installed,
                    inUse = spec == inUse,
                    passed = installed && service.passed(spec.sha256),
                    failed = service.failed(spec.sha256),
                    checking = check.checking == spec.sha256,
                    transfer = transfers[id(spec)],
                    done = download?.let(downloads.job::done) ?: 0,
                    needed = download?.let(downloads.job::needed) ?: spec.bytes,
                )
            }
            ModelUi(loading = false, rows = rows, problem = check.problem)
        }

    private fun id(spec: ModelSpec) = Downloads.MODEL_PREFIX + spec.id
}
