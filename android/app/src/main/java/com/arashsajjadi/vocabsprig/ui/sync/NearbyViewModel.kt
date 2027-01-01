package com.arashsajjadi.vocabsprig.ui.sync

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.sync.nearby.PairedDevice
import com.arashsajjadi.vocabsprig.sync.nearby.PairingRequest
import com.arashsajjadi.vocabsprig.sync.nearby.PeerConnection
import com.arashsajjadi.vocabsprig.sync.nearby.PeerResult
import com.arashsajjadi.vocabsprig.sync.nearby.PeerStep
import com.arashsajjadi.vocabsprig.sync.nearby.Role
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the nearby screen is doing right now. */
sealed interface NearbyPhase {
    data object Idle : NearbyPhase
    data object Waiting : NearbyPhase
    data class Connecting(val name: String) : NearbyPhase
    data class Working(val step: PeerStep) : NearbyPhase
    data class Confirm(val request: PairingRequest) : NearbyPhase
    data class Done(val result: PeerResult) : NearbyPhase
    data class Failed(val message: String) : NearbyPhase
}

data class NearbyState(
    val supported: Boolean = true,
    val needsPermission: Boolean = false,
    val bluetoothOn: Boolean = true,
    val devices: List<PairedDevice> = emptyList(),
    val includeConversations: Boolean = false,
    val phase: NearbyPhase = NearbyPhase.Idle,
)

class NearbyViewModel(private val graph: AppGraph) : ViewModel() {
    private val _state = MutableStateFlow(NearbyState())
    val state: StateFlow<NearbyState> = _state.asStateFlow()

    private var job: Job? = null
    @Volatile
    private var answer: CompletableDeferred<Boolean>? = null

    val permission: String? get() = graph.sync.bluetooth.missingPermission()

    fun refresh() {
        val bluetooth = graph.sync.bluetooth
        val needsPermission = bluetooth.missingPermission() != null
        val on = bluetooth.enabled
        val devices = if (needsPermission || !on) emptyList() else runCatching { bluetooth.pairedDevices() }.getOrDefault(emptyList())
        _state.update {
            it.copy(supported = bluetooth.supported, needsPermission = needsPermission, bluetoothOn = on, devices = devices)
        }
    }

    fun includeConversations(include: Boolean) = _state.update { it.copy(includeConversations = include) }

    fun listen() = start(Role.LISTENER, NearbyPhase.Waiting) { graph.sync.bluetooth.listen() }

    fun connect(device: PairedDevice) =
        start(Role.INITIATOR, NearbyPhase.Connecting(device.name)) { graph.sync.bluetooth.connect(device.address) }

    /** The person's answer to the comparison dialog. */
    fun respond(accept: Boolean) {
        answer?.complete(accept)
        answer = null
        if (accept) phase(NearbyPhase.Working(PeerStep.CONFIRMING))
    }

    fun cancel() {
        // Once both sides have confirmed, records may already be saved on one of them.
        val underway = state.value.phase is NearbyPhase.Working
        job?.cancel()
        job = null
        answer = null
        phase(
            if (underway) {
                NearbyPhase.Failed("Stopped. Some records may already be saved on one device. Sync again to finish.")
            } else {
                NearbyPhase.Idle
            },
        )
    }

    private fun start(role: Role, initial: NearbyPhase, open: suspend () -> PeerConnection) {
        if (job?.isActive == true) return
        phase(initial)
        job = viewModelScope.launch {
            try {
                val connection = open()
                val result = graph.sync.nearby.run(
                    connection, role, state.value.includeConversations,
                    confirm = { request ->
                        val pending = CompletableDeferred<Boolean>()
                        answer = pending
                        phase(NearbyPhase.Confirm(request))
                        pending.await()
                    },
                    onStep = { step -> if (step != PeerStep.CONFIRMING) phase(NearbyPhase.Working(step)) },
                )
                phase(NearbyPhase.Done(result))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                phase(NearbyPhase.Failed(failureMessage(e)))
            }
        }
    }

    private fun phase(phase: NearbyPhase) = _state.update { it.copy(phase = phase) }
}
