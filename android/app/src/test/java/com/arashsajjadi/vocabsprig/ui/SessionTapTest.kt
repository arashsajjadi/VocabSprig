package com.arashsajjadi.vocabsprig.ui

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.exercises.Response
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.session.ItemView
import com.arashsajjadi.vocabsprig.session.SessionRequest
import com.arashsajjadi.vocabsprig.session.StartResult
import com.arashsajjadi.vocabsprig.ui.session.SessionViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
class SessionTapTest {
    private val graph = ApplicationProvider.getApplicationContext<VocabSprigApp>().graph

    private fun await(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 20_000
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "timed out" }
            step()
        }
    }

    /** Runs main-thread work, including the short timeouts the screen waits on. */
    private fun step() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        Thread.sleep(10)
    }

    @Test
    fun aDoubleTapDoesNotAlsoActOnTheNextItem() = runBlocking<Unit> {
        val today = StudyDay.of(graph.clock.nowMs(), graph.clock.zone())
        graph.store.setGoal(GoalSpec("g", 0, "celpip-general", GoalMetric.RETAINED, 100, 30, 127, today))
        val session = (graph.sessions.start(SessionRequest(collectionId = "starter-flood")) as StartResult.Started).sessionId
        val model = SessionViewModel(graph, session)
        await { model.state.value.view?.item != null }
        val first = model.state.value.view!!.position
        model.skip()
        model.skip()
        await { model.state.value.view?.position != first }
        repeat(30) { step() }
        assertEquals(1, graph.learnerDatabase.dao().items(session).count { it.status == "skipped" })
    }

    @Test
    fun timeSpentAwayFromTheAppIsNotTimeSpentAnswering() = runBlocking<Unit> {
        val today = StudyDay.of(graph.clock.nowMs(), graph.clock.zone())
        graph.store.setGoal(GoalSpec("g", 0, "general", GoalMetric.RETAINED, 100, 30, 127, today))
        val session = (graph.sessions.startPlacement() as StartResult.Started).sessionId
        val model = SessionViewModel(graph, session)
        await { model.state.value.view?.item != null }
        repeat(30) { step() }
        model.onBackground()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(3))
        model.onForeground()
        val question = model.state.value.view!!.item as ItemView.Question
        model.answer(Response.Choice(question.exercise.payload.correct!!))
        await { runBlocking { graph.learnerDatabase.dao().allAttempts().isNotEmpty() } }
        val counted = graph.learnerDatabase.dao().allAttempts().single().activeMs
        assertTrue("$counted ms were counted", counted < 60_000)
    }
}
