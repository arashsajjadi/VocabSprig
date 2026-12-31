package com.arashsajjadi.vocabsprig.speech

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

/** Plays short clips from memory: the learner's recording or a generated voice. A new clip stops the old one. */
class AudioPlayer {
    private val latest = AtomicInteger()
    private val playing = Mutex()

    fun stop() {
        latest.incrementAndGet()
    }

    /** Returns when the clip ends or [stop] is called or another clip starts. */
    suspend fun play(samples: FloatArray, sampleRate: Int) {
        val turn = latest.incrementAndGet()
        playing.withLock {
            if (turn != latest.get()) return
            withContext(Dispatchers.IO) {
                val minimum = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
                    )
                    .setBufferSizeInBytes(maxOf(minimum, sampleRate))
                    .build()
                try {
                    track.play()
                    var offset = 0
                    val chunk = sampleRate / 10
                    while (offset < samples.size && turn == latest.get()) {
                        ensureActive()
                        val written = track.write(samples, offset, minOf(chunk, samples.size - offset), AudioTrack.WRITE_BLOCKING)
                        if (written <= 0) break
                        offset += written
                    }
                    // Stopping a stream plays out what is buffered, even a clip shorter than the buffer.
                    // The head position is not reliable once stopped, so what is left is read before.
                    val left = (offset - track.playbackHeadPosition).coerceAtLeast(0) * 1000L / sampleRate + TAIL_MS
                    track.stop()
                    var waited = 0L
                    while (turn == latest.get() && waited < left) {
                        ensureActive()
                        delay(20)
                        waited += 20
                    }
                } finally {
                    runCatching { track.pause() }
                    track.release()
                }
            }
        }
    }

    private companion object {
        /** Output latency left to play after the last frame has been handed to the device. */
        const val TAIL_MS = 150L
    }
}
