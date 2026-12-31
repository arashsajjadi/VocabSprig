package com.arashsajjadi.vocabsprig.tutor

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.io.File

/** Stands in for the runtime: records what it was asked and answers as told. */
internal class FakeLoader : ModelLoader {
    val loads = mutableListOf<ModelSettings>()
    val prompts = mutableListOf<Pair<Prompt, String?>>()
    var closed = 0
    var failLoad: Set<Compute> = emptySet()
    var reply: (ModelSettings, Prompt, String?) -> Flow<String> = { _, _, _ -> flow { emit("ok") } }

    fun answer(vararg pieces: String) {
        reply = { _, _, _ -> flow { pieces.forEach { emit(it) } } }
    }

    override suspend fun load(file: File, settings: ModelSettings): LoadedModel {
        check(file.isFile)
        loads += settings
        if (settings.compute in failLoad) error("this processor failed")
        return object : LoadedModel {
            override fun generate(prompt: Prompt, jsonSchema: String?, temperature: Double): Flow<String> {
                prompts += prompt to jsonSchema
                return reply(settings, prompt, jsonSchema)
            }

            override fun close() {
                closed++
            }
        }
    }
}

internal class FakeConditions(var defer: String? = null, var hot: Boolean = false) : DeviceConditions {
    override fun deferReason() = defer
    override fun severeHeat() = hot
    override fun cpuThreads() = 4
}
