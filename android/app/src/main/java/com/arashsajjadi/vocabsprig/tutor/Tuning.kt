package com.arashsajjadi.vocabsprig.tutor

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** What one compute choice did in a short test on this device. */
@Serializable
data class Measurement(
    val compute: Compute,
    val threads: Int? = null,
    val coldMs: Long? = null,
    val medianMs: Long? = null,
    val correct: Int = 0,
    val total: Int = 0,
    val failure: String? = null,
    val speculative: Speculative = Speculative.OFF,
    /** Median time to the first piece of an answer. */
    val firstTokenMs: Long? = null,
    /** The app's memory with the model loaded, including what the system counts for its graphics buffers. */
    val memoryMb: Int? = null,
) {
    val usable: Boolean get() = failure == null && medianMs != null && total > 0 && correct == total
}

/** Raised whenever what a test measures or how it chooses changes, so old results are measured again. */
const val TUNING_POLICY = 3

/** The chosen setup, valid only for this model file, runtime, system version and testing policy. */
@Serializable
data class Tuning(
    val modelSha: String,
    val runtime: String,
    val osBuild: String,
    val compute: Compute,
    val threads: Int? = null,
    val medianMs: Long,
    val coldMs: Long,
    val measuredAt: Long,
    /** False when the time budget ran out before every option was tried. */
    val complete: Boolean,
    val measurements: List<Measurement>,
    /** A short greeting the chosen setup really produced. */
    val greeting: String? = null,
    val policy: Int = 0,
    val speculative: Speculative = Speculative.OFF,
    /** The phone got warm while testing, so later checks may be slower than measured. */
    val warmed: Boolean = false,
) {
    val settings: ModelSettings get() = ModelSettings(compute, threads, speculative)
}

/** One way of loading one model, to remember which ones closed the app. */
@Serializable
data class Setup(val modelSha: String, val compute: Compute, val speculative: Boolean) {
    constructor(modelSha: String, settings: ModelSettings) :
        this(modelSha, settings.compute, settings.speculative != Speculative.OFF)
}

/** Device-local state. It is never synced or backed up. */
@Serializable
data class TutorDeviceState(
    val tuning: Tuning? = null,
    /** Set while a model is being loaded; still set at start-up means the app died while loading it. */
    val loading: Setup? = null,
    val unsafe: Set<Setup> = emptySet(),
    /** The learner asked for the main processor, whatever the test chose. */
    val preferCpu: Boolean = false,
    /** Tests run so far, so that their order can alternate. */
    val sessions: Int = 0,
    /** Passed tests of other installed models, by model digest, so switching back needs no new test. */
    val earlier: Map<String, Tuning> = emptyMap(),
    /** Models that did not pass their check, as "digest|runtime|system|policy". */
    val failed: Set<String> = emptySet(),
    /** The model the learner asked for, waiting for its download or check. */
    val wanted: String? = null,
)

class TutorStateStore(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true }
    private var cached: TutorDeviceState? = null

    @Synchronized
    fun read(): TutorDeviceState = cached ?: runCatching {
        json.decodeFromString(TutorDeviceState.serializer(), file.readText())
    }.getOrDefault(TutorDeviceState()).also { cached = it }

    @Synchronized
    fun update(change: (TutorDeviceState) -> TutorDeviceState) {
        val next = change(read())
        file.parentFile?.mkdirs()
        val staging = File(file.path + ".part")
        staging.writeText(json.encodeToString(TutorDeviceState.serializer(), next))
        check(staging.renameTo(file)) { "could not save the tutor state" }
        cached = next
    }

    /** After a crash while loading, that setup is avoided until the learner asks to test again; returns it. */
    fun recover(): Setup? {
        val crashed = read().loading ?: return null
        update {
            val tuning = it.tuning?.takeIf { t -> Setup(t.modelSha, t.settings) != crashed }
            it.copy(loading = null, unsafe = it.unsafe + crashed, tuning = tuning)
        }
        return crashed
    }
}
