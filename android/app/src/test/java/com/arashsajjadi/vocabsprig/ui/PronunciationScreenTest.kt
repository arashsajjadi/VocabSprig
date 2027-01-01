package com.arashsajjadi.vocabsprig.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Looper
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.ui.speech.PronunciationScreen
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAudioRecord
import kotlin.math.PI
import kotlin.math.sin

/** U14: the word and its stress, listening, recording, comparing and each state a recording can be in. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp", shadows = [WorkingTextToSpeech::class])
class PronunciationScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val graph = ApplicationProvider.getApplicationContext<VocabSprigApp>().graph

    @Before
    fun phone() {
        addOfflineVoice()
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_MICROPHONE, true)
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
    }

    /** Sound at the microphone: [level] in bursts of a third of a second, with silence between them unless [steady]. */
    private fun microphone(level: Double, steady: Boolean = false) {
        var position = 0L
        ShadowAudioRecord.setSource(object : ShadowAudioRecord.AudioRecordSource {
            override fun readInShortArray(audioData: ShortArray, offset: Int, size: Int, isBlocking: Boolean): Int {
                Thread.sleep(25) // A microphone is read in real time; here at twice that.
                repeat(size) {
                    val loud = steady || (position / 5_000) % 2 == 0L
                    val sample = if (loud) sin(2 * PI * 220 * position / 16_000) * level else 0.0
                    audioData[offset + it] = (sample * Short.MAX_VALUE).toInt().toShort()
                    position++
                }
                return size
            }
        })
    }

    private fun shown(text: String) =
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    private fun await(text: String) = compose.waitUntil("“$text” is shown", 30_000) {
        shadowOf(Looper.getMainLooper()).idle()
        shown(text)
    }

    private fun click(text: String) {
        await(text)
        val node = compose.onNode(hasText(text) and hasClickAction())
        runCatching { node.performScrollTo() }
        node.performClick()
        compose.waitForIdle()
    }

    private fun stopAfterASecond() {
        await("0:01 of")
        click("Stop")
    }

    private fun said(text: String) = compose.waitUntil("“$text” is said", 30_000) {
        shadowOf(Looper.getMainLooper()).idle()
        spokenAloud().lastOrNull() == text
    }

    @Test
    fun aWordIsHeardSaidAndComparedAndEachProblemIsNamed() {
        val sense = runBlocking { graph.content.detail(graph.content.matches("mitigate").first().id)!!.sense }
        compose.setContent { VocabSprigTheme(ThemeMode.LIGHT) { PronunciationScreen(graph, sense.id) } }

        await(sense.definition!!)
        await("Main stress: the first of three syllables.")
        click("Listen")
        said("mitigate")
        click("Slow")
        await("Pronunciation scoring unavailable")

        microphone(level = 0.3)
        click("Tap to speak")
        stopAfterASecond()
        await("Recorded")
        click("Listen to myself")
        click("Compare")
        said("mitigate")
        app.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
        click("Listen to myself")
        await("Your media volume is off.")

        microphone(level = 0.0)
        click("Record again")
        stopAfterASecond()
        await("No sound was picked up.")
        microphone(level = 0.3, steady = true)
        click("Record again")
        stopAfterASecond()
        await("There is a lot of background noise.")
        click("Delete")
        await("Tap to speak")

        shadowOf(app.getSystemService(AudioManager::class.java))
            .setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        click("Tap to speak")
        await("The microphone couldn't be used.")

        val sentence = hasText("Sentence") and isSelectable()
        compose.onNode(sentence).performClick()
        compose.waitForIdle()
        click("Listen")
        val example = runBlocking { graph.content.detail(sense.id)!!.studyExamples.first() }
        said(example)
        assertEquals(1, compose.onAllNodes(hasText("Tap to speak")).fetchSemanticsNodes().size)
    }
}
