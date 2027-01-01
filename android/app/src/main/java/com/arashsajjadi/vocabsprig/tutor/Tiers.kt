package com.arashsajjadi.vocabsprig.tutor

import com.arashsajjadi.vocabsprig.download.DownloadProblem
import com.arashsajjadi.vocabsprig.download.TransferState

/** The three choices a learner sees. Which model each one is stays internal. */
enum class Tier(val label: String, val summary: String, private val role: String) {
    LIGHT("Light", "Smallest download. Makes more mistakes.", "smaller"),
    BALANCED("Balanced", "More accurate than Light.", "compatibility"),
    HIGH_ACCURACY("High accuracy", "The most accurate, for powerful phones.", "primary"),
    ;

    companion object {
        fun of(spec: ModelSpec): Tier? = entries.firstOrNull { it.role == spec.role }
    }
}

/** What the phone can do, as far as it can be known without trying. */
data class PhoneFacts(
    val supportedProcessor: Boolean,
    /** Total memory in MB, or 0 when unknown. */
    val totalMemoryMb: Long,
    /** Android says this phone is low on memory by design. */
    val lowMemoryDevice: Boolean,
)

/** Why a choice is not offered on this phone. Only a fact about the phone or the release, never an untried test. */
sealed interface Unfit {
    data object Processor : Unfit
    /** Android says this phone is low on memory by design. */
    data object LowMemoryDevice : Unfit
    data class Memory(val neededMb: Int, val hasMb: Long) : Unfit
    /** Not yet tried on a physical phone, so this release does not offer it. */
    data object NotReleased : Unfit
}

sealed interface TierState {
    /** Not offered here; [installed] files can still be removed. */
    data class Unsupported(val installed: Boolean, val reason: Unfit) : TierState
    data class NoSpace(val needed: Long) : TierState
    data object NotDownloaded : TierState
    data class Partial(val done: Long) : TierState
    data class Waiting(val done: Long, val retrying: Boolean = false) : TierState
    data class Downloading(val done: Long) : TierState
    data class Failed(val problem: DownloadProblem, val done: Long) : TierState

    /** On the phone, not yet checked here. */
    data object Downloaded : TierState
    data object Checking : TierState

    /** Passed its check; another one is in use. */
    data object Ready : TierState
    data object InUse : TierState
    data object CheckFailed : TierState
}

data class TierRow(val tier: Tier, val spec: ModelSpec, val state: TierState, val recommended: Boolean = false)

/** What is known about one model's files and checks when the rows are drawn. */
data class ModelFacts(
    val installed: Boolean,
    val inUse: Boolean,
    val passed: Boolean,
    val failed: Boolean,
    val checking: Boolean,
    val transfer: TransferState?,
    /** Bytes of it already on the phone. */
    val done: Long,
    /** Space still needed to finish downloading and setting it up. */
    val needed: Long,
)

/**
 * The rows, lightest first, with one recommendation among those this phone can take. A high-accuracy model has
 * not been tried on a physical phone, so it is offered only where it is already installed and has passed.
 */
fun tierRows(specs: List<ModelSpec>, phone: PhoneFacts, freeBytes: Long, facts: (ModelSpec) -> ModelFacts): List<TierRow> {
    val rows = specs.mapNotNull { spec ->
        val tier = Tier.of(spec) ?: return@mapNotNull null
        TierRow(tier, spec, state(spec, phone, freeBytes, facts(spec)))
    }.sortedBy { it.tier }
    val recommended = listOf(Tier.BALANCED, Tier.LIGHT).firstOrNull { tier ->
        rows.any { it.tier == tier && it.state.takeable }
    }
    return rows.map { it.copy(recommended = it.tier == recommended) }
}

private val TierState.takeable: Boolean
    get() = this !is TierState.Unsupported && this !is TierState.NoSpace && this != TierState.CheckFailed

/** Why [spec] is not offered on this phone, or null when it is. */
private fun unfit(spec: ModelSpec, phone: PhoneFacts, passed: Boolean): Unfit? = when {
    !phone.supportedProcessor -> Unfit.Processor
    phone.lowMemoryDevice -> Unfit.LowMemoryDevice
    phone.totalMemoryMb > 0 && phone.totalMemoryMb < spec.minimumRamMb ->
        Unfit.Memory(spec.minimumRamMb, phone.totalMemoryMb)
    spec.highEnd && !passed -> Unfit.NotReleased
    else -> null
}

/** Whether this release has any size to offer this phone. */
fun offersAny(specs: List<ModelSpec>, phone: PhoneFacts): Boolean =
    specs.any { unfit(it, phone, passed = false) == null }

private fun state(spec: ModelSpec, phone: PhoneFacts, freeBytes: Long, facts: ModelFacts): TierState {
    val unfit = unfit(spec, phone, facts.passed)
    if (unfit != null) return TierState.Unsupported(facts.installed, unfit)
    if (facts.installed) {
        return when {
            facts.checking -> TierState.Checking
            facts.failed -> TierState.CheckFailed
            facts.inUse && facts.passed -> TierState.InUse
            facts.passed -> TierState.Ready
            else -> TierState.Downloaded
        }
    }
    return when (val transfer = facts.transfer) {
        is TransferState.Running -> TierState.Downloading(if (transfer.done >= 0) transfer.done else facts.done)
        is TransferState.Waiting -> TierState.Waiting(facts.done, transfer.retrying)
        is TransferState.Failed -> TierState.Failed(transfer.problem, facts.done)
        null -> when {
            freeBytes < facts.needed -> TierState.NoSpace(facts.needed)
            facts.done > 0 -> TierState.Partial(facts.done)
            else -> TierState.NotDownloaded
        }
    }
}
