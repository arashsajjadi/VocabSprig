package com.arashsajjadi.vocabsprig.ui

import android.os.Looper
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.ui.sources.CollectionScreen
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A word of one's own is held to the rules a pasted list is held to, and says so instead of crashing. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp")
class AddWordDialogTest {
    @get:Rule
    val compose = createComposeRule()

    /** A text field in a dialog never lets the test clock go idle here, so frames are driven by hand. */
    private fun settle() = repeat(60) {
        shadowOf(Looper.getMainLooper()).idle()
        compose.mainClock.advanceTimeByFrame()
    }

    @Test
    fun aWordWithoutLettersIsRefusedWithAReason() {
        val graph = ApplicationProvider.getApplicationContext<VocabSprigApp>().graph
        val list = runBlocking { graph.sources.createCollection("Mine") }
        compose.setContent { VocabSprigTheme(ThemeMode.LIGHT) { CollectionScreen(graph, list, {}, {}, {}, {}) } }
        compose.waitUntil("the list", 30_000) { compose.onAllNodes(hasText("Add a word")).fetchSemanticsNodes().isNotEmpty() }
        compose.mainClock.autoAdvance = false
        compose.onNode(hasText("Add a word") and hasClickAction()).performClick()
        settle()
        compose.onNode(hasSetTextAction()).performTextInput("2024")
        settle()
        compose.onNode(hasText("This word has no letters.")).assertExists()
        compose.onNode(hasText("Add as my own word") and hasClickAction()).assertIsNotEnabled()
    }
}
