package com.arashsajjadi.vocabsprig.tutor

import kotlinx.coroutines.flow.Flow
import java.io.File

enum class Compute { GPU, CPU }

/** Multi-token prediction with the drafter inside Gemma 4 files: it changes speed and memory, not the answer. */
enum class Speculative { OFF, ON, ADAPTIVE }

data class ModelSettings(val compute: Compute, val threads: Int? = null, val speculative: Speculative = Speculative.OFF)

/** Identifies a loaded model, so the same setup is reused instead of loaded twice. */
data class ModelKey(val sha256: String, val settings: ModelSettings)

/** A model held in memory. Used by one request at a time. */
interface LoadedModel : AutoCloseable {
    /** Streams the reply piece by piece. Cancelling the collector stops generation. */
    fun generate(prompt: Prompt, jsonSchema: String? = null, temperature: Double): Flow<String>
}

fun interface ModelLoader {
    suspend fun load(file: File, settings: ModelSettings): LoadedModel
}
