package com.arashsajjadi.vocabsprig.probe

import android.os.Bundle
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val TAG = "VocabSprigProbe"

/**
 * Early risk probes, run by hand on a device or emulator; not part of the app. Push a model first with
 * `adb push model.litertlm /data/local/tmp/vocabsprig/model.litertlm`, otherwise that probe is skipped.
 */
@RunWith(AndroidJUnit4::class)
class OnDeviceProbeTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun anOfflineVoiceProducesAudio() {
        val ready = CountDownLatch(1)
        var status = TextToSpeech.ERROR
        val tts = TextToSpeech(context) { status = it; ready.countDown() }
        assertTrue("engine started", ready.await(20, TimeUnit.SECONDS) && status == TextToSpeech.SUCCESS)
        val voices = tts.voices.orEmpty().filter {
            it.locale.language == "en" && !it.isNetworkConnectionRequired &&
                it.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) != true
        }.sortedBy { it.name }
        assumeTrue("no installed offline English voice", voices.isNotEmpty())

        var error: Int? = null
        var done = CountDownLatch(1)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) = done.countDown()

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = done.countDown()

            override fun onError(utteranceId: String?, errorCode: Int) {
                error = errorCode
                done.countDown()
            }
        })
        var working = 0
        for (voice in voices) {
            tts.voice = voice
            error = null
            done = CountDownLatch(1)
            val file = File(context.cacheDir, "probe.wav")
            val started = SystemClock.elapsedRealtime()
            tts.synthesizeToFile("The city plans to mitigate the risk of flooding.", Bundle(), file, voice.name)
            val finished = done.await(60, TimeUnit.SECONDS)
            val bytes = file.length()
            Log.i(TAG, "tts engine=${tts.defaultEngine} voice=${voice.name} finished=$finished error=$error " +
                "bytes=$bytes ms=${SystemClock.elapsedRealtime() - started}")
            file.delete()
            if (finished && error == null && bytes > 10_000) working++
        }
        tts.shutdown()
        assertTrue("at least one listed voice produces audio ($working of ${voices.size})", working > 0)
    }

    @OptIn(ExperimentalApi::class)
    @Test
    fun aLocalModelAnswersWithoutThinking() = runBlocking {
        val model = File("/data/local/tmp/vocabsprig/model.litertlm")
        assumeTrue("no model pushed to ${model.path}", model.canRead())
        ExperimentalFlags.enableBenchmark = true
        val cache = File(context.cacheDir, "probe-llm").apply { mkdirs() }

        var started = SystemClock.elapsedRealtime()
        val engine = Engine(
            EngineConfig(modelPath = model.path, backend = Backend.CPU(), maxNumTokens = 1024, cacheDir = cache.path),
        )
        engine.initialize()
        val loadMs = SystemClock.elapsedRealtime() - started
        val config = ConversationConfig(
            systemInstruction = Contents.of("You teach English in English. Answer in one short sentence."),
            samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0, seed = 7),
            thinkingConfig = ThinkingConfig(enableThinking = false, thinkingTokenBudget = 0),
        )
        engine.createConversation(config).use { conversation ->
            val text = StringBuilder()
            var firstMs = 0L
            started = SystemClock.elapsedRealtime()
            conversation.sendMessageStream("What does \"mitigate\" mean?").collect { message ->
                if (firstMs == 0L) firstMs = SystemClock.elapsedRealtime() - started
                message.contents.contents.filterIsInstance<Content.Text>().forEach { text.append(it.text) }
            }
            val totalMs = SystemClock.elapsedRealtime() - started
            val bench = conversation.getBenchmarkInfo()
            Log.i(
                TAG,
                "llm load_ms=$loadMs first_ms=$firstMs total_ms=$totalMs " +
                    "prefill_tok=${bench.lastPrefillTokenCount} decode_tok=${bench.lastDecodeTokenCount} " +
                    "decode_tps=${"%.2f".format(bench.lastDecodeTokensPerSecond)} reply=$text",
            )
            assertTrue("a reply", text.isNotBlank())
        }
        engine.close()
    }
}
