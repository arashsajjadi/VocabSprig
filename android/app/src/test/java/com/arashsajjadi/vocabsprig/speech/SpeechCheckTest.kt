package com.arashsajjadi.vocabsprig.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SpeechCheckTest {
    private val clip = readWav(File("src/main/assets/${SpeechCheck.CLIP}").readBytes())

    @Test
    fun theBundledClipIsAShortRecordingOfSpeech() {
        assertEquals(16_000, clip.sampleRate)
        assertTrue(clip.durationMs in 2_000..4_000)
        assertNull(AudioQuality.check(clip).problem)
        assertTrue(SpeechCheck.audible(clip.floats(), clip.sampleRate))
    }

    @Test
    fun silenceOrAClipTooShortIsNotAWorkingVoice() {
        assertFalse(SpeechCheck.audible(FloatArray(48_000), 16_000))
        assertFalse(SpeechCheck.audible(FloatArray(800) { 0.5f }, 16_000))
    }

    @Test
    fun oneDifferentWordPassesAndMoreDoNot() {
        assertTrue(SpeechCheck.matches("Please water the young plants before the weekend."))
        assertTrue(SpeechCheck.matches("please water the young plant before the weekend"))
        assertFalse(SpeechCheck.matches("Please water the yellow pants before the weekend."))
        assertFalse(SpeechCheck.matches(""))
    }

    @Test
    fun otherFilesAreRefused() {
        assertThrows(IllegalArgumentException::class.java) { readWav("RIFF????OGGS".toByteArray()) }
        assertThrows(IllegalArgumentException::class.java) { readWav(ByteArray(4)) }
    }
}
