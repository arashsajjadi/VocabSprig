package com.arashsajjadi.vocabsprig.ui

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.window.layout.FoldingFeature
import androidx.window.testing.layout.TestWindowLayoutInfo
import androidx.window.testing.layout.WindowLayoutInfoPublisherRule
import androidx.work.testing.WorkManagerTestInitHelper
import com.arashsajjadi.vocabsprig.MainActivity
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.data.Settings
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import androidx.window.testing.layout.FoldingFeature as testFold

/**
 * Section 10.2 on an unfolded foldable: half open, no text or control sits on the fold, the question being
 * answered and what was typed stay, and dialogs open on one side.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w673dp-h841dp-420dpi")
class FoldingPostureTest {
    @get:Rule(order = 0)
    val posture = WindowLayoutInfoPublisherRule()

    @get:Rule(order = 1)
    val rule = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<VocabSprigApp>()
    private var activity: MainActivity? = null
    private var fold: Rect? = null

    @Before
    fun firstRun() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        runBlocking { app.graph.settings.update { Settings() } }
    }

    private fun exists(matcher: SemanticsMatcher) = rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private fun click(text: String) {
        rule.waitUntil("“$text” is shown", TIMEOUT_MS) { exists(hasText(text)) }
        val node = rule.onAllNodes(hasText(text) and hasClickAction()).onFirst()
        runCatching { node.performScrollTo() }
        node.performClick()
        rule.waitForIdle()
    }

    private fun screenText(): List<String> = rule.onAllNodes(SemanticsMatcher("text") { SemanticsProperties.Text in it.config })
        .fetchSemanticsNodes().flatMap { node -> node.config[SemanticsProperties.Text].map { it.text } }

    /** Half opens the device with the fold down the middle or across it, or lays it flat for null. */
    private fun fold(orientation: FoldingFeature.Orientation?) {
        val features = orientation?.let {
            val feature = testFold(activity = activity!!, size = FOLD_PX, state = FoldingFeature.State.HALF_OPENED, orientation = it)
            fold = feature.bounds.let { b -> Rect(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat()) }
            listOf(feature)
        }.orEmpty()
        if (orientation == null) fold = null
        posture.overrideWindowLayoutInfo(TestWindowLayoutInfo(features))
        rule.waitForIdle()
    }

    /** No shown text or control overlaps the fold. */
    private fun assertClear(screen: String) {
        val fold = checkNotNull(fold)
        val content = SemanticsMatcher("text or control") {
            SemanticsProperties.Text in it.config || SemanticsProperties.EditableText in it.config || SemanticsActions.OnClick in it.config
        }
        val shown = rule.onAllNodes(content, useUnmergedTree = true).fetchSemanticsNodes().filterNot { it.boundsInWindow.isEmpty }
        assertTrue("$screen shows nothing", shown.isNotEmpty())
        val across = shown.filter { it.boundsInWindow.overlaps(fold) }.map { "${label(it)} at ${it.boundsInWindow}" }
        assertEquals("$screen across the fold at $fold", emptyList<String>(), across)
    }

    private fun label(node: SemanticsNode): String =
        node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.joinToString { it.text }.ifEmpty { "a control" }

    private fun itemPosition(): String = rule.onAllNodes(hasContentDescription("Item ", substring = true))
        .fetchSemanticsNodes().single().config[SemanticsProperties.ContentDescription].single()

    private fun bothWays(screen: String) {
        listOf(FoldingFeature.Orientation.VERTICAL, FoldingFeature.Orientation.HORIZONTAL).forEach {
            fold(it)
            assertClear("$screen, fold $it")
        }
        fold(null)
    }

    @Test
    fun aHalfOpenFoldIsKeptClearAndNothingIsLost() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity = it }
            click("Get started")
            rule.waitUntil("the goals", TIMEOUT_MS) { exists(hasText("IELTS Academic")) }
            bothWays("goals")
            click("IELTS Academic")
            click("Continue")
            click("Save plan")
            click("Set up later")
            rule.awaitPhoneCheck(TIMEOUT_MS)
            click("Continue")
            rule.waitUntil("today", TIMEOUT_MS) { exists(hasText("Start the first lesson")) }
            bothWays("today")
            click("Start the first lesson")
            rule.waitUntil("the lesson", TIMEOUT_MS) { exists(hasText("Start lesson")) || exists(hasText("I don't know")) }
            if (exists(hasText("Start lesson") and hasClickAction())) click("Start lesson")
            walkToTypedQuestion()
            rule.onAllNodes(hasSetTextAction()).onFirst().performTextInput(ANSWER)
            rule.waitForIdle()
            val position = itemPosition()

            for (orientation in listOf(FoldingFeature.Orientation.VERTICAL, FoldingFeature.Orientation.HORIZONTAL, null)) {
                fold(orientation)
                val screen = "typed question, fold $orientation"
                assertTrue("$screen lost the answer", exists(hasSetTextAction() and hasText(ANSWER)))
                assertEquals("$screen changed item", position, itemPosition())
                if (orientation != null) assertClear(screen)
            }

            fold(FoldingFeature.Orientation.VERTICAL)
            checkNotNull(activity).onBackPressedDispatcher.onBackPressed()
            rule.waitForIdle()
            val dialog = checkNotNull(ShadowDialog.getLatestDialog()?.window)
            val screenWidth = checkNotNull(activity).window.decorView.width
            val left = screenWidth / 2 + dialog.attributes.x - dialog.decorView.width / 2
            val right = left + dialog.decorView.width
            assertTrue("dialog from $left to $right crosses the fold at $fold", right <= fold!!.left || left >= fold!!.right)
        }
    }

    /** Taps through the lesson until a question or task with a text field is on screen. */
    private fun walkToTypedQuestion() {
        val onward = listOf("Continue", "Show the meaning", "Practise", "I don't know", "Done", "Skip")
        repeat(MAX_STEPS) {
            rule.waitUntil("a step", TIMEOUT_MS) { onward.any { exists(hasText(it) and hasClickAction() and isEnabled()) } }
            if (exists(hasSetTextAction() and isEnabled()) && exists(hasText("I don't know"))) return
            val button = onward.first { exists(hasText(it) and hasClickAction() and isEnabled()) }
            val before = screenText()
            click(button)
            rule.waitUntil("the next step after “$button”", TIMEOUT_MS) { screenText() != before }
        }
        error("no typed question in $MAX_STEPS steps")
    }

    private companion object {
        const val TIMEOUT_MS = 30_000L
        const val MAX_STEPS = 150
        const val FOLD_PX = 48
        const val ANSWER = "resilient"
    }
}
