package com.arashsajjadi.vocabsprig.speech

import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import java.io.File
import java.security.MessageDigest

/** A loaded embedded voice. */
interface VoiceEngine : AutoCloseable {
    fun speak(text: String, speaker: Int, speed: Float): Pair<FloatArray, Int>
}

/** A loaded offline recogniser. */
interface RecogniserEngine : AutoCloseable {
    fun transcribe(pcm: Pcm): String
}

/**
 * The voice and recogniser models from installed packs, run by sherpa-onnx on the CPU. Every file was
 * checked against the catalogue when it was installed.
 */
object SherpaEngines {
    /** [lexicon] is the app's pronunciation list, see [SherpaEngines.lexicon]. */
    fun voice(pack: InstalledPack, lexicon: File, threads: Int): VoiceEngine {
        val model = when (pack.pack.engine) {
            "kokoro" -> OfflineTtsModelConfig(
                kokoro = OfflineTtsKokoroModelConfig(
                    model = pack.file("model").path,
                    voices = pack.file("voices").path,
                    tokens = pack.file("tokens").path,
                    lexicon = lexicon.path,
                ),
                numThreads = threads,
            )
            "vits" -> OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(
                    model = pack.file("model").path,
                    tokens = pack.file("tokens").path,
                    lexicon = lexicon.path,
                ),
                numThreads = threads,
            )
            else -> error("unknown voice engine ${pack.pack.engine}")
        }
        val tts = OfflineTts(config = OfflineTtsConfig(model = model))
        return object : VoiceEngine {
            override fun speak(text: String, speaker: Int, speed: Float): Pair<FloatArray, Int> {
                val written = SpokenText.normalise(text)
                val input = if (pack.pack.engine == "vits") SpokenText.asSentence(written) else written
                val audio = tts.generate(input, sid = speaker, speed = speed)
                return audio.samples to audio.sampleRate
            }

            override fun close() = tts.release()
        }
    }

    fun recogniser(pack: InstalledPack, threads: Int): RecogniserEngine {
        val model = when (pack.pack.engine) {
            "moonshine" -> OfflineModelConfig(
                moonshine = OfflineMoonshineModelConfig(
                    encoder = pack.file("encoder").path,
                    mergedDecoder = pack.file("decoder").path,
                ),
                tokens = pack.file("tokens").path,
                numThreads = threads,
            )
            "whisper" -> OfflineModelConfig(
                whisper = OfflineWhisperModelConfig(
                    encoder = pack.file("encoder").path,
                    decoder = pack.file("decoder").path,
                ),
                tokens = pack.file("tokens").path,
                numThreads = threads,
                modelType = "whisper",
            )
            else -> error("unknown recogniser ${pack.pack.engine}")
        }
        val recognizer = OfflineRecognizer(config = OfflineRecognizerConfig(modelConfig = model))
        return object : RecogniserEngine {
            override fun transcribe(pcm: Pcm): String =
                AudioQuality.segments(pcm).joinToString(" ") { decode(it) }.trim()

            private fun decode(pcm: Pcm): String {
                val stream = recognizer.createStream()
                try {
                    stream.acceptWaveform(pcm.floats(), pcm.sampleRate)
                    recognizer.decode(stream)
                    return recognizer.getResult(stream).text.trim()
                } finally {
                    stream.release()
                }
            }

            override fun close() = recognizer.release()
        }
    }

    /**
     * The voices read their pronunciation list from a file, so the bundled one is copied out once per version
     * of its content; older copies are removed.
     */
    fun lexicon(content: ByteArray, folder: File): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) }.take(16)
        val target = File(folder, "lexicon-$digest.txt")
        if (target.isFile && target.length() == content.size.toLong()) return target
        folder.mkdirs()
        folder.listFiles()?.filter { it.name.startsWith("lexicon-") }?.forEach { it.delete() }
        val partial = File(folder, "lexicon.part")
        partial.writeBytes(content)
        check(partial.renameTo(target)) { "could not write the pronunciation list" }
        return target
    }
}
