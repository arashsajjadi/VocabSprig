package com.arashsajjadi.vocabsprig.ui

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.arashsajjadi.vocabsprig.MainActivity
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.data.Settings
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The main journey at the sizes and font scales of section 17.1. Fails on controls that overlap or are
 * smaller than 48 dp, clipped or ellipsised text, words broken across lines, and content wider than the screen. With the environment
 * variable LAYOUT_SCREENSHOTS set, writes every screen to build/reports/layout for review.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LayoutCoverageTest(private val name: String, private val qualifiers: String, private val fontScale: Float) {
    @get:Rule
    val rule = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<VocabSprigApp>()
    private val problems = mutableListOf<String>()
    private var shot = 0
    private var activity: MainActivity? = null

    @Before
    fun firstRun() {
        RuntimeEnvironment.setQualifiers(qualifiers)
        RuntimeEnvironment.setFontScale(fontScale)
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        runBlocking { app.graph.settings.update { Settings() } }
    }

    private fun exists(matcher: SemanticsMatcher) = rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private fun await(text: String) = rule.waitUntil("“$text” is shown", TIMEOUT_MS) { exists(hasText(text)) }

    private fun click(text: String) {
        await(text)
        val node = rule.onAllNodes(hasText(text) and hasClickAction()).onFirst()
        runCatching { node.performScrollTo() }
        node.performClick()
        rule.waitForIdle()
    }

    private fun back() {
        checkNotNull(activity).onBackPressedDispatcher.onBackPressed()
        rule.waitForIdle()
    }

    @Test
    fun theMainJourneyFits() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity = it }
            await("Get started")
            check("welcome")
            click("Get started")
            await("Search goals")
            check("goals")
            click("IELTS Academic")
            await("Continue")
            check("goal chosen")
            click("Continue")
            await("Save plan")
            check("plan")
            click("Save plan")
            await("Set up later")
            check("routine")
            click("Set up later")
            rule.awaitPhoneCheck(TIMEOUT_MS)
            check("this phone")
            click("Continue")

            await("Start the first lesson")
            check("today")
            click("Start the first lesson")
            rule.waitUntil("the lesson", TIMEOUT_MS) { exists(hasText("Start lesson")) || exists(hasText("Practise")) }
            if (exists(hasText("Start lesson") and hasClickAction())) {
                check("first lesson")
                click("Start lesson")
            }
            // The lesson opens on a card; the first questions follow the first cards.
            rule.waitUntil("a card", TIMEOUT_MS) { exists(hasText("Practise")) }
            check("card")
            repeat(3) {
                if (!exists(hasText("I don't know"))) {
                    val shown = screenText()
                    click("Practise")
                    rule.waitUntil("the next card or question", TIMEOUT_MS) { screenText() != shown }
                }
            }
            rule.waitUntil("a question", TIMEOUT_MS) { exists(hasText("I don't know")) }
            check("question")
            click("I don't know")
            await("Continue")
            check("feedback")
            back()
            await("Stop for today?")
            check("stop dialog")
            click("Keep going")
            finishLesson()

            await("Library")
            click("Library")
            await("Search words and meanings")
            rule.waitUntil("the words are loaded", TIMEOUT_MS) { !exists(hasText("Loading your words…")) }
            check("library")
            rule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("vacancy")
            rule.onAllNodes(hasSetTextAction()).onFirst().performImeAction()
            val result = hasText("vacancy", substring = true) and hasClickAction() and !hasSetTextAction()
            rule.waitUntil("search finds vacancy", TIMEOUT_MS) {
                runCatching { rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(result) }.isSuccess
            }
            check("search results")
            rule.onAllNodes(result).onFirst().performClick()
            await("Practise this word")
            check("word")
            open("Pronunciation practice", title = "Pronunciation practice")
            // Wide windows show the word beside the list, so there is nothing to go back from.
            if (!exists(hasText("Goals"))) back()
            await("Goals")
            click("Goals")
            click("CELPIP General")
            rule.waitUntil("the goal's source is listed", TIMEOUT_MS) {
                val link = hasText("CELPIP score comparison chart")
                runCatching { rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(link) }.isSuccess
            }
            check("goal profile")

            click("Learn")
            await("Adaptive assessment")
            check("learn")
            open("Use a word in a sentence", title = "Sentence practice")
            open("Adaptive assessment", title = "Level check")

            click("Progress")
            await("Retained words")
            check("progress")
            // Wide windows show the details beside the summary instead.
            if (exists(hasText("Details") and hasClickAction())) open("Details", title = "Details")
            open("Habits and milestones", title = "Habits and milestones")
            click("Today")
            rule.waitUntil("the settings button", TIMEOUT_MS) { exists(hasContentDescription("Settings")) }
            rule.onAllNodes(hasContentDescription("Settings") and hasClickAction()).onFirst().performClick()
            await("About VocabSprig")
            check("settings")
            for ((row, title) in SETTINGS_PAGES) open(row, title)
        }
        assertTrue("$name:\n" + problems.joinToString("\n"), problems.isEmpty())
    }

    /** Goes on through the lesson, checking every step: study cards, every kind of question, tasks and the summary. */
    private fun finishLesson() {
        val buttons = listOf("Finish session", "Continue", "Practise", "I don't know", "Done", "Skip")
            .map { it to (hasText(it) and hasClickAction() and isEnabled()) }
        repeat(MAX_STEPS) { step ->
            rule.waitUntil("the next step of the lesson", TIMEOUT_MS) { buttons.any { exists(it.second) } }
            val label = buttons.first { exists(it.second) }.first
            check("lesson ${step + 1} $label")
            val before = screenText()
            click(label)
            if (label == "Finish session") return
            // The next step arrives after a database write, so the old buttons linger for a moment.
            rule.waitUntil("the lesson moves on after “$label”", TIMEOUT_MS) { screenText() != before }
        }
        problems += "the lesson did not finish"
    }

    private fun screenText(): String =
        rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .joinToString("|") { node -> node.config[SemanticsProperties.Text].joinToString { it.text } }

    /** Opens a screen from a row or button, checks it, and comes back. */
    private fun open(row: String, title: String) {
        val button = hasText(row) and hasClickAction()
        click(row)
        rule.waitUntil("“$title” opens", TIMEOUT_MS) { exists(hasText(title)) && !exists(button) }
        check(title.lowercase())
        back()
        rule.waitUntil("“$row” is back", TIMEOUT_MS) { exists(button) }
    }

    private fun check(screen: String) {
        // A screen still loading would be checked empty.
        rule.waitUntil("“$screen” has loaded", TIMEOUT_MS) { !exists(SPINNER) }
        rule.waitForIdle()
        val density = app.resources.displayMetrics.density
        val minimum = 48 * density - 1
        val roots = rule.onAllNodes(isRoot()).fetchSemanticsNodes()
        val width = roots.maxOf { it.size.width }
        fun report(problem: String) {
            problems += "$screen: $problem"
        }

        // Controls: named for screen readers, large enough and not on top of each other. Ones partly
        // scrolled away are skipped.
        val controls = rule.onAllNodes(hasClickAction()).fetchSemanticsNodes().filter { it.fullyShown() }
        controls.forEach { node ->
            if (SemanticsProperties.Text !in node.config && SemanticsProperties.ContentDescription !in node.config) {
                report("control without a spoken name at ${node.boundsInRoot}")
            }
            val touch = node.touchBoundsInRoot
            if (touch.width < minimum || touch.height < minimum) {
                report("small control ${node.label()} ${(touch.width / density).toInt()}×${(touch.height / density).toInt()} dp")
            }
        }
        controls.forEachIndexed { index, first ->
            controls.drop(index + 1).forEach { second ->
                if (!first.isAncestorOf(second) && !second.isAncestorOf(first) && first.root == second.root) {
                    val overlap = first.boundsInRoot.intersect(second.boundsInRoot)
                    if (overlap.width > 1 && overlap.height > 1) report("${first.label()} overlaps ${second.label()}")
                }
            }
        }

        // Text: nothing cut off, and nothing wider than the screen outside a sideways-scrolling row.
        val texts = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .filterNot { it.isInside(SemanticsActions.SetText) }
        texts.forEach { node ->
            val results = mutableListOf<TextLayoutResult>()
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
            val result = results.firstOrNull() ?: return@forEach
            // The layout is measured at the widest it may be, so compare each line with the node, not the paragraph.
            // Text laid out without a width limit can't be cut sideways; past-the-edge is checked below.
            val bounded = result.layoutInput.constraints.hasBoundedWidth
            val cut = result.size.height < result.multiParagraph.height - 1 || bounded &&
                (0 until result.lineCount).any { result.getLineRight(it) - result.getLineLeft(it) > node.size.width + 1 }
            val truncated = result.multiParagraph.didExceedMaxLines ||
                (0 until result.lineCount).any { result.isLineEllipsized(it) }
            // A two-line preview in a row that opens the full text may stop short.
            val preview = result.layoutInput.maxLines >= 2 && node.isInside(SemanticsActions.OnClick)
            if (cut || (truncated && !preview)) report("clipped text “${result.layoutInput.text.text.take(60)}”")
            val text = result.layoutInput.text.text
            val broken = (0 until result.lineCount - 1).map { result.getLineEnd(it) }.any { end ->
                end in 1 until text.length && text[end - 1].isLetter() && text[end].isLetter() && !inAddress(text, end)
            }
            if (broken) report("word broken across lines in “${text.take(60)}”")
            val right = node.positionInRoot.x + node.size.width
            if (right > width + 1 && !node.scrollsSideways()) report("text past the edge “${result.layoutInput.text.text.take(60)}”")
        }

        if (System.getenv("LAYOUT_SCREENSHOTS") != null) {
            val folder = File("build/reports/layout/$name").apply { mkdirs() }
            val image = rule.onAllNodes(isRoot()).let { it[roots.lastIndex] }.captureToImage().asAndroidBitmap()
            File(folder, "%02d-%s.png".format(++shot, screen.replace(' ', '-'))).outputStream()
                .use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    /** A web address or a file name has no words to keep whole; a long one has to wrap somewhere. */
    private fun inAddress(text: String, at: Int): Boolean {
        val start = text.lastIndexOfAny(charArrayOf(' ', '\n'), at - 1) + 1
        val end = text.indexOfAny(charArrayOf(' ', '\n'), at).takeIf { it >= 0 } ?: text.length
        return FILE_OR_ADDRESS.containsMatchIn(text.substring(start, end))
    }

    private fun SemanticsNode.fullyShown(): Boolean {
        val bounds: Rect = boundsInRoot
        return bounds.width >= size.width - 1 && bounds.height >= size.height - 1 && size.width > 0 && size.height > 0
    }

    private fun SemanticsNode.label(): String {
        val text = config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }
        val description = config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ")
        return "“${(text ?: description ?: "?").take(40)}”"
    }

    private fun SemanticsNode.isAncestorOf(other: SemanticsNode): Boolean =
        generateSequence(other.parent) { it.parent }.any { it.id == id }

    private fun SemanticsNode.isInside(key: androidx.compose.ui.semantics.SemanticsPropertyKey<*>): Boolean =
        generateSequence(this) { it.parent }.any { key in it.config }

    private fun SemanticsNode.scrollsSideways(): Boolean =
        generateSequence(this) { it.parent }.any { SemanticsProperties.HorizontalScrollAxisRange in it.config }

    companion object {
        private const val TIMEOUT_MS = 30_000L
        private const val MAX_STEPS = 150
        private val FILE_OR_ADDRESS = Regex("://|\\.(tar\\.bz2|onnx|litertlm)\\b")

        private val SPINNER = SemanticsMatcher.expectValue(
            SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo.Indeterminate,
        )
        private val SETTINGS_PAGES = listOf(
            "Goal and plan" to "Goal",
            "Devices and sync" to "Devices and sync",
            "Backup and erase" to "Backup and erase",
            "Voices and speech" to "Voices and speech",
            "Checker model" to "Sentence checker",
            "About VocabSprig" to "About",
            "Third-party notices" to "Third-party notices",
        )

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun configurations(): List<Array<Any>> = listOf(
            arrayOf("320x480", "w320dp-h480dp-port-mdpi", 1.0f),
            arrayOf("360x640-font200", "w360dp-h640dp-port-xhdpi", 2.0f),
            arrayOf("390x844", "w390dp-h844dp-port-xxhdpi", 1.0f),
            arrayOf("411x420-split-screen", "w411dp-h420dp-port-xxhdpi", 1.0f),
            arrayOf("412x915-font150", "w412dp-h915dp-port-xxhdpi", 1.5f),
            arrayOf("412x915-dark", "w412dp-h915dp-port-night-xxhdpi", 1.0f),
            arrayOf("600x960", "w600dp-h960dp-port-xhdpi", 1.0f),
            arrayOf("840x1200", "w840dp-h1200dp-port-xhdpi", 1.0f),
            arrayOf("844x390-landscape", "w844dp-h390dp-land-xxhdpi", 1.0f),
            arrayOf("1280x800-landscape-font150", "w1280dp-h800dp-land-mdpi", 1.5f),
        )
    }
}
