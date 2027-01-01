package com.arashsajjadi.vocabsprig.speech

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.arashsajjadi.vocabsprig.data.content.Sense
import com.arashsajjadi.vocabsprig.data.Settings
import com.arashsajjadi.vocabsprig.data.SettingsStore
import com.arashsajjadi.vocabsprig.download.Download
import com.arashsajjadi.vocabsprig.download.Downloads
import com.arashsajjadi.vocabsprig.download.RemoteFile
import com.arashsajjadi.vocabsprig.tutor.ResourceCoordinator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import kotlin.time.TimeSource

/** An embedded voice chosen as "pack:speaker". */
data class NeuralChoice(val pack: InstalledPack, val speaker: VoiceSpeaker) {
    val key: String get() = "${pack.pack.id}:${speaker.id}"
}

/**
 * Speech in and out: the phone's own voice, installed embedded voices, installed recognisers and the
 * microphone. Only a download the learner starts uses the network, and recordings are kept only in memory by the
 * caller.
 */
class SpeechService(
    private val app: Application,
    private val scope: CoroutineScope,
    private val coordinator: ResourceCoordinator,
    val system: Speaker,
    private val settings: SettingsStore,
) {
    val catalog by lazy { SpeechCatalog(app.assets.open(SpeechCatalog.ASSET).bufferedReader().use { it.readText() }) }
    val packs by lazy { SpeechPackStore(File(app.noBackupFilesDir, DIRECTORY), catalog) }
    val recorder by lazy { Recorder(app) }
    private val player = AudioPlayer()
    private var speaking: Job? = null
    private val _installed by lazy { MutableStateFlow(packs.installed()) }

    val installed: StateFlow<List<InstalledPack>> get() = _installed.asStateFlow()

    /** Whether words can be read aloud, by the phone's voice or an embedded one. */
    val canSpeak: Flow<Boolean> by lazy {
        combine(system.status, installed) { status, packs ->
            status == VoiceStatus.READY || packs.any { it.pack.kind == PackKind.VOICE }
        }
    }

    suspend fun canSpeakNow(): Boolean {
        if (installed.value.any { it.pack.kind == PackKind.VOICE }) return true
        return system.awaitReady() == VoiceStatus.READY
    }

    /** Kinds of speech files the learner put off downloading since the app started. */
    var declined: Set<PackKind> = emptySet()

    /**
     * The one pack of a kind to offer: the natural voice where there is memory for it, else the small one; the
     * better recogniser, else the tiny one.
     */
    fun suggested(kind: PackKind, totalMemoryMb: Long): SpeechPack? {
        val ids = when (kind) {
            PackKind.VOICE -> if (totalMemoryMb in 1 until NATURAL_VOICE_MB) listOf(LIGHT_VOICE) else listOf(NATURAL_VOICE, LIGHT_VOICE)
            PackKind.RECOGNISER ->
                if (totalMemoryMb in 1 until BASE_RECOGNISER_MB) listOf(TINY_RECOGNISER) else listOf(BASE_RECOGNISER, TINY_RECOGNISER)
        }
        return ids.firstNotNullOfOrNull(catalog::pack)
    }

    fun neuralVoices(): List<NeuralChoice> = installed.value.filter { it.pack.kind == PackKind.VOICE }
        .flatMap { pack -> pack.pack.speakers.map { NeuralChoice(pack, it) } }

    /** The embedded voice to use, or null for the phone's voice. Without a phone voice, any installed one. */
    fun voiceFor(settings: Settings): NeuralChoice? {
        val voices = neuralVoices()
        voices.firstOrNull { it.key == settings.neuralVoice }?.let { return it }
        return voices.firstOrNull().takeIf { system.status.value != VoiceStatus.READY }
    }

    /** Reads [text] aloud, replacing anything being read; the phone's voice is the fallback. */
    fun speak(text: String, slow: Boolean = false, word: Sense? = null) {
        start(text, slow, word)
    }

    /** Like [speak], and returns once the words have been spoken or stopped. */
    suspend fun speakAndWait(text: String, slow: Boolean = false) = start(text, slow, word = null).join()

    private fun start(text: String, slow: Boolean, word: Sense?): Job {
        // Nothing the app says should end up in a recording.
        recorder.stop()
        stop()
        return scope.launch {
            val current = settings.current()
            val rate = if (slow) current.speechRate * SLOW else current.speechRate
            val choice = voiceFor(current)
            if (choice == null || !speakEmbedded(choice, heteronyms.apply(text, word?.lemma, word?.pos), rate)) {
                withContext(Dispatchers.Main) {
                    system.selectVoice(current.voiceName)
                    system.speakAndWait(text, rate)
                }
            }
        }.also { speaking = it }
    }

    /** True when media sound is turned all the way down, so nothing would be heard. */
    fun mediaMuted(): Boolean = app.getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_MUSIC) == 0

    /**
     * Plays a learner's recording. It stops when another app takes the sound or headphones are unplugged, so
     * it is never suddenly heard from the loudspeaker.
     */
    suspend fun play(pcm: Pcm) {
        stop()
        val audio = app.getSystemService(AudioManager::class.java)
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            .setOnAudioFocusChangeListener { if (it < 0) player.stop() }
            .build()
        val unplugged = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) = player.stop()
        }
        ContextCompat.registerReceiver(
            app, unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        audio.requestAudioFocus(focus)
        try {
            player.play(pcm.floats(), pcm.sampleRate)
        } finally {
            audio.abandonAudioFocusRequest(focus)
            app.unregisterReceiver(unplugged)
        }
    }

    fun stop() {
        speaking?.cancel()
        player.stop()
        system.stop()
    }

    private suspend fun speakEmbedded(choice: NeuralChoice, text: String, rate: Float): Boolean {
        val (samples, sampleRate) = synthesise(choice, text, rate) ?: return false
        player.play(samples, sampleRate)
        return true
    }

    private suspend fun synthesise(choice: NeuralChoice, text: String, rate: Float): Pair<FloatArray, Int>? = try {
        val pack = choice.pack
        coordinator.withResource(
            key = "voice" to pack.pack.id,
            load = { withContext(Dispatchers.IO) { SherpaEngines.voice(pack, lexicon(), threads()) } },
        ) { engine -> withContext(Dispatchers.Default) { engine.speak(text, choice.speaker.id, rate.coerceIn(0.5f, 1.5f)) } }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Embedded voice failed", e)
        null
    } catch (e: UnsatisfiedLinkError) {
        Log.w(TAG, "Embedded voices do not run on this device", e)
        null
    }

    private val heteronyms by lazy {
        Heteronyms(app.assets.open(HETERONYMS).bufferedReader().use { it.readLines() })
    }

    private fun lexicon(): File =
        SherpaEngines.lexicon(app.assets.open(LEXICON).use { it.readBytes() }, File(app.noBackupFilesDir, DIRECTORY))

    fun recogniser(settings: Settings): InstalledPack? {
        val all = installed.value.filter { it.pack.kind == PackKind.RECOGNISER }
        return all.firstOrNull { it.pack.id == settings.recogniser } ?: all.firstOrNull()
    }

    /** What the offline recogniser hears, or null when none is installed or it fails. */
    suspend fun transcribe(pcm: Pcm): String? {
        val pack = recogniser(settings.current()) ?: return null
        return try {
            coordinator.withResource(
                key = "recogniser" to pack.pack.id,
                load = { withContext(Dispatchers.IO) { SherpaEngines.recogniser(pack, threads()) } },
            ) { engine -> withContext(Dispatchers.Default) { engine.transcribe(pcm) } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Recogniser failed", e)
            null
        } catch (e: UnsatisfiedLinkError) {
            Log.w(TAG, "Recognisers do not run on this device", e)
            null
        }
    }

    /** Checks the installed voice and recogniser on this device, without the microphone, and times both. */
    suspend fun check(): SpeechCheck {
        val current = settings.current()
        val voice = voiceFor(current) ?: neuralVoices().firstOrNull()
        var voiceTime: SpeechCheck.EngineTime? = null
        val spoke = voice?.let { choice ->
            val (samples, time) = timedTwice { synthesise(choice, SpeechCheck.SENTENCE, 1f) }
            voiceTime = time.takeIf { samples != null }
            samples?.let { (audio, rate) -> SpeechCheck.audible(audio, rate) } ?: false
        }
        if (recogniser(current) == null) return SpeechCheck(spoke, null, null, voiceTime)
        val clip = withContext(Dispatchers.IO) { app.assets.open(SpeechCheck.CLIP).use { readWav(it.readBytes()) } }
        val (heard, time) = timedTwice { transcribe(clip) }
        val recognised = heard != null && SpeechCheck.matches(heard)
        return SpeechCheck(spoke, recognised, heard, voiceTime, time.takeIf { heard != null })
    }

    /** Runs [work] with its model unloaded, then again with it loaded. */
    private suspend fun <T> timedTwice(work: suspend () -> T): Pair<T, SpeechCheck.EngineTime> {
        coordinator.close()
        val clock = TimeSource.Monotonic
        val start = clock.markNow()
        val result = work()
        val cold = start.elapsedNow().inWholeMilliseconds
        val again = clock.markNow()
        work()
        return result to SpeechCheck.EngineTime(cold, again.elapsedNow().inWholeMilliseconds)
    }

    suspend fun install(source: InputStream, size: Long?): PackInstall =
        packs.install(source, size).also { refresh() }

    /** The download of a voice or recogniser, as the background work sees it. */
    fun download(packId: String): Download? {
        val pack = catalog.pack(packId) ?: return null
        fun file(remote: RemoteFile) = pack.files.first { it.sha256 == remote.sha256 }
        return Download(
            id = Downloads.SPEECH_PREFIX + pack.id,
            name = if (pack.kind == PackKind.VOICE) "an offline voice" else "speech recognition",
            files = pack.files.map { RemoteFile(it.source, it.bytes, it.sha256) },
            extraBytes = pack.installedBytes,
            present = { packs.has(pack, file(it)) },
            adopt = { remote, downloaded ->
                packs.adopt(downloaded, remote.sha256)
                refresh()
            },
        )
    }

    private suspend fun refresh() {
        _installed.value = withContext(Dispatchers.IO) { packs.installed() }
    }

    fun remove(pack: SpeechPack) {
        coordinator.closeWhenFree()
        packs.remove(pack)
        _installed.value = packs.installed()
    }

    /** Threads each speech engine uses; sherpa-onnx runs them on the main processor. */
    fun threads(): Int = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)

    companion object {
        const val DIRECTORY = "speech"
        private const val TAG = "Speech"
        private const val LEXICON = "speech/lexicon.txt"
        private const val HETERONYMS = "speech/heteronyms.tsv"
        private const val SLOW = 0.75f
        private const val NATURAL_VOICE = "voice-kokoro"
        private const val LIGHT_VOICE = "voice-kristin"
        private const val BASE_RECOGNISER = "asr-moonshine-base"
        private const val TINY_RECOGNISER = "asr-moonshine-tiny"
        private const val NATURAL_VOICE_MB = 5_200L
        private const val BASE_RECOGNISER_MB = 3_500L
    }
}
