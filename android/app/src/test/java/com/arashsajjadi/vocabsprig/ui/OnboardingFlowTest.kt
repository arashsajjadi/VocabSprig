package com.arashsajjadi.vocabsprig.ui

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
import com.arashsajjadi.vocabsprig.data.Settings
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** First run through the real screens: search for a goal, set the plan, reach Today. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp")
class OnboardingFlowTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<VocabSprigApp>()

    /** The settings store lives as long as the test JVM, so an earlier test may have finished onboarding. */
    @Before
    fun firstRun() {
        runBlocking { app.graph.settings.update { Settings() } }
    }

    private fun shown(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun await(text: String) = rule.waitUntil("“$text” is shown", TIMEOUT_MS) { shown(text) }

    private fun click(text: String) {
        await(text)
        rule.onNodeWithText(text).performClick()
    }

    @Test
    fun aSearchedGoalWithAVarietyAndNameLeadsToTheFirstLesson() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            click("Get started")
            await("Search goals")
            rule.onNodeWithText("Search goals").performTextInput("ielts academic")
            rule.waitForIdle()
            assertEquals(false, shown("CELPIP General"))
            click("IELTS Academic")

            // The list folds away and the preferences follow.
            click("British")
            assertEquals(false, shown("Search goals"))
            rule.onNodeWithText("What should we call you? (optional)").performTextInput("Ada")
            click("Continue")

            await("Save plan")
            rule.onNodeWithText("Save plan").performScrollTo().performClick()

            // The first lesson is one tap away, with the level check as the other choice.
            await("Your first lesson")
            await("Start learning")
            await("Find my starting point")
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            await("Hello, Ada")
            await("IELTS Academic · day 1 of 60")
            val goal = runBlocking { app.graph.store.activeGoal()!! }
            assertEquals("ielts-academic", goal.profileId)
            assertEquals("en-GB", goal.dialect)
        }
    }

    private companion object {
        const val TIMEOUT_MS = 20_000L
    }
}
