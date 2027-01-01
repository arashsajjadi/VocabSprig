package com.arashsajjadi.vocabsprig.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.speech.PackFile
import com.arashsajjadi.vocabsprig.speech.PackKind
import com.arashsajjadi.vocabsprig.speech.SpeechCheck
import com.arashsajjadi.vocabsprig.speech.SpeechPack
import com.arashsajjadi.vocabsprig.ui.speech.EngineDetails
import com.arashsajjadi.vocabsprig.ui.speech.EngineState
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** U24 for speech engines: what is installed, where it runs and what the last check measured. */
@RunWith(RobolectricTestRunner::class)
class EngineDetailsTest {
    @get:Rule
    val compose = createComposeRule()

    private val pack = SpeechPack(
        "voice", PackKind.VOICE, "vits", "Test voice", "", "MIT", 1,
        listOf(PackFile("voice.onnx", 1, "0123456789abcdef", "https://example.org/voice.onnx")), emptyMap(),
    )

    @Test
    fun anInstalledEngineShowsItsFilesProcessorAndLastTimes() {
        val checked = EngineState(true, SpeechCheck.EngineTime(coldMs = 900, warmMs = 240))
        compose.setContent {
            VocabSprigTheme(ThemeMode.LIGHT) {
                Column {
                    EngineDetails(pack, checked, threads = 4)
                    EngineDetails(pack.copy(name = "Other"), engine = null, threads = 4)
                    EngineDetails(pack.copy(name = "New"), EngineState(null, null), threads = 4)
                }
            }
        }

        for (text in listOf("Installed files: voice.onnx (01234567)", "Main processor, 4 threads")) {
            assertEquals(text, 3, compose.onAllNodes(hasText(text)).fetchSemanticsNodes().size)
        }
        for (text in listOf("Works", "900 ms", "240 ms", "Not the one in use", "Not checked yet")) {
            compose.onNodeWithText(text).assertExists()
        }
    }
}
