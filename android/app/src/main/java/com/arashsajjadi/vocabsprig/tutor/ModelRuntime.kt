package com.arashsajjadi.vocabsprig.tutor

import android.os.Build
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.ResponseFormat
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

enum class Compute { GPU, CPU }

data class ModelSettings(val compute: Compute, val threads: Int? = null)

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

/** LiteRT-LM, the only language model runtime in the app. Thinking output is always off. */
class LiteRtLoader(private val cacheDir: File) : ModelLoader {
    override suspend fun load(file: File, settings: ModelSettings): LoadedModel = withContext(Dispatchers.IO) {
        check(supported()) { "This phone's processor cannot run the tutor model." }
        val backend = when (settings.compute) {
            Compute.GPU -> Backend.GPU()
            Compute.CPU -> Backend.CPU(threadCount = settings.threads)
        }
        val engine = Engine(
            EngineConfig(
                modelPath = file.path,
                backend = backend,
                maxNumTokens = ContextBuilder.WINDOW_TOKENS,
                cacheDir = cacheDir.apply { mkdirs() }.path,
            ),
        )
        try {
            engine.initialize()
        } catch (failure: Throwable) {
            runCatching { engine.close() }
            throw failure
        }
        LiteRtModel(engine)
    }

    companion object {
        /** The runtime ships 64-bit libraries only. */
        fun supported(): Boolean = Build.SUPPORTED_ABIS.any { it == "arm64-v8a" || it == "x86_64" }
    }
}

private class LiteRtModel(private val engine: Engine) : LoadedModel {
    override fun generate(prompt: Prompt, jsonSchema: String?, temperature: Double): Flow<String> = callbackFlow {
        val conversation = engine.createConversation(
            ConversationConfig(
                systemInstruction = Contents.of(prompt.system),
                initialMessages = prompt.history.map { if (it.fromLearner) Message.user(it.text) else Message.model(it.text) },
                samplerConfig = SamplerConfig(
                    topK = if (temperature == 0.0) 1 else 40, topP = 0.95, temperature = temperature, seed = SEED,
                ),
                maxOutputToken = prompt.maxOutputTokens,
                thinkingConfig = THINKING_OFF,
                enableResponseFormat = jsonSchema != null,
            ),
        )
        val finished = CountDownLatch(1)
        try {
            conversation.sendMessageStream(
                Message.user(prompt.message),
                object : MessageCallback {
                    override fun onMessage(message: Message) {
                        val text = message.contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }
                        if (text.isNotEmpty()) trySend(text)
                    }

                    override fun onDone() {
                        finished.countDown()
                        close()
                    }

                    override fun onError(throwable: Throwable) {
                        finished.countDown()
                        close(throwable)
                    }
                },
                maxOutputToken = prompt.maxOutputTokens,
                thinkingConfig = THINKING_OFF,
                responseFormat = jsonSchema?.let { ResponseFormat.json(it) },
            )
        } catch (failure: Throwable) {
            conversation.close()
            throw failure
        }
        awaitClose {
            if (finished.count > 0) runCatching { conversation.cancelProcess() }
            // Free the conversation only once the native side has stopped using it.
            if (finished.await(CANCEL_WAIT_MS, TimeUnit.MILLISECONDS)) runCatching { conversation.close() }
        }
    }.buffer(Channel.UNLIMITED).flowOn(Dispatchers.IO)

    override fun close() = engine.close()

    private companion object {
        const val SEED = 7
        const val CANCEL_WAIT_MS = 5_000L
        val THINKING_OFF = ThinkingConfig(enableThinking = false, thinkingTokenBudget = 0)
    }
}
