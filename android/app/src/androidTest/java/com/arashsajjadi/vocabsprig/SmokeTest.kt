package com.arashsajjadi.vocabsprig

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The whole app on a device or emulator: first-run setup, a lesson answered and paused, a word looked up,
 * and the progress report, against the packaged catalogue and a real database. It needs a fresh install, because
 * it leaves a lesson paused; `connectedAndroidTest` uninstalls the app afterwards.
 */
@RunWith(AndroidJUnit4::class)
class SmokeTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private fun exists(matcher: SemanticsMatcher) = rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private fun await(text: String) = rule.waitUntil("“$text” is shown", TIMEOUT_MS) { exists(hasText(text)) }

    /** Waits for the next screen to show one of these, and returns the first one it shows. */
    private fun awaitAny(texts: List<String>): String {
        val usable = { text: String -> exists(hasText(text) and hasClickAction() and isEnabled()) }
        rule.waitUntil("one of $texts is shown", TIMEOUT_MS) { texts.any(usable) }
        return texts.first(usable)
    }

    /** Clicks a control with this text, scrolling to it when it sits in a scrolling screen. */
    private fun click(text: String) {
        await(text)
        val node = rule.onAllNodes(hasText(text) and hasClickAction()).onFirst()
        runCatching { node.performScrollTo() } // Bars and dialogs do not scroll.
        node.performClick()
    }

    @Test
    fun setUpStudyLookUpAndReviewProgress() {
        rule.waitUntil("setup or Today is shown", TIMEOUT_MS) {
            exists(hasText("Get started")) || exists(hasText("Progress") and hasClickAction())
        }
        if (exists(hasText("Get started"))) {
            click("Get started")
            click("IELTS Academic")
            click("Continue")
            click("Save plan")
            click("Set up later")
            click("Continue")
        }

        click(awaitAny(START))
        // The first lesson shows its plan before it starts.
        if (awaitAny(listOf("Start lesson") + ADVANCE) == "Start lesson") click("Start lesson")

        repeat(STEPS) { click(awaitAny(ADVANCE)) }
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        click("Pause")

        click("Library")
        await("Search words and meanings")
        rule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("vacancy")
        rule.onAllNodes(hasSetTextAction()).onFirst().performImeAction() // Closes the keyboard.
        val result = hasText("vacancy", substring = true) and hasClickAction() and !hasSetTextAction()
        rule.waitUntil("search finds vacancy", TIMEOUT_MS) {
            runCatching { rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(result) }.isSuccess
        }
        rule.onAllNodes(result).onFirst().performClick()
        await("Practise this word")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }

        click("Progress")
        await("Retained words")
    }

    private companion object {
        const val TIMEOUT_MS = 30_000L
        const val STEPS = 8
        val START = listOf("Start the first lesson", "Continue learning", "Start lesson")
        val ADVANCE = listOf("Continue", "I don't know", "Show the meaning", "I already know this", "Skip")
    }
}
