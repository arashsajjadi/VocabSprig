package com.arashsajjadi.vocabsprig.tutor

import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** LiteRT-LM, the only language model runtime in the app. */
class LiteRtLoader(private val cacheDir: File) : ModelLoader {
    override suspend fun load(file: File, settings: ModelSettings): LoadedModel = withContext(Dispatchers.IO) {
        check(supported()) { "This phone's processor cannot run the tutor model." }
        openLiteRtModel(file.path, settings, cacheDir.apply { mkdirs() }.path)
    }

    companion object {
        /** The runtime ships 64-bit libraries only. */
        fun supported(): Boolean = Build.SUPPORTED_ABIS.any { it == "arm64-v8a" || it == "x86_64" }
    }
}
