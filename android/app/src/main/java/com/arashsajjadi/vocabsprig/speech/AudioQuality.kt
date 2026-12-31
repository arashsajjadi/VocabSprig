package com.arashsajjadi.vocabsprig.speech

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/** Mono 16-bit sound, the only format the app records. */
class Pcm(val samples: ShortArray, val sampleRate: Int) {
    val durationMs: Long get() = samples.size * 1000L / sampleRate

    fun floats(): FloatArray = FloatArray(samples.size) { samples[it] / 32768f }
}

/** Why a recording may not be usable, in the order they are reported. */
enum class AudioProblem { TOO_SHORT, SILENT, TOO_QUIET, CLIPPED, NOISY }

data class AudioCheck(val problem: AudioProblem?, val speechMs: Long)

/** Simple signal checks, so the learner hears about a silent or distorted recording right away. */
object AudioQuality {
    private const val FRAME_MS = 30
    private const val SILENT_LEVEL = 0.003
    private const val QUIET_LEVEL = 0.012
    private const val CLIP_SHARE = 0.005
    private const val MIN_DURATION_MS = 300L
    private const val SEGMENT_SECONDS = 28

    fun check(pcm: Pcm): AudioCheck {
        val frame = pcm.sampleRate * FRAME_MS / 1000
        val levels = (0 until pcm.samples.size / frame).map { rms(pcm.samples, it * frame, frame) }
        if (pcm.durationMs < MIN_DURATION_MS || levels.isEmpty()) return AudioCheck(AudioProblem.TOO_SHORT, 0)
        val sorted = levels.sorted()
        val floor = sorted[(sorted.size - 1) / 10]
        val peak = sorted[(sorted.size - 1) * 95 / 100]
        val threshold = max(floor * 3, SILENT_LEVEL)
        val speechMs = levels.count { it > threshold } * FRAME_MS.toLong()
        val clipped = pcm.samples.count { abs(it.toInt()) >= 32_700 }.toDouble() / pcm.samples.size
        val problem = when {
            peak < SILENT_LEVEL -> AudioProblem.SILENT
            peak < QUIET_LEVEL -> AudioProblem.TOO_QUIET
            clipped > CLIP_SHARE -> AudioProblem.CLIPPED
            // Steady loud background: speech barely rises above the quietest parts.
            floor > QUIET_LEVEL && 20 * log10(peak / floor) < 10 -> AudioProblem.NOISY
            else -> null
        }
        return AudioCheck(problem, speechMs)
    }

    /**
     * Cuts a long recording at pauses: the recognisers read only about half a minute at a time and would
     * silently drop the rest.
     */
    fun segments(pcm: Pcm, maxSeconds: Int = SEGMENT_SECONDS): List<Pcm> {
        val longest = maxSeconds * pcm.sampleRate
        val frame = pcm.sampleRate / 5
        val parts = mutableListOf<Pcm>()
        var start = 0
        while (pcm.samples.size - start > longest) {
            // The quietest fifth of a second in the last quarter is most likely a pause between words.
            val quietest = (start + longest * 3 / 4..start + longest - frame step frame).minBy { rms(pcm.samples, it, frame) }
            val cut = quietest + frame / 2
            parts += Pcm(pcm.samples.copyOfRange(start, cut), pcm.sampleRate)
            start = cut
        }
        parts += Pcm(pcm.samples.copyOfRange(start, pcm.samples.size), pcm.sampleRate)
        return parts
    }

    /** Loudness for a live meter, 0 (below about -50 dB) to 1 (full scale). */
    fun meter(samples: ShortArray, length: Int): Float {
        if (length == 0) return 0f
        val level = rms(samples, 0, length)
        return if (level <= 0) 0f else ((20 * log10(level) + 50) / 50).toFloat().coerceIn(0f, 1f)
    }

    private fun rms(samples: ShortArray, start: Int, length: Int): Double {
        var sum = 0.0
        for (i in start until start + length) {
            val value = samples[i] / 32768.0
            sum += value * value
        }
        return sqrt(sum / length)
    }
}
