package com.arashsajjadi.vocabsprig.ui

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.AppClock
import com.arashsajjadi.vocabsprig.data.Settings
import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.data.learner.AnswerInput
import com.arashsajjadi.vocabsprig.learning.AnswerResult
import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.Purpose
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.reports.ReportChoice
import com.arashsajjadi.vocabsprig.reports.ReportRange
import com.arashsajjadi.vocabsprig.reports.ReportText
import com.arashsajjadi.vocabsprig.reports.TrendPoint
import com.arashsajjadi.vocabsprig.session.SessionRequest
import com.arashsajjadi.vocabsprig.ui.progress.MotivationScreen
import com.arashsajjadi.vocabsprig.ui.progress.ProgressActions
import com.arashsajjadi.vocabsprig.ui.progress.ProgressScreen
import com.arashsajjadi.vocabsprig.ui.progress.ReportDetailsScreen
import com.arashsajjadi.vocabsprig.ui.progress.TrendChart
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** U20 and U21 on a phone-sized screen, against the packaged catalogue. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-xhdpi")
class ProgressScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val zone = ZoneId.of("America/Regina")

    private class Calendar(private val zoneId: ZoneId) : AppClock {
        var now = 0L
        fun at(day: Int) {
            now = LocalDateTime.of(2027, 3, 1, 9, 0).plusDays((day - 1).toLong()).atZone(zoneId).toInstant().toEpochMilli()
        }
        override fun nowMs(): Long = now
        override fun zone(): ZoneId = zoneId
    }

    private val calendar = Calendar(zone).apply { at(1) }
    private val graph = AppGraph(ApplicationProvider.getApplicationContext<Application>(), calendar)
    private var request: SessionRequest? = null
    private var message: String? = null
    private val actions = ProgressActions(
        practise = { request = it },
        resume = {},
        setGoal = {},
        findStartingPoint = {},
        message = { message = it },
    )
    private var token = 0

    /** The settings file outlives a single test in the same process. */
    @Before
    fun defaults() = runBlocking { graph.settings.update { Settings() } }

    private suspend fun answer(sense: String, correct: Boolean, purpose: Purpose) {
        token++
        graph.store.recordAnswer(
            AnswerInput(
                senseId = sense, senseRevision = 1, questionId = "q$token", questionRevision = 1, exercise = "E03",
                channel = Channel.PRODUCTIVE, skill = null, purpose = purpose,
                result = if (correct) AnswerResult.CORRECT else AnswerResult.INCORRECT, hintUsed = false,
                attemptIndex = 1, independent = true, activeMs = 4_000, stemId = "stem$token", responseMode = "typed",
                attemptToken = "t$token",
            ),
        )
    }

    /** Three environment words taught on day 1 and due again by day 20. */
    private fun teachThenWait(): List<String> = runBlocking {
        graph.store.setGoal(
            GoalSpec("g", 0, "celpip-general", GoalMetric.RETAINED, 1200, 30, 127, StudyDay.of(calendar.now, zone)),
        )
        val words = graph.content.database().dao().allSenseTopics()
            .filter { it.isPrimary && it.topicId == "environment" }.map { it.senseId }.sorted().take(3)
        words.forEach { answer(it, false, Purpose.DIAGNOSTIC) }
        words.forEach { graph.store.introduce(it, 1) }
        words.forEach { answer(it, true, Purpose.LEARNING) }
        calendar.at(20)
        words
    }

    private fun progress() {
        compose.setContent {
            VocabSprigTheme(ThemeMode.LIGHT) { ProgressScreen(graph, actions, onDetails = { _, _ -> }, onMotivation = {}) }
        }
    }

    private fun await(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun theActionReviewsExactlyTheDueWords() {
        val words = teachThenWait()
        progress()
        await("3 reviews due")
        compose.onNodeWithText("0 of 1,200 retained · no change since you started on 1 Mar").assertIsDisplayed()
        compose.onNodeWithText("Remembered after a week: nothing checked that long afterwards yet").assertIsDisplayed()
        compose.onNodeWithText("Practise those 3").performClick()
        compose.waitUntil(10_000) { request != null }
        assertEquals(words.toSet(), request!!.senses)
        assertEquals(true, request!!.reviewOnly)
    }

    @Test
    fun beforeAnythingIsLearnedThereIsOneInvitation() {
        runBlocking {
            graph.store.setGoal(
                GoalSpec("g", 0, "celpip-general", GoalMetric.RETAINED, 1200, 30, 127, StudyDay.of(calendar.now, zone)),
            )
        }
        progress()
        await("Your progress starts with your first answers")
        assertEquals(0, compose.onAllNodesWithText("Retained words").fetchSemanticsNodes().size)
        compose.onNodeWithText("Start a lesson").performClick()
        compose.waitUntil(10_000) { request != null }
    }

    @Test
    fun aChangedQueueRefreshesTheCountInsteadOfStarting() {
        val words = teachThenWait()
        progress()
        await("Practise those 3")
        runBlocking { answer(words.first(), true, Purpose.SCHEDULED_REVIEW) }
        compose.onNodeWithText("Practise those 3").performClick()
        await("Practise those 2")
        assertNull(request)
        assertEquals("Your reviews changed, so the screen is updated.", message)
    }

    @Test
    fun filtersAndPeriodsOpenWithoutLosingTheSummary() {
        teachThenWait()
        progress()
        await("3 reviews due")
        compose.onNodeWithContentDescription("Period: 30 days").performClick()
        compose.onNodeWithText("Custom dates…").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Filters").performClick()
        compose.onNodeWithText("All topics").performClick()
        compose.onNodeWithText("Housing").performScrollTo().performClick()
        compose.onNodeWithText("Done").performClick()
        await("Filters (1)")
        // Nothing was taught in housing, so there is nothing to diagnose there.
        // The way forward is a lesson, never a check that would move where new words start.
        await("Start a lesson")
    }

    @Test
    fun theVocabularyProfileShowsEvidenceWithoutAnyLevelOrExamScore() {
        teachThenWait()
        compose.setContent {
            VocabSprigTheme(ThemeMode.LIGHT) { ReportDetailsScreen(graph, ReportRange.Days(30), ReportChoice(), actions) }
        }
        await("By how common the word is")
        compose.onNodeWithText("No CEFR level or exam score is estimated", substring = true).assertExists()
    }

    @Test
    fun habitsCanBeHidden() {
        teachThenWait()
        compose.setContent { VocabSprigTheme(ThemeMode.DARK) { MotivationScreen(graph, actions) } }
        await("This week")
        compose.onNodeWithText("Welcome back").assertExists()
        compose.onNodeWithText("Show habits and achievements").performScrollTo().performClick()
        await("Habits and achievements are hidden. Your learning history is unchanged.")
    }

    @Test
    fun aProfileNarrowsTheReportAndOneDayIsNotDrawnAsATrend() {
        teachThenWait()
        progress()
        await("3 reviews due")
        compose.onNodeWithText("Retained words").assertDoesNotExist()
        val profile = runBlocking { graph.content.profiles().first() }
        compose.onNodeWithContentDescription("Goal: All goals").performClick()
        compose.onNodeWithText(profile.title).performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithContentDescription("Goal: ${profile.title}").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun twoDaysAreDrawnAndCanBeReadAsATable() {
        val points = listOf(TrendPoint(20_000, 1), TrendPoint(20_001, 3))
        compose.setContent { VocabSprigTheme(ThemeMode.LIGHT) { TrendChart(points) } }
        compose.onNodeWithText(ReportText.trendSummary(points)).assertExists()
        compose.onNodeWithText("Show as table").performClick()
        compose.onNodeWithText("3 retained").assertExists()
    }

    @Test
    fun detailsBreakTheEvidenceDownByTopicSkillTimeAndGoal() {
        teachThenWait()
        compose.setContent {
            VocabSprigTheme(ThemeMode.LIGHT) { ReportDetailsScreen(graph, ReportRange.AllTime, ReportChoice(), actions) }
        }
        await("By topic")
        listOf("Delayed recall", "Study time", "By skill", "Goal outlook").forEach { compose.onNodeWithText(it).assertExists() }
        compose.onNodeWithText("New words retained per active hour").assertExists()
        compose.onNodeWithText("Environment").assertExists()
        compose.onNodeWithText("3 retained of", substring = true).assertDoesNotExist()
        compose.onNodeWithText("0 retained of 3 introduced", substring = true).assertExists()
    }

    @Test
    fun earnedMilestonesTheNextOneAndAChallengeAreShown() {
        runBlocking {
            graph.store.setGoal(
                GoalSpec("g", 0, "celpip-general", GoalMetric.RETAINED, 1200, 30, 127, StudyDay.of(calendar.now, zone)),
            )
            val primary = graph.content.database().dao().allSenseTopics().filter { it.isPrimary }
            fun words(topic: String, count: Int) = primary.filter { it.topicId == topic }.map { it.senseId }.sorted().take(count)
            val kept = words("environment", 12)
            val missed = words("housing", 6)
            (kept + missed).forEach { answer(it, false, Purpose.DIAGNOSTIC) }
            (kept + missed).forEach { graph.store.introduce(it, 1) }
            (kept + missed).forEach { answer(it, true, Purpose.LEARNING) }
            calendar.at(2)
            kept.forEach { answer(it, true, Purpose.SCHEDULED_REVIEW) }
            calendar.at(9)
            kept.forEach { answer(it, true, Purpose.SCHEDULED_REVIEW) }
            missed.forEach { answer(it, false, Purpose.SCHEDULED_REVIEW) }
            calendar.at(12)
            missed.forEach { answer(it, false, Purpose.SCHEDULED_REVIEW) }
        }
        calendar.at(16)
        compose.setContent { VocabSprigTheme(ThemeMode.LIGHT) { MotivationScreen(graph, actions) } }
        await("This week")
        compose.onNodeWithText("Milestones").assertExists()
        compose.onNodeWithText("10 words retained · New").assertExists()
        compose.onNodeWithText("Next: ", substring = true).assertExists()
        compose.onNodeWithText("This week's challenge").assertExists()
        compose.onNodeWithText("Housing: get", substring = true).assertExists()
        compose.onNodeWithText("Start a lesson on Housing").performScrollTo().performClick()
        compose.waitUntil(10_000) { request != null }
        assertEquals("housing", request!!.theme)
    }
}
