package com.arashsajjadi.vocabsprig.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

class SpeechSignalTest {
    private val rate = 16_000

    /** Speech-like: a tone that comes and goes over [noise]. */
    private fun sound(level: Double, noise: Double = 0.0005, seconds: Double = 2.0): Pcm {
        val random = Random(7)
        return Pcm(
            ShortArray((seconds * rate).toInt()) { i ->
                val speaking = (i / (rate / 4)) % 2 == 1
                val value = (if (speaking) level * sin(2 * PI * 220 * i / rate) else 0.0) +
                    noise * (random.nextDouble() * 2 - 1)
                (value * 32767).coerceIn(-32768.0, 32767.0).toInt().toShort()
            },
            rate,
        )
    }

    @Test
    fun recordingProblemsAreRecognised() {
        assertNull(AudioQuality.check(sound(0.3)).problem)
        assertEquals(AudioProblem.SILENT, AudioQuality.check(sound(0.0)).problem)
        assertEquals(AudioProblem.TOO_QUIET, AudioQuality.check(sound(0.008)).problem)
        assertEquals(AudioProblem.CLIPPED, AudioQuality.check(sound(3.0)).problem)
        assertEquals(AudioProblem.NOISY, AudioQuality.check(sound(0.1, noise = 0.1)).problem)
        assertEquals(AudioProblem.TOO_SHORT, AudioQuality.check(sound(0.3, seconds = 0.2)).problem)
    }

    @Test
    fun bareWordsBecomeSentencesAndSentencesStayAsTheyAre() {
        assertEquals("Permit.", SpokenText.asSentence("permit"))
        assertEquals("Make a decision.", SpokenText.asSentence("make a decision"))
        assertEquals("Why?", SpokenText.asSentence("Why?"))
        assertEquals("He said “hi.”", SpokenText.asSentence("He said “hi.”"))
    }

    @Test
    fun numbersAreWrittenOutForVoicesThatCannotReadThem() {
        fun says(expected: String, written: String) = assertEquals(expected, SpokenText.normalise(written))
        says("The ticket is one thousand four hundred dollars.", "The ticket is \$1,400.")
        says("It opens after six thirty p.m. or nine o'clock.", "It opens after 6:30 p.m. or 9:00.")
        says("Since the nineteen sixties, and in the twenty tens.", "Since the 1960s, and in the 2010s.")
        says("In twenty fifteen, two thousand eight and nineteen oh five.", "In 2015, 2008 and 1905.")
        says("By four thousand residents, about five hundred visitors.", "By 4,000 residents, about 500 visitors.")
        says("A quake of six point one; seventy six percent.", "A quake of 6.1; 76%.")
        says("June thirtieth, the twenty first.", "June 30th, the 21st.")
        says("Number four thousand four hundred seventeen.", "Number 4417.")
        says("Terminal one, platform two, code zero seven.", "Terminal 1, platform 2, code 07.")
        says("No digits here.", "No digits here.")
    }

    @Test
    fun theStressCueComesFromTheDictionary() {
        assertEquals("Main stress: the first of three syllables.", stressCue("M IH1 T AH0 G EY2 T"))
        assertEquals("Main stress: the second of two syllables.", stressCue("P R IY0 V EH1 N T"))
        assertNull(stressCue("K AE1 T"))
        assertNull(stressCue("L UH1 K AH1 P"))
        assertNull(stressCue(null))
    }

    @Test
    fun longRecordingsAreCutAtPausesSoNothingIsDropped() {
        val rate = 16_000
        // Seventy seconds of sound with short pauses every 24 seconds.
        val samples = ShortArray(70 * rate) { i -> if (i % (24 * rate) >= 23 * rate) 0 else if (i % 2 == 0) 8_000 else -8_000 }
        val parts = AudioQuality.segments(Pcm(samples, rate))
        assertTrue(parts.all { it.durationMs <= 28_000 })
        assertEquals(samples.size, parts.sumOf { it.samples.size })
        // Every cut falls in a pause.
        parts.dropLast(1).runningFold(0) { at, part -> at + part.samples.size }.drop(1).forEach { cut ->
            assertEquals(0, samples[cut].toInt())
        }
    }
}
