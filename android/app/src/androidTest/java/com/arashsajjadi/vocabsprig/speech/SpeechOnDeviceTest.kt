package com.arashsajjadi.vocabsprig.speech

import android.Manifest
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.arashsajjadi.vocabsprig.VocabSprigApp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.roundToInt

/**
 * Installs real speech packs and runs them on this device. Put the pack files in the app's files/speech-import
 * first, for example with `adb shell run-as <package> cp`; without them the test is skipped. It writes
 * files/speech-device-report.txt.
 */
@RunWith(AndroidJUnit4::class)
class SpeechOnDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as VocabSprigApp
    private val report = StringBuilder()

    private fun line(text: String) {
        Log.i("SpeechDevice", text)
        report.appendLine(text)
    }

    /** The voices skip words their list lacks; the tokens for a sense's own pronunciation must not be skipped. */
    @Test
    fun senseTokensAreSpoken() {
        val packs = app.graph.speech.installed.value
        val voices = packs.filter { it.pack.kind == PackKind.VOICE }
        assumeTrue("No voice installed", voices.isNotEmpty())
        val lexicon = SherpaEngines.lexicon(app.assets.open("speech/lexicon.txt").use { it.readBytes() }, File(app.cacheDir, "speech-test"))
        val tokens = app.assets.open("speech/heteronyms.tsv").bufferedReader().use { it.readLines() }.map { it.split('\t')[2] }
        for (pack in voices) {
            SherpaEngines.voice(pack, lexicon, THREADS).use { engine ->
                for (word in listOf("zzqxv") + tokens) {
                    val (samples, _) = engine.speak(word, pack.pack.speakers.first().id, 1.0f)
                    if (word != "zzqxv") assertTrue("$word gave no sound", samples.isNotEmpty())
                }
            }
        }
        // sherpa-onnx names each word it leaves out; the made-up one shows the log is being read.
        val skipped = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-s", "sherpa-onnx:W"))
            .inputStream.bufferedReader().use { it.readLines() }
            .filter { "OOV word skipped" in it }.map { it.substringAfterLast(": '").removeSuffix("'").lowercase() }.toSet()
        line("skipped: $skipped")
        assertTrue("the voice log could not be read", "zzqxv" in skipped)
        assertTrue("skipped ${tokens.filter { it in skipped }}", tokens.none { it in skipped })
    }

    @Test
    fun installedPacksSpeakAndRecognise() {
        val source = File(app.filesDir, "speech-import")
        assumeTrue("No pack files to import", source.isDirectory && !source.listFiles().isNullOrEmpty())
        val speech = app.graph.speech
        runBlocking {
            for (file in source.listFiles()!!.sortedBy { it.name }) {
                val started = SystemClock.elapsedRealtime()
                val result = file.inputStream().use { speech.install(it, file.length()) }
                line("install ${file.name}: ${result.javaClass.simpleName} in ${since(started)} ms")
                assertTrue("$result", result is PackInstall.Accepted)
            }
        }
        val packs = speech.installed.value
        line("installed: ${packs.joinToString { it.pack.id }}")
        val check = runBlocking { speech.check() }
        line("self-check: voice ${check.voice}, recogniser ${check.recognised}, heard ${check.heard}")
        assertTrue("$check", check.voice == true && check.recognised == true)
        val words = app.assets.open("speech/lexicon.txt").use { it.readBytes() }
        val lexicon = SherpaEngines.lexicon(words, File(app.cacheDir, "speech-test"))
        val spoken = mutableMapOf<String, Pcm>()
        for (pack in packs.filter { it.pack.kind == PackKind.VOICE }) {
            val started = SystemClock.elapsedRealtime()
            SherpaEngines.voice(pack, lexicon, THREADS).use { engine ->
                line("${pack.pack.id} loaded in ${since(started)} ms")
                for (speaker in pack.pack.speakers) {
                    val begin = SystemClock.elapsedRealtime()
                    val (samples, rate) = engine.speak(SENTENCE, speaker.id, 1.0f)
                    val spent = since(begin)
                    val seconds = samples.size.toDouble() / rate
                    assertTrue("$seconds s", seconds in 2.0..20.0)
                    line("${pack.pack.id}/${speaker.id}: %.1f s of audio in $spent ms (RTF %.2f)".format(seconds, spent / 1000.0 / seconds))
                    spoken["${pack.pack.id}/${speaker.id}"] =
                        Pcm(ShortArray(samples.size) { (samples[it].coerceIn(-1f, 1f) * 32767).roundToInt().toShort() }, rate)
                }
                line("memory with ${pack.pack.id}: ${pss()} MB PSS")
            }
        }
        for (pack in packs.filter { it.pack.kind == PackKind.RECOGNISER }) {
            val started = SystemClock.elapsedRealtime()
            SherpaEngines.recogniser(pack, THREADS).use { engine ->
                line("${pack.pack.id} loaded in ${since(started)} ms")
                for ((voice, pcm) in spoken) {
                    val begin = SystemClock.elapsedRealtime()
                    val heard = engine.transcribe(pcm)
                    line("${pack.pack.id} on $voice (${since(begin)} ms): $heard")
                }
                line("memory with ${pack.pack.id}: ${pss()} MB PSS")
            }
        }
    }

    @Test
    fun theMicrophoneRecordsAndTheRecordingPlaysBack() {
        instrumentation.uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.RECORD_AUDIO)
        val speech = app.graph.speech
        runBlocking {
            val capture = speech.recorder.record(2)
            assertTrue("$capture", capture is Capture.Done)
            val done = capture as Capture.Done
            line("recorded ${done.pcm.durationMs} ms, check ${done.check.problem}, interrupted ${done.interrupted}")
            assertTrue("${done.pcm.durationMs}", done.pcm.durationMs in 1_500..2_100)
            val started = SystemClock.elapsedRealtime()
            speech.play(done.pcm)
            line("played it back in ${since(started)} ms")
        }
    }

    @org.junit.After
    fun save() {
        File(app.filesDir, "speech-device-report.txt").appendText(report.toString())
    }

    private fun since(start: Long) = SystemClock.elapsedRealtime() - start

    private fun pss(): Long = Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }.totalPss / 1024L

    private companion object {
        const val THREADS = 4
        const val SENTENCE = "Her manager or the 3 others may pay \$45, so she can't afford to mitigate the delay."
    }
}
