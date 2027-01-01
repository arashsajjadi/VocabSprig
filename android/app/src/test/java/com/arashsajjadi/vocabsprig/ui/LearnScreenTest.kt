package com.arashsajjadi.vocabsprig.ui

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.data.AppClock
import com.arashsajjadi.vocabsprig.data.DeviceClock
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.data.learner.AnswerInput
import com.arashsajjadi.vocabsprig.data.learner.LearnerStore
import com.arashsajjadi.vocabsprig.data.learner.SessionEntity
import com.arashsajjadi.vocabsprig.learning.AnswerResult
import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.Practice
import com.arashsajjadi.vocabsprig.learning.Purpose
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.session.SessionRequest
import com.arashsajjadi.vocabsprig.session.StartResult
import com.arashsajjadi.vocabsprig.ui.learn.LearnScreen
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

/** U09: an open session first; otherwise the lesson, review, focused practice, assessment and other ways in. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h4000dp")
class LearnScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val graph = ApplicationProvider.getApplicationContext<VocabSprigApp>().graph
    private val calls = mutableListOf<String>()
    private val practices = mutableListOf<Practice>()

    private fun show() {
        compose.setContent {
            VocabSprigTheme(ThemeMode.LIGHT) {
                LearnScreen(
                    graph,
                    onStartLesson = { collection, theme -> calls += "lesson ${collection ?: theme ?: "daily"}" },
                    onReview = { calls += "review" },
                    onPractise = { practices += it },
                    onContinue = { calls += "continue $it" },
                    onPlacement = { calls += "assessment" },
                    onSentences = { calls += "sentences" },
                    onPronunciation = { calls += "pronunciation" },
                )
            }
        }
    }

    private fun click(text: String) {
        compose.waitUntil("“$text” is shown", 30_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasText(text) and hasClickAction()).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun goal(clock: AppClock) = GoalSpec(
        "g", 0, "celpip-general", GoalMetric.RETAINED, 100, 30, 127, StudyDay.of(clock.nowMs(), clock.zone()),
    )

    /** Two words studied three weeks ago, so both are due; one was then missed twice, which makes it difficult. */
    private fun studiedBefore(): List<String> = runBlocking {
        val earlier = object : AppClock {
            override fun nowMs(): Long = DeviceClock.nowMs() - 21L * 24 * 60 * 60 * 1000
            override fun zone(): ZoneId = DeviceClock.zone()
        }
        val past = LearnerStore(graph.learnerDatabase, earlier)
        past.setGoal(goal(earlier))
        val senses = graph.content.collectionSenseIds("starter-flood").take(2)
        senses.forEachIndexed { index, sense ->
            past.introduce(sense, 1)
            val results = if (index == 0) listOf(AnswerResult.CORRECT) else listOf(AnswerResult.INCORRECT, AnswerResult.INCORRECT)
            results.forEachIndexed { attempt, result ->
                past.recordAnswer(
                    AnswerInput(
                        senseId = sense, senseRevision = 1, questionId = "q$index.$attempt", questionRevision = 1,
                        exercise = "E03", channel = Channel.PRODUCTIVE, skill = null, purpose = Purpose.LEARNING,
                        result = result, hintUsed = false, attemptIndex = 1, independent = true, activeMs = 4_000,
                        stemId = "s$index.$attempt", responseMode = "typed", attemptToken = "t$index.$attempt",
                    ),
                )
            }
        }
        senses
    }

    @Test
    fun itOffersTheLessonReviewPracticeAssessmentTasksAndTopics() {
        studiedBefore()
        val topics = runBlocking { graph.content.topics() }
        val (skill, tasks) = runBlocking { graph.content.examTasksBySkill("celpip-general").first { it.second.size > 1 } }
        val task = tasks.first()
        val collection = runBlocking { graph.content.collections().first() }
        show()

        click("Start lesson")
        click("Smart review")
        click("Difficult words")
        click("Usage")
        click("Build sentences")
        click("Sentence practice")
        click("Pronunciation practice")
        // Tasks appear only after their skill is chosen.
        compose.onNode(hasText(task)).assertDoesNotExist()
        click(skill.title)
        click(task)
        click("Find my starting point")
        click(topics.first { it.title == "Environment" }.title)
        click(collection.title)

        assertEquals(
            listOf("lesson daily", "review", "sentences", "pronunciation", "assessment",
                "lesson ${topics.first { it.title == "Environment" }.id}", "lesson ${collection.id}"),
            calls,
        )
        assertEquals(
            listOf(Practice.Difficult, Practice.OneSkill(com.arashsajjadi.vocabsprig.learning.Skill.USAGE),
                Practice.BuildSentences, Practice.ExamTask("celpip-general", task)),
            practices,
        )
    }

    @Test
    fun aFinishedDayIsNotOfferedAsTodaysLessonAgain() {
        runBlocking {
            graph.store.setGoal(goal(graph.clock))
            val now = graph.clock.nowMs()
            graph.learnerDatabase.dao().saveSession(
                SessionEntity("done", "lesson", now, now, graph.store.today(), "completed", 1, "Lesson", null, 0),
            )
        }
        show()
        click("Study a little more")
        compose.onNode(hasText("Today's work is done", substring = true)).assertExists()
        compose.onNode(hasText("Today's lesson")).assertDoesNotExist()
        assertEquals(listOf("lesson daily"), calls)
    }

    @Test
    fun anOpenSessionComesFirst() {
        val session = runBlocking {
            graph.store.setGoal(goal(graph.clock))
            graph.sessions.start(SessionRequest()) as StartResult.Started
        }
        show()
        compose.waitUntil(30_000) { compose.onAllNodes(hasText("Your lesson is waiting")).fetchSemanticsNodes().isNotEmpty() }
        click("Resume")
        assertEquals(listOf("continue ${session.sessionId}"), calls)
    }
}
