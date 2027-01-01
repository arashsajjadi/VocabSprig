package com.arashsajjadi.vocabsprig.tutor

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
import com.google.ai.edge.litertlm.SpeculativeDecodingConfig
import com.google.ai.edge.litertlm.SpeculativeDecodingMode
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/*
 * Plain LiteRT-LM code, shared by the app and the desktop evaluation so both run the same configuration.
 * Thinking output is always off.
 */

/** Loads the model; blocking, and it frees what it built when loading fails. */
fun openLiteRtModel(path: String, settings: ModelSettings, cacheDir: String): LoadedModel {
    val backend = when (settings.compute) {
        Compute.GPU -> Backend.GPU()
        Compute.CPU -> Backend.CPU(threadCount = settings.threads)
    }
    val engine = Engine(
        EngineConfig(
            modelPath = path,
            backend = backend,
            maxNumTokens = ContextBuilder.WINDOW_TOKENS,
            cacheDir = cacheDir,
            speculativeDecodingConfig = when (settings.speculative) {
                Speculative.OFF -> null // The runtime's default.
                Speculative.ON -> SpeculativeDecodingConfig(SpeculativeDecodingMode.ON)
                Speculative.ADAPTIVE -> SpeculativeDecodingConfig(SpeculativeDecodingMode.ADAPTIVE)
            },
        ),
    )
    try {
        engine.initialize()
    } catch (failure: Throwable) {
        runCatching { engine.close() }
        throw failure
    }
    return LiteRtModel(engine)
}

private class LiteRtModel(private val engine: Engine) : LoadedModel {
    /** The last generation, until native code has stopped using the engine. */
    @Volatile private var running: CountDownLatch? = null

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
        running = finished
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

    override fun close() {
        // Closing the engine while native code still generates can crash the app, so a generation that will
        // not stop in time is closed behind it once it does.
        val generating = running
        if (generating?.await(CLOSE_WAIT_MS, TimeUnit.MILLISECONDS) == false) {
            thread(isDaemon = true) {
                generating.await()
                engine.close()
            }
        } else {
            engine.close()
        }
    }

    private companion object {
        const val SEED = 7
        const val CANCEL_WAIT_MS = 5_000L
        const val CLOSE_WAIT_MS = 30_000L
        val THINKING_OFF = ThinkingConfig(enableThinking = false, thinkingTokenBudget = 0)
    }
}
