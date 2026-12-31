package com.arashsajjadi.vocabsprig.speech

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

data class RecordingLevel(val elapsedMs: Long, val level: Float)

sealed interface Capture {
    /** [interrupted] when something else, such as a call, took the audio. */
    data class Done(val pcm: Pcm, val check: AudioCheck, val interrupted: Boolean) : Capture

    /** The microphone could not be opened, for example because another app holds it. */
    data object Unavailable : Capture
}

/**
 * Records from the microphone only while [record] runs; sound stays in memory until the caller saves it.
 * The caller must hold the RECORD_AUDIO permission.
 */
class Recorder(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val stopRequested = AtomicBoolean()
    private val interrupted = AtomicBoolean()
    private val _level = MutableStateFlow(RecordingLevel(0, 0f))
    val level: StateFlow<RecordingLevel> = _level.asStateFlow()

    fun stop() = stopRequested.set(true)

    /** Records until [stop], [maxSeconds] or another app takes the audio. Cancelling discards the sound. */
    @SuppressLint("MissingPermission")
    suspend fun record(maxSeconds: Int): Capture = withContext(Dispatchers.IO) {
        stopRequested.set(false)
        interrupted.set(false)
        _level.value = RecordingLevel(0, 0f)
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            .setOnAudioFocusChangeListener { change ->
                if (change < 0) {
                    interrupted.set(true)
                    stopRequested.set(true)
                }
            }
            .build()
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return@withContext Capture.Unavailable
        try {
            val minimum = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minimum <= 0) return@withContext Capture.Unavailable
            val recorder = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum, RATE / 2),
                )
            }.getOrNull() ?: return@withContext Capture.Unavailable
            try {
                if (recorder.state != AudioRecord.STATE_INITIALIZED) return@withContext Capture.Unavailable
                recorder.startRecording()
                if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) return@withContext Capture.Unavailable
                val samples = ShortArray(maxSeconds * RATE)
                val chunk = ShortArray(RATE / 20)
                var count = 0
                while (!stopRequested.get() && count < samples.size) {
                    ensureActive()
                    val read = recorder.read(chunk, 0, minOf(chunk.size, samples.size - count))
                    if (read < 0) return@withContext Capture.Unavailable
                    chunk.copyInto(samples, count, 0, read)
                    count += read
                    _level.value = RecordingLevel(count * 1000L / RATE, AudioQuality.meter(chunk, read))
                }
                recorder.stop()
                val pcm = Pcm(samples.copyOf(count), RATE)
                Capture.Done(pcm, AudioQuality.check(pcm), interrupted.get())
            } finally {
                recorder.release()
            }
        } finally {
            audio.abandonAudioFocusRequest(focus)
        }
    }

    private companion object {
        const val RATE = 16_000
    }
}
