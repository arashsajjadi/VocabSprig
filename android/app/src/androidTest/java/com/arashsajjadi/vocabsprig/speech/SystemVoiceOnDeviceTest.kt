package com.arashsajjadi.vocabsprig.speech

import android.os.Bundle
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val TAG = "VocabSprigVoice"

/** The phone's own offline English voices, which read words aloud when no voice pack is added. Run by hand. */
@RunWith(AndroidJUnit4::class)
class SystemVoiceOnDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun anOfflineVoiceProducesAudio() {
        val ready = CountDownLatch(1)
        var status = TextToSpeech.ERROR
        val tts = TextToSpeech(context) { status = it; ready.countDown() }
        assertTrue("engine started", ready.await(20, TimeUnit.SECONDS) && status == TextToSpeech.SUCCESS)
        val voices = tts.voices.orEmpty().filter {
            it.locale.language == "en" && !it.isNetworkConnectionRequired &&
                it.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) != true
        }.sortedBy { it.name }
        assumeTrue("no installed offline English voice", voices.isNotEmpty())

        var error: Int? = null
        var done = CountDownLatch(1)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) = done.countDown()

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = done.countDown()

            override fun onError(utteranceId: String?, errorCode: Int) {
                error = errorCode
                done.countDown()
            }
        })
        var working = 0
        for (voice in voices) {
            tts.voice = voice
            error = null
            done = CountDownLatch(1)
            val file = File(context.cacheDir, "probe.wav")
            val started = SystemClock.elapsedRealtime()
            tts.synthesizeToFile("The city plans to mitigate the risk of flooding.", Bundle(), file, voice.name)
            val finished = done.await(60, TimeUnit.SECONDS)
            val bytes = file.length()
            Log.i(TAG, "tts engine=${tts.defaultEngine} voice=${voice.name} finished=$finished error=$error " +
                "bytes=$bytes ms=${SystemClock.elapsedRealtime() - started}")
            file.delete()
            if (finished && error == null && bytes > 10_000) working++
        }
        tts.shutdown()
        assertTrue("at least one listed voice produces audio ($working of ${voices.size})", working > 0)
    }
}
