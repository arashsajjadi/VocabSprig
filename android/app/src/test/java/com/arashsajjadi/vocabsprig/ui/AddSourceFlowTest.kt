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
import com.arashsajjadi.vocabsprig.data.sources.ImportStaging
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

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

    private fun onboarded() = runBlocking { app.graph.settings.update { it.copy(onboarded = true) } }

    private val fixtures = File("../../dataset-builder/tests/fixtures/lexpack/valid")

    @Test
    fun aPastedListIsPreviewedConfirmedAndItsNewWordChecked() {
        onboarded()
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
            rule.waitForIdle()
            rule.runOnUiThread { it.onActivity { activity -> activity.onBackPressedDispatcher.onBackPressed() } }
            await("Discard your changes?")
            click("Keep editing")
            click("I checked this meaning")
            click("Save")
            await("2 words")

            // Deleting the entry again takes it out of the list.
            rule.onNode(hasText("Edit")).performScrollTo().performClick()
            await("Delete this entry")
            rule.onNodeWithText("Delete this entry").performScrollTo().performClick()
            click("Delete")
            await("1 word")
        }
    }

    @Test
    fun aStagedPackageIsReviewedInstalledAndOpened() {
        onboarded()
        // The system file picker cannot run here, so the chosen package is staged as it would be after picking.
        File(fixtures, "garden.lexpack").inputStream().use {
            app.graph.importStaging.begin(ImportStaging.Session(ImportStaging.Kind.PACKAGE, "garden.lexpack"), it, 1L shl 22)
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            click("Library")
            click("Add a learning source")
            click("Resume")
            await("Sources and licences")
            click("Adaptive order")
            click("Install")
            await("Done")
            click("Done")
            click("My sources")
            // The list and its package share a title; the list row says where it came from.
            val list = hasText("from a package", substring = true)
            rule.waitUntil("the package list is shown", TIMEOUT_MS) { rule.onAllNodes(list).fetchSemanticsNodes().isNotEmpty() }
            rule.onNode(list).performClick()
            await("Start lesson")
            assertEquals(false, runBlocking { app.graph.sources.collections().single().originalOrder })
            click("trellis (noun)")
            await("Your progress")
        }
    }

    @Test
    fun aReviewCanBeCancelledWithNothingAdded() {
        onboarded()
        ActivityScenario.launch(MainActivity::class.java).use {
            click("Library")
            click("Add a learning source")
            click("Paste a list")
            rule.onNodeWithText("Paste your list").performTextInput("mitigate\n")
            click("Preview")
            click("Cancel")
            await("Add a word list")
            rule.runOnUiThread { it.onActivity { activity -> activity.onBackPressedDispatcher.onBackPressed() } }
            click("My sources")
            await("You have not added anything yet. The built-in curriculum is always here.")
        }
    }

    @Test
    fun cancellingAReviewWithChoicesInItAsksFirst() {
        onboarded()
        ActivityScenario.launch(MainActivity::class.java).use {
            click("Library")
            click("Add a learning source")
            click("Paste a list")
            rule.onNodeWithText("Paste your list").performTextInput("address\n")
            click("Preview")
            await("Leave out")
            rule.onNodeWithText("Leave out").performScrollTo().performClick()
            click("Cancel")
            await("Discard this list?")
            click("Keep reviewing")
            await("Choose a meaning (1)")
            click("Cancel")
            click("Discard")
            await("Add a word list")
        }
    }

    @Test
    fun aReferenceWordWithPunctuationInItsIdOpensFromSearch() {
        onboarded()
        runBlocking {
            val file = File(fixtures, "reference.lexpack")
            app.graph.sources.install(file, app.graph.sources.inspect(file))
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            click("Library")
            rule.onNodeWithText("Search words and meanings").performTextInput("o'clock")
            val row = hasText("o'clock  (", substring = true)
            rule.waitUntil("the reference word is found", TIMEOUT_MS) { rule.onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
            rule.onNode(row).performClick()
            await("Your progress")
            await("according to the clock")
        }
    }

    private companion object {
        const val TIMEOUT_MS = 20_000L
    }
}
