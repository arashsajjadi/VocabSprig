package com.arashsajjadi.vocabsprig.diagnostics

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.AppClock
import com.arashsajjadi.vocabsprig.exercises.Response
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.session.ItemView
import com.arashsajjadi.vocabsprig.session.SessionRequest
import com.arashsajjadi.vocabsprig.session.StartResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class DiagnosticsTest {
    private class Morning : AppClock {
        var now = LocalDateTime.of(2027, 3, 1, 9, 0).atZone(zone()).toInstant().toEpochMilli()
        override fun nowMs(): Long = now
        override fun zone(): ZoneId = ZoneId.of("America/Regina")
    }

    private val clock = Morning()
    private val graph = AppGraph(ApplicationProvider.getApplicationContext<Application>(), clock)

    @Test
    fun itExplainsTheOpenLessonAndWhatEachAnswerDid() = runBlocking {
        graph.store.setGoal(
            GoalSpec("g", 0, "general", GoalMetric.RETAINED, 100, 15, 127, startDay = StudyDay.of(clock.now, clock.zone())),
        )
        val before = Diagnostics.report(graph).associate { it.title to it.lines }
        assertTrue(before.getValue("Current lesson: why each item").single() == "No lesson is open.")

        val started = graph.sessions.start(SessionRequest()) as StartResult.Started
        // Cards come first; "I don't know" to the first question is an answer with a result.
        var shown = graph.sessions.view(started.sessionId)!!.item
        while (shown is ItemView.Study) {
            graph.sessions.studied(started.sessionId)
            shown = graph.sessions.view(started.sessionId)!!.item
        }
        val item = shown as ItemView.Question
        clock.now += 20_000
        graph.sessions.answer(started.sessionId, Response.DontKnow, 4_000)

        val report = Diagnostics.report(graph).associate { it.title to it.lines }
        val lesson = report.getValue("Current lesson: why each item")
        assertTrue(lesson.first(), lesson.first().startsWith("1. STUDY "))
        val answers = report.getValue("Recent answers: evidence and schedule")
        assertTrue(answers.first(), answers.first().contains(item.exercise.type.code))
        assertTrue(answers[1], answers[1].trim() == "before: none")
        assertTrue(report.getValue("Engines: claimed and verified").first() == "Loaded now: nothing")
        assertTrue(report.getValue("Goal feasibility").first().startsWith("general: RETAINED 100"))
    }
}
