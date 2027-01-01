package com.arashsajjadi.vocabsprig.ui

import android.os.Looper
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.data.learner.AnswerInput
import com.arashsajjadi.vocabsprig.learning.AnswerResult
import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.Purpose
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.ui.library.LibraryScreen
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** U17: search, the three tabs, filters by what the learner did with a word, and rows that play and open. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp", shadows = [WorkingTextToSpeech::class])
class LibraryScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val graph = ApplicationProvider.getApplicationContext<VocabSprigApp>().graph

    private fun exists(text: String) =
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    private fun await(text: String) = compose.waitUntil("“$text” is shown", 30_000) { exists(text) }

    /** A filter chip or tab; a word's row can carry the same word. */
    private fun select(text: String) {
        await(text)
        val node = compose.onNode(hasText(text) and isSelectable())
        runCatching { node.performScrollTo() }
        node.performClick()
        compose.waitForIdle()
    }

    private fun click(text: String) {
        await(text)
        compose.onAllNodes(hasText(text, substring = true) and hasClickAction() and !hasSetTextAction()).onFirst()
            .performClick()
        compose.waitForIdle()
    }

    @Test
    fun wordsAreFoundByWhatWasDoneWithThemSearchedAndOpened() {
        addOfflineVoice()
        val words = runBlocking {
            val today = StudyDay.of(graph.clock.nowMs(), graph.clock.zone())
            graph.store.setGoal(GoalSpec("g", 0, "general", GoalMetric.RETAINED, 100, 30, 127, today))
            val ids = graph.content.collectionSenseIds("starter-flood").take(3)
            graph.store.setSaved(ids[0], true)
            graph.store.introduce(ids[1], 1)
            // Known before: claimed, then recalled in a check before any teaching.
            graph.store.claimKnown(ids[2])
            graph.store.recordAnswer(
                AnswerInput(
                    senseId = ids[2], senseRevision = 1, questionId = "q", questionRevision = 1, exercise = "E03",
                    channel = Channel.PRODUCTIVE, skill = null, purpose = Purpose.AUDIT, result = AnswerResult.CORRECT,
                    hintUsed = false, attemptIndex = 1, independent = true, activeMs = 3_000, stemId = "s",
                    responseMode = "typed", attemptToken = "known",
                ),
            )
            ids.map { graph.content.detail(it)!!.sense }
        }
        val saved = words.first()
        val (savedMeaning, learningMeaning, knownMeaning) = words.map { it.definition!! }
        var opened: String? = null
        compose.setContent { VocabSprigTheme(ThemeMode.LIGHT) { LibraryScreen(graph, {}, {}, { opened = it }) } }

        await("meanings")
        select("Saved")
        await("1 meaning")
        await(savedMeaning)
        select("Learning")
        await(learningMeaning)
        select("Known before")
        await(knownMeaning)
        select("All")

        compose.onNode(hasSetTextAction()).performTextInput(savedMeaning.take(30))
        await(savedMeaning)
        val play = hasContentDescription("Play ${saved.lemma}")
        compose.waitUntil("its play button is shown", 30_000) { compose.onAllNodes(play).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(play).onFirst().performClick()
        compose.waitUntil("the word is said", 30_000) {
            shadowOf(Looper.getMainLooper()).idle()
            spokenAloud().lastOrNull() == saved.lemma
        }
        click(savedMeaning)
        assertEquals(saved.id, opened)
    }

    @Test
    fun collectionsAndGoalsNarrowTheWordsAndMoreFiltersOpen() {
        val collection = runBlocking { graph.content.collections().first() }
        val profile = runBlocking { graph.content.profiles().first() }
        compose.setContent { VocabSprigTheme(ThemeMode.LIGHT) { LibraryScreen(graph, {}, {}, {}) } }

        select("Collections")
        click(collection.title)
        await("In ${collection.title}")
        click("Clear filters")

        select("Goals")
        click(profile.title)
        await("In ${profile.title}")
        await(profile.limitations)
        click("Clear filters")

        select("More filters")
        await("All your words come from VocabSprig so far.")
        select("Level 5")
        await("More filters (1)")
    }

    @Test
    fun aSearchStaysInsideTheChosenCollection() {
        val collection = runBlocking { graph.content.collections().first() }
        val outside = runBlocking {
            val inside = graph.content.collectionSenseIds(collection.id).toSet()
            graph.content.allSenses().first { it.id !in inside && it.lemma.length > 8 && it.definition != null }
        }
        compose.setContent { VocabSprigTheme(ThemeMode.LIGHT) { LibraryScreen(graph, {}, {}, {}) } }

        await("meanings")
        compose.onNode(hasSetTextAction()).performTextInput(outside.lemma)
        await(outside.definition!!)
        select("Collections")
        click(collection.title)
        await("In ${collection.title}")
        compose.waitUntil("the word outside it is gone", 30_000) {
            compose.onAllNodes(hasText(outside.definition!!) and !hasSetTextAction()).fetchSemanticsNodes().isEmpty()
        }
    }
}
