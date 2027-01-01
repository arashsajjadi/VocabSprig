package com.arashsajjadi.vocabsprig.ui

import android.app.Application
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.ui.onboarding.PlanScreen
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** U03: zero, oversized and impossible plans are explained where they are typed. */
@RunWith(RobolectricTestRunner::class)
class PlanScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val graph = AppGraph(ApplicationProvider.getApplicationContext<Application>())

    private fun exists(text: String, substring: Boolean = false) =
        compose.onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty()

    private fun field(label: String) = compose.onNode(hasSetTextAction() and hasText(label))

    private fun save() = compose.onNode(hasText("Save plan") and hasClickAction())

    @Test
    fun zeroOversizedAndImpossibleInputsAreExplainedInline() {
        compose.setContent { VocabSprigTheme(ThemeMode.LIGHT) { PlanScreen(graph, "ielts-academic", null, null, null, onSaved = {}) } }
        compose.waitUntil(60_000) { exists("Your plan") }
        save().assertIsEnabled()

        field("New words").performTextReplacement("0")
        compose.onNode(hasText("Enter a number of words from 1 to 100,000.")).assertExists()
        save().assertIsNotEnabled()

        field("New words").performTextReplacement("999999")
        compose.onNode(hasText("Enter a number of words from 1 to 100,000.")).assertExists()

        field("New words").performTextReplacement("90000")
        compose.waitUntil { exists("so a larger target cannot be reached.", substring = true) }

        field("New words").performTextReplacement("3000")
        field("Days").performTextReplacement("3")
        compose.waitUntil { exists("This does not fit", substring = true) }
        save().assertIsEnabled()

        field("Days").performTextReplacement("0")
        compose.onNode(hasText("Enter a number of days from 1 to 3,650.")).assertExists()
        save().assertIsNotEnabled()
    }
    @Test
    fun daysAwayCanBeAddedUnderMoreOptions() {
        compose.setContent { VocabSprigTheme(ThemeMode.LIGHT) { PlanScreen(graph, "ielts-academic", null, null, null, onSaved = {}) } }
        compose.waitUntil(60_000) { exists("Your plan") }
        compose.onNode(hasText("More options") and hasClickAction()).performScrollTo().performClick()
        compose.onNode(hasText("Add days away") and hasClickAction()).performScrollTo().performClick()
        compose.onNode(hasText("Set") and hasClickAction()).assertIsNotEnabled()
        compose.onNode(hasText("Cancel") and hasClickAction()).performClick()
        compose.waitForIdle()
        compose.onNode(hasText("Set")).assertDoesNotExist()
    }
}
