package com.arashsajjadi.vocabsprig.ui

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.MainActivity
import com.arashsajjadi.vocabsprig.VocabSprigApp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The add-a-source flow through the real screens: paste, preview, confirm, then edit an own entry. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp")
class AddSourceFlowTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<VocabSprigApp>()

    private fun await(text: String) {
        rule.waitUntil("“$text” is shown", TIMEOUT_MS) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun click(text: String) {
        await(text)
        rule.onNodeWithText(text).performClick()
    }

    @Test
    fun aPastedListIsPreviewedConfirmedAndItsNewWordChecked() {
        runBlocking { app.graph.settings.update { it.copy(onboarded = true) } }
        ActivityScenario.launch(MainActivity::class.java).use {
            click("Library")
            click("Add a learning source")
            click("Paste a list")
            rule.onNodeWithText("Paste your list").performTextInput("mitigate\naddress\nquorvex\t\n")
            click("Preview")

            await("Choose a meaning (1)")
            await("New to the app (1)")
            assertEquals(0, runBlocking { app.graph.learnerDatabase.dao().eventCount() })
            click("Add 2 words")

            await("Done")
            click("Open the list")
            await("Start lesson")
            await("2 words, 1 ready for lessons")
            await("To decide (1)")

            // The new word is edited, checked and becomes practisable.
            rule.onNode(hasText("Edit")).performScrollTo().performClick()
            await("I checked this meaning")
            rule.onNodeWithText("Meaning").performTextInput("a made-up tool for a test")
            click("I checked this meaning")
            click("Save")
            await("2 words")
        }
    }

    private companion object {
        const val TIMEOUT_MS = 20_000L
    }
}
