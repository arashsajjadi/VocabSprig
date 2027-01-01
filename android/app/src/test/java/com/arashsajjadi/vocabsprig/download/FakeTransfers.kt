package com.arashsajjadi.vocabsprig.download

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Records what was asked for, and shows whatever a test sets; nothing reaches the network. */
class FakeTransfers : Transfers {
    val current = MutableStateFlow<Map<String, TransferState>>(emptyMap())
    val started = mutableListOf<String>()
    val cancelled = mutableListOf<String>()

    override fun start(id: String) {
        started += id
        current.update { it + (id to TransferState.Waiting()) }
    }

    override fun cancel(id: String) {
        cancelled += id
        current.update { it - id }
    }

    override fun clear(id: String) = current.update { states -> states.filterNot { it.key == id && it.value is TransferState.Failed } }

    override fun states(): Flow<Map<String, TransferState>> = current
}
