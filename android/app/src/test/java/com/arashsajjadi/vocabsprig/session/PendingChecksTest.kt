package com.arashsajjadi.vocabsprig.session

import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.data.AppClock
import com.arashsajjadi.vocabsprig.data.DeviceClock
import com.arashsajjadi.vocabsprig.data.learner.AnswerInput
import com.arashsajjadi.vocabsprig.data.learner.LearnerStore
import com.arashsajjadi.vocabsprig.exercises.ExerciseType
import com.arashsajjadi.vocabsprig.learning.AnswerResult
import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.Purpose
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class PendingChecksTest {
    private val graph = ApplicationProvider.getApplicationContext<VocabSprigApp>().graph

    private val tenDaysAgo = object : AppClock {
        override fun nowMs(): Long = DeviceClock.nowMs() - 10L * 24 * 60 * 60 * 1000
        override fun zone(): ZoneId = DeviceClock.zone()
    }

    @Test
    fun aWordWhoseCheckQuestionsAreAllUsedIsPendingRatherThanCheckedWithAUsedOne() = runBlocking<Unit> {
        val past = LearnerStore(graph.learnerDatabase, tenDaysAgo)
        val sense = graph.content.collectionSenseIds("starter-flood").first()
        past.introduce(sense, 1)
        suspend fun pending() = sense in pendingDelayedChecks(graph.store, graph.content, DeviceClock.nowMs())
        assertFalse(pending())

        graph.content.exercisesFor(sense)
            .filter { it.type == ExerciseType.DELAYED_RECALL || it.type in DELAYED_SUBSTITUTES }
            .forEachIndexed { index, used ->
                past.recordAnswer(
                    AnswerInput(
                        senseId = sense, senseRevision = 1, questionId = used.id, questionRevision = used.revision,
                        exercise = used.type.code, channel = Channel.PRODUCTIVE, skill = null, purpose = Purpose.PRACTICE,
                        result = AnswerResult.INCORRECT, hintUsed = false, attemptIndex = 1, independent = true,
                        activeMs = 3_000, stemId = used.family, responseMode = "typed", attemptToken = "used$index",
                    ),
                )
            }
        assertTrue(pending())
    }
}
