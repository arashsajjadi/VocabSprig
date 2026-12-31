package com.arashsajjadi.vocabsprig.performance

import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.arashsajjadi.vocabsprig.data.AppClock
import com.arashsajjadi.vocabsprig.data.content.ContentRepository
import com.arashsajjadi.vocabsprig.data.learner.LearnerDatabase
import com.arashsajjadi.vocabsprig.data.learner.LearnerStore
import com.arashsajjadi.vocabsprig.exercises.Exercise
import com.arashsajjadi.vocabsprig.exercises.Interaction
import com.arashsajjadi.vocabsprig.exercises.Response
import com.arashsajjadi.vocabsprig.learning.AnswerRecorded
import com.arashsajjadi.vocabsprig.learning.AnswerResult
import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.Purpose
import com.arashsajjadi.vocabsprig.learning.SchedulerConfig
import com.arashsajjadi.vocabsprig.learning.StepKind
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.session.ItemView
import com.arashsajjadi.vocabsprig.session.SessionEngine
import com.arashsajjadi.vocabsprig.session.SessionRequest
import com.arashsajjadi.vocabsprig.session.StartResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.ZoneId

/**
 * Everyday operations on this device against the brief's budgets (p95 search under 150 ms, p95 answer
 * feedback under 100 ms), and the cost of replaying a long history. Uses the packaged catalogue and a
 * temporary history, and writes files/performance-report.txt. Instrumented tests run the debug build,
 * which is slower than a release, so these are upper bounds.
 */
@RunWith(AndroidJUnit4::class)
class PerformanceOnDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val report = StringBuilder()
    private val clock = object : AppClock {
        var now = System.currentTimeMillis()
        override fun nowMs(): Long = now
        override fun zone(): ZoneId = ZoneId.of("America/Regina")
    }

    private fun line(text: String) {
        Log.i("Performance", text)
        report.appendLine(text)
    }

    private inline fun millis(work: () -> Unit): Double {
        val start = SystemClock.elapsedRealtimeNanos()
        work()
        return (SystemClock.elapsedRealtimeNanos() - start) / 1e6
    }

    private fun summary(times: List<Double>): String {
        val sorted = times.sorted()
        fun at(share: Double) = sorted[((sorted.size - 1) * share).toInt()]
        return "n=%d median %.1f ms, p95 %.1f ms, worst %.1f ms".format(sorted.size, at(0.5), at(0.95), sorted.last())
    }

    private fun correct(exercise: Exercise): Response {
        val payload = exercise.payload
        return when (exercise.type.interaction) {
            Interaction.CHOICE -> Response.Choice(payload.correct!!)
            Interaction.TYPED, Interaction.DICTATION -> Response.Typed(payload.accepted.first())
            Interaction.ORDER -> Response.Order(payload.orders.first())
            Interaction.MATCH -> Response.Matches(payload.parts.indices.associateWith { it })
            Interaction.CORRECTION -> if (payload.unchanged) Response.Unchanged else Response.Typed(payload.accepted.first())
            else -> Response.DontKnow
        }
    }

    @Test
    fun searchAndAnswersStayWithinBudgetAndAReplayIsMeasured() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, LearnerDatabase::class.java).build()
        val store = LearnerStore(db, clock)
        val content = ContentRepository(context, db.dao(), db.sources())
        line("Open the catalogue: %.0f ms".format(millis { content.database().dao().meta("content_version") }))

        val ids = content.database().dao().allSenseTopics().map { it.senseId }.distinct().sorted()
        val lemmas = content.senses(ids.filterIndexed { i, _ -> i % 25 == 0 }).values.map { it.lemma }
        content.search("warm up")
        val searches = lemmas.flatMap { lemma -> (2..lemma.length.coerceAtMost(6)).map { lemma.take(it) } }
            .map { query -> millis { content.search(query) } }
        line("Search as typed: ${summary(searches)}")

        store.setGoal(
            GoalSpec("g", 0, "general", GoalMetric.RETAINED, 1000, 30, 127, startDay = StudyDay.of(clock.now, clock.zone())),
        )
        val engine = SessionEngine(store, content, db.dao(), clock)
        val answers = mutableListOf<Double>()
        var day = 0
        while (answers.size < ANSWERS && day < 40) {
            day++
            clock.now += DAY_MS
            val started = engine.start(SessionRequest()) as? StartResult.Started ?: continue
            var steps = 0
            while (steps++ < 300) {
                clock.now += 15_000
                when (val item = engine.view(started.sessionId)?.item ?: break) {
                    is ItemView.Study -> engine.studied(started.sessionId)
                    is ItemView.Question -> if (item.feedback != null) {
                        engine.proceed(started.sessionId)
                    } else {
                        val response = if (item.state.step.kind == StepKind.PROBE) Response.DontKnow else correct(item.exercise)
                        answers += millis { engine.answer(started.sessionId, response, 5_000) }
                    }
                    is ItemView.Production -> engine.productionDone(started.sessionId, spoken = false, activeMs = 30_000)
                }
            }
            engine.finish(started.sessionId)
        }
        line("Answer to feedback (grade and record): ${summary(answers)}")

        // A year of heavy use, then the full replay a merge performs.
        val start = clock.now - 365 * DAY_MS
        val drafts = (0 until HISTORY).map { n ->
            { e: com.arashsajjadi.vocabsprig.data.learner.EventStamp ->
                AnswerRecorded(
                    eventId = e.eventId, learnerId = e.learnerId, originId = e.originId, originSeq = e.originSeq,
                    occurredAtUtcMs = start + n * (365 * DAY_MS / HISTORY), studyZone = e.zone,
                    offsetMinutes = e.offsetMinutes, senseId = ids[(n * 7919) % ids.size], questionId = "q$n",
                    channel = if (n % 2 == 0) Channel.RECEPTIVE else Channel.PRODUCTIVE, exercise = "E03",
                    purpose = Purpose.SCHEDULED_REVIEW,
                    result = if (n % 7 == 0) AnswerResult.INCORRECT else AnswerResult.CORRECT,
                    schedulerConfig = SchedulerConfig.idFor(SchedulerConfig.DEFAULT_RETENTION),
                )
            }
        }
        line("Append $HISTORY answers and project them: %.0f ms".format(millis { store.appendAll(drafts) }))
        line("Full replay of ${store.events().size} events: %.0f ms".format(millis { store.rebuild() }))

        val memory = Debug.MemoryInfo().also(Debug::getMemoryInfo)
        line("PSS with the catalogue open, debug build: ${memory.totalPss / 1024} MB")
        db.close()
        File(context.filesDir, "performance-report.txt").writeText(report.toString())

        val p95 = { times: List<Double> -> times.sorted()[((times.size - 1) * 0.95).toInt()] }
        assertTrue("search p95 ${p95(searches)}", p95(searches) < 150)
        assertTrue("answer p95 ${p95(answers)}", p95(answers) < 100)
    }

    private companion object {
        const val DAY_MS = 24L * 60 * 60 * 1000
        const val ANSWERS = 200
        const val HISTORY = 30_000
    }
}
