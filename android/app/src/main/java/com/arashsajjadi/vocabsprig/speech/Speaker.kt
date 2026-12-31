package com.arashsajjadi.vocabsprig.speech

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Why spoken audio is or is not available, shown to the learner as it is. [FAILED] means voices are listed
 * but the engine could not produce audio with them.
 */
enum class VoiceStatus { STARTING, READY, NO_OFFLINE_VOICE, NO_ENGINE, FAILED }

data class VoiceOption(val name: String, val locale: Locale, val quality: Int)

/**
 * Speech output through an installed Android text-to-speech engine. Only voices that report they work
 * without a network are used, so listening exercises never send text anywhere. An engine can list a voice
 * it cannot use, so a voice counts as ready only after it has synthesised audio.
 */
class Speaker(context: Context) {
    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val ready = CompletableDeferred<VoiceStatus>()
    private var engine: TextToSpeech? = null
    private val _status = MutableStateFlow(VoiceStatus.STARTING)
    val status: StateFlow<VoiceStatus> = _status.asStateFlow()
    private val _speaking = MutableStateFlow(false)
    val speaking: StateFlow<Boolean> = _speaking.asStateFlow()

    private var voices: List<Voice> = emptyList()
    var dialect: Locale = Locale.CANADA
        set(value) {
            field = value
            if (_status.value == VoiceStatus.READY) choose(preferred)
        }
    private var preferred: String? = null

    private val checkFile = File(appContext.cacheDir, "voice-check.wav")
    private var untried: List<Voice> = emptyList()
    private var checkId: String? = null
    private val waiting = ConcurrentHashMap<String, CompletableDeferred<Unit>>()

    fun start() {
        if (engine != null) return
        engine = TextToSpeech(appContext) { code -> handler.post { initialised(code) } }
        handler.postDelayed({ if (_status.value == VoiceStatus.STARTING && checkId == null) publish(VoiceStatus.NO_ENGINE) }, INIT_TIMEOUT_MS)
    }

    /** Waits for the first verdict, then reports the current one. */
    suspend fun awaitReady(): VoiceStatus {
        start()
        ready.await()
        return _status.value
    }

    fun offlineVoices(): List<VoiceOption> =
        voices.map { VoiceOption(it.name, it.locale, it.quality) }.sortedWith(compareByDescending<VoiceOption> { it.quality }.thenBy { it.name })

    fun selectVoice(name: String?) {
        if (name == preferred) return
        preferred = name
        when (_status.value) {
            VoiceStatus.READY -> choose(name)
            VoiceStatus.FAILED -> retry()
            else -> Unit
        }
    }

    /** Checks the voices again, for example after the learner installed voice data. */
    fun retry() {
        if (_status.value == VoiceStatus.STARTING) return
        val tts = engine
        _status.value = VoiceStatus.STARTING
        if (tts == null || ready.isCompleted && voices.isEmpty()) {
            shutdown()
            start()
        } else {
            verify(tts)
        }
    }

    val voiceName: String? get() = runCatching { engine?.voice?.name }.getOrNull()

    /** Package name of the speech engine in use. */
    val engineName: String? get() = runCatching { engine?.defaultEngine }.getOrNull()

    /** Returns false when no working offline voice is available, so the caller can show the text instead. */
    fun speak(text: String, rate: Float = 1.0f): Boolean = queue(text, rate, UUID.randomUUID().toString())

    /** Like [speak], and returns once the words have been spoken or stopped. */
    suspend fun speakAndWait(text: String, rate: Float = 1.0f): Boolean {
        val id = UUID.randomUUID().toString()
        val done = CompletableDeferred<Unit>()
        waiting[id] = done
        return try {
            queue(text, rate, id).also { queued ->
                // Some engines never report back, so the wait has a limit that grows with the text.
                if (queued) withTimeoutOrNull(WAIT_BASE_MS + text.length * WAIT_PER_CHARACTER_MS) { done.await() }
            }
        } finally {
            waiting.remove(id)
        }
    }

    private fun queue(text: String, rate: Float, id: String): Boolean {
        val tts = engine ?: return false
        if (_status.value != VoiceStatus.READY) return false
        tts.setSpeechRate(rate.coerceIn(0.5f, 1.5f))
        return tts.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), id) == TextToSpeech.SUCCESS
    }

    fun stop() {
        engine?.stop()
        _speaking.value = false
    }

    fun shutdown() {
        handler.removeCallbacksAndMessages(null)
        engine?.shutdown()
        engine = null
    }

    private fun initialised(code: Int) {
        val tts = engine
        if (code != TextToSpeech.SUCCESS || tts == null) {
            publish(VoiceStatus.NO_ENGINE)
            return
        }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                if (!isCheck(utteranceId)) _speaking.value = true
            }

            override fun onDone(utteranceId: String?) {
                waiting[utteranceId ?: return]?.complete(Unit)
                handler.post { finished(utteranceId, success = true) }
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                waiting[utteranceId ?: return]?.complete(Unit)
            }

            // Newer engines call the overload with an error code, which by default ends up here.
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                waiting[utteranceId ?: return]?.complete(Unit)
                handler.post { finished(utteranceId, success = false) }
            }
        })
        verify(tts)
    }

    /** Synthesises a short phrase with each voice in order of preference until one produces audio. */
    private fun verify(tts: TextToSpeech) {
        voices = runCatching { tts.voices.orEmpty().filter(::offlineEnglish) }.getOrDefault(emptyList())
        if (voices.isEmpty()) {
            publish(VoiceStatus.NO_OFFLINE_VOICE)
            return
        }
        untried = voices.sortedWith(preference().reversed()).take(MAX_CHECKED_VOICES)
        tryNext()
    }

    private fun tryNext() {
        val tts = engine ?: return
        val voice = untried.firstOrNull()
        if (voice == null) {
            checkId = null
            publish(VoiceStatus.FAILED)
            return
        }
        untried = untried.drop(1)
        val id = CHECK_PREFIX + UUID.randomUUID()
        checkId = id
        checkFile.delete()
        val queued = runCatching {
            tts.setVoice(voice) == TextToSpeech.SUCCESS &&
                tts.synthesizeToFile(CHECK_TEXT, Bundle(), checkFile, id) == TextToSpeech.SUCCESS
        }.getOrDefault(false)
        if (!queued) finished(id, success = false)
        else handler.postDelayed({ finished(id, success = false) }, CHECK_TIMEOUT_MS)
    }

    private fun finished(utteranceId: String?, success: Boolean) {
        if (!isCheck(utteranceId)) {
            _speaking.value = false
            if (!success) _status.value = VoiceStatus.FAILED
            return
        }
        if (utteranceId != checkId) return // A late answer to a check that already timed out.
        checkId = null
        val audible = success && checkFile.length() > WAV_HEADER_BYTES
        checkFile.delete()
        if (audible) publish(VoiceStatus.READY) else tryNext()
    }

    private fun publish(status: VoiceStatus) {
        _status.value = status
        ready.complete(status)
    }

    private fun isCheck(utteranceId: String?) = utteranceId?.startsWith(CHECK_PREFIX) == true

    private fun preference(): Comparator<Voice> = compareBy<Voice> { it.name == preferred }
        .thenBy { it.locale.country == dialect.country }
        .thenBy { it.locale.country == Locale.US.country }
        .thenBy { it.quality }
        .thenBy { it.name }

    private fun choose(name: String?): Boolean {
        val tts = engine ?: return false
        val voice = voices.firstOrNull { it.name == name } ?: voices.maxWithOrNull(preference()) ?: return false
        return runCatching { tts.setVoice(voice) == TextToSpeech.SUCCESS }.getOrDefault(false)
    }

    private fun offlineEnglish(voice: Voice): Boolean =
        voice.locale.language == Locale.ENGLISH.language &&
            !voice.isNetworkConnectionRequired &&
            voice.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) != true

    private companion object {
        const val CHECK_PREFIX = "voice-check-"
        const val CHECK_TEXT = "Ready."
        const val CHECK_TIMEOUT_MS = 5_000L
        const val INIT_TIMEOUT_MS = 10_000L
        const val MAX_CHECKED_VOICES = 4
        const val WAV_HEADER_BYTES = 44L
        const val WAIT_BASE_MS = 5_000L
        const val WAIT_PER_CHARACTER_MS = 150L
    }
}
