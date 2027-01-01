package com.arashsajjadi.vocabsprig.session

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.data.AppClock
import com.arashsajjadi.vocabsprig.data.content.ContentRepository
import com.arashsajjadi.vocabsprig.data.learner.LearnerDatabase
import com.arashsajjadi.vocabsprig.data.learner.LearnerStore
import com.arashsajjadi.vocabsprig.exercises.Response
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.Origin
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.learning.TierProbe
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.exp
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The starting-point check as the app runs it, over the packaged content, taken by made-up learners. It shows
 * how the rules behave, not how well the check measures real people. Set VOCABSPRIG_SIMULATION to a folder to
 * run every seed and write the table in docs/assessment.md.
 */
@RunWith(RobolectricTestRunner::class)
class PlacementSimulationTest {
    private val zone = ZoneId.of("America/Regina")

    private class Calendar(private val zoneId: ZoneId) : AppClock {
        var now = 0L
        override fun nowMs(): Long = now
        override fun zone(): ZoneId = zoneId
    }

    /** What a learner does with a word they don't know. */
    private enum class Unknown { SAYS_SO, ELIMINATES, ELIMINATES_AND_MARKS, SKIPS }

    /** [ability] is the band where half the words are known; null knows nothing. [stopsAfter] leaves early. */
    private data class Learner(
        val name: String,
        val ability: Double?,
        val unknown: Unknown,
        val stopsAfter: Int = TierProbe.MAX_PROMPTS,
    )

    private data class Run(val band: Int?, val answered: Int, val scored: Int, val topics: Int)

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val calendar = Calendar(zone)
    private lateinit var db: LearnerDatabase
    private lateinit var content: ContentRepository

    @Before
    fun open() {
        db = Room.inMemoryDatabaseBuilder(context, LearnerDatabase::class.java).allowMainThreadQueries().build()
        content = ContentRepository(context, db.dao())
    }

    @After
    fun close() = db.close()

    private fun sit(learner: Learner, seed: Int): Run = runBlocking {
        db.clearAllTables()
        calendar.now = LocalDateTime.of(2027, 3, 1, 9, 0).plusMinutes(seed * 7L).atZone(zone).toInstant().toEpochMilli()
        val store = LearnerStore(db, calendar)
        val today = StudyDay.of(calendar.now, zone)
        store.setGoal(GoalSpec("g", 0, "general", GoalMetric.RETAINED, 1200, 30, 127, today))
        val engine = SessionEngine(store, content, db.dao(), calendar)
        val random = Random(seed * 31L + learner.name.hashCode())
        val id = (engine.startPlacement() as StartResult.Started).sessionId
        var closed = 0
        while (closed < learner.stopsAfter) {
            calendar.now += 10_000
            val item = engine.view(id)!!.item as ItemView.Question? ?: break
            val exercise = item.exercise
            val correct = exercise.payload.correct!!
            val band = content.sense(exercise.senseId!!)!!.band!!
            val knows = learner.ability != null && random.nextDouble() < 1 / (1 + exp((band - learner.ability) * 2.5))
            val others = exercise.payload.options.indices.filter { it != correct }
            when {
                knows -> engine.answer(id, Response.Choice(correct), 5_000)
                learner.unknown == Unknown.SKIPS -> engine.skip(id)
                learner.unknown == Unknown.SAYS_SO -> engine.answer(id, Response.DontKnow, 5_000)
                else -> {
                    // Knowing nothing leaves all four; elimination leaves the answer and one other.
                    val left = if (learner.ability == null) others + correct else listOf(others.random(random), correct)
                    val marks = learner.unknown == Unknown.ELIMINATES_AND_MARKS
                    engine.answer(id, Response.Choice(left.random(random)), 5_000, guessed = marks)
                }
            }
            closed++
        }
        val probe = engine.placementResult(id)
        engine.finish(id)
        // Whatever was answered: nothing is scheduled, mastered or marked as known by a check.
        assertTrue(learner.name, store.allSenseStates().values.all {
            it.memory.isEmpty() && it.instructedAtMs == null && it.origin != Origin.PREVIOUSLY_KNOWN
        })
        assertEquals(learner.name, 0, db.dao().dueCount(today + 365))
        Run(probe?.suggestedBand(), probe?.answered ?: 0, probe?.scored ?: 0, probe?.domains?.size ?: 0)
    }

    private val learners: List<Learner> = listOf(2.0, 3.0, 4.0, 5.0).flatMap { ability ->
        listOf(
            Learner("knows half of band ${ability.toInt()}, says “I don't know”", ability, Unknown.SAYS_SO),
            Learner("knows half of band ${ability.toInt()}, eliminates two and picks", ability, Unknown.ELIMINATES),
            Learner("knows half of band ${ability.toInt()}, eliminates and marks the guess", ability, Unknown.ELIMINATES_AND_MARKS),
            Learner("knows half of band ${ability.toInt()}, skips the rest", ability, Unknown.SKIPS),
        )
    } + listOf(
        Learner("knows nothing, picks at random", null, Unknown.ELIMINATES),
        Learner("knows nothing, skips everything", null, Unknown.SKIPS),
        Learner("stops after five questions", 4.0, Unknown.SAYS_SO, stopsAfter = 5),
    )

    @Test
    fun theRulesHoldForEveryKindOfAnswerer() {
        val folder = System.getenv("VOCABSPRIG_SIMULATION")
        val seeds = if (folder == null) 2 else SEEDS
        val results = learners.associateWith { learner -> (0 until seeds).map { sit(learner, it) } }

        for ((learner, runs) in results) {
            when {
                learner.ability == null && learner.unknown == Unknown.SKIPS ->
                    runs.forEach { assertNull(learner.name, it.band) }
                learner.stopsAfter < TierProbe.MIN_SCORED -> runs.forEach { assertNull(learner.name, it.band) }
            }
            runs.forEach { assertTrue(learner.name, it.answered <= TierProbe.MAX_PROMPTS) }
        }
        if (folder == null) return

        val table = StringBuilder("| Made-up learner | No suggestion | Band 2 | Band 3 | Band 4 | Band 5 | Questions | Counted |\n")
        table.append("|---|---|---|---|---|---|---|---|\n")
        for ((learner, runs) in results) {
            fun share(band: Int?) = "${runs.count { it.band == band } * 100 / runs.size}%"
            fun mean(value: (Run) -> Int) = "%.0f".format(runs.map(value).average())
            table.appendLine(
                "| ${learner.name} | ${share(null)} | ${share(2)} | ${share(3)} | ${share(4)} | ${share(5)} | " +
                    "${mean { it.answered }} | ${mean { it.scored }} |",
            )
        }
        table.appendLine("\nFewest topics in a check that counted at least ${TierProbe.MIN_SCORED} answers: " +
            "${results.values.flatten().filter { it.scored >= TierProbe.MIN_SCORED }.minOf { it.topics }}.")
        File(folder).mkdirs()
        File(folder, "placement-simulation.md").writeText(table.toString())
    }

    private companion object {
        const val SEEDS = 60
    }
}
