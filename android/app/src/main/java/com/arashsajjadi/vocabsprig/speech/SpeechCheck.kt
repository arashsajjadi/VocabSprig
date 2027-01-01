package com.arashsajjadi.vocabsprig.speech

import kotlin.math.sqrt

/**
 * What a check of the installed speech engines found on this device; null means no pack of that kind.
 * The voice must produce audible speech, and the recogniser must hear the bundled clip back. Neither says
 * anything about the microphone.
 */
data class SpeechCheck(
    val voice: Boolean?,
    val recognised: Boolean?,
    val heard: String?,
    val voiceTime: EngineTime? = null,
    val recogniserTime: EngineTime? = null,
) {
    /** One run including loading the model, then one with it already loaded, in milliseconds. */
    data class EngineTime(val coldMs: Long, val warmMs: Long)

    companion object {
        /** Spoken by the bundled clip (tools/speech-eval/make_check_clip.py). */
        const val SENTENCE = "Please water the young plants before the weekend."
        const val CLIP = "speech/check.wav"
        private const val MIN_SECONDS = 1.0
        private const val MIN_LEVEL = 0.01

        fun audible(samples: FloatArray, sampleRate: Int): Boolean =
            sampleRate > 0 && samples.size >= MIN_SECONDS * sampleRate &&
                sqrt(samples.fold(0.0) { sum, s -> sum + s * s } / samples.size) >= MIN_LEVEL

        /** One word may differ, so punctuation and a single slip do not fail a working recogniser. */
        fun matches(heard: String, expected: String = SENTENCE): Boolean {
            val a = words(heard)
            val b = words(expected)
            return distance(a, b) <= 1
        }

        private fun words(text: String) = text.lowercase().split(Regex("[^\\p{L}']+")).filter(String::isNotEmpty)

        private fun distance(a: List<String>, b: List<String>): Int {
            var previous = IntArray(b.size + 1) { it }
            for (i in 1..a.size) {
                val current = IntArray(b.size + 1)
                current[0] = i
                for (j in 1..b.size) {
                    val change = if (a[i - 1] == b[j - 1]) 0 else 1
                    current[j] = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + change)
                }
                previous = current
            }
            return previous[b.size]
        }
    }
}
