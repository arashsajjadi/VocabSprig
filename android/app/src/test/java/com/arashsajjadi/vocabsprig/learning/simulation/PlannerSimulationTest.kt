package com.arashsajjadi.vocabsprig.learning.simulation

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.data.content.ContentRepository
import com.arashsajjadi.vocabsprig.data.learner.LearnerDatabase
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.Material
import com.arashsajjadi.vocabsprig.learning.SenseCandidate
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.LocalDate

/**
 * The app's planner against plainer ways of choosing words, on the packaged content with simulated learners.
 * A short run guards the basic properties; `VOCABSPRIG_SIMULATION=<folder>` writes the full comparison there.
 * The results describe the model in [SimulatedLearner], not people.
 */
@RunWith(RobolectricTestRunner::class)
class PlannerSimulationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, LearnerDatabase::class.java).allowMainThreadQueries().build()
    private val content = ContentRepository(context, db.dao())

    @After
    fun close() = db.close()

    private val candidatesByGoal = HashMap<String, List<SenseCandidate>>()
    private val materialsByGoal = HashMap<String, List<Material>>()

    private fun goal(profileId: String, minutes: Int) = GoalSpec(
        "sim", 0, profileId, GoalMetric.RETAINED, 1200, minutes, 127,
        startDay = LocalDate.of(2027, 3, 1).toEpochDay(), deadlineDay = LocalDate.of(2027, 3, 30).toEpochDay(),
    )

    private fun candidates(profile: LearnerProfile) = profile.goals.flatMap { id ->
        candidatesByGoal.getOrPut(id) { runBlocking { content.candidates(goal(id, profile.minutesPerDay)) } }
    }.distinctBy { it.senseId }

    private fun materials(profile: LearnerProfile) = profile.goals.flatMap { id ->
        materialsByGoal.getOrPut(id) {
            runBlocking { content.materials(candidates(profile).mapTo(HashSet()) { it.senseId }, id) }
        }
    }.distinctBy { it.exerciseIds }

    private val topicOrder by lazy { runBlocking { content.topics().sortedBy { it.ordinal }.map { it.id } } }

    private fun run(
        profile: LearnerProfile,
        arm: Arm,
        seed: Long,
        days: Int = DAYS,
        slip: Double = 0.08,
        bandError: Int = 0,
    ): Outcome {
        val candidates = candidates(profile)
        val learner = SimulatedLearner(profile, candidates, seed, slip)
        val goal = goal(profile.goals.first(), profile.minutesPerDay)
        return Simulation(arm, learner, candidates, materials(profile), goal, topicOrder, bandError).run(days)
    }

    @Test
    fun teachingFirstStillWastesLessOnKnownWordsThanTeachingAList() {
        val learner = LearnerProfile("Intermediate", ability = 2.4)
        val adaptive = (1L..2L).map { run(learner, Arm.ADAPTIVE, it, days = 10) }
        val fixed = (1L..2L).map { run(learner, Arm.FIXED, it, days = 10) }
        assertTrue(adaptive.sumOf { it.unnecessary } < fixed.sumOf { it.unnecessary })
        assertTrue(adaptive.sumOf { it.knownShare } < fixed.sumOf { it.knownShare })
        assertTrue(adaptive.all { it.introduced > 0 && it.productive > 0 })
    }

    @Test
    fun interruptedSessionsStillTeachAndCheck() {
        val learner = LearnerProfile("Interrupted", ability = 2.4, sessionMinutes = 4)
        val outcome = run(learner, Arm.ADAPTIVE, 1, days = 10)
        assertTrue(outcome.introduced > 0)
        assertTrue(outcome.productive > 0)
    }

    @Test
    fun writesTheFullComparisonWhenAskedTo() {
        val folder = System.getenv("VOCABSPRIG_SIMULATION")
        assumeTrue("set VOCABSPRIG_SIMULATION to a folder to write the comparison", folder != null)
        val report = StringBuilder()
        val rows = StringBuilder("section,learner,arm,seed,setting,hours,introduced,unnecessary,skippedKnown,")
            .append("knownShare,reviewShare,productive,receptive,weakTopics,retained,retainedRecall,falseRetained,")
            .append("recallSuccess,backlog,topics\n")
        fun record(section: String, learner: LearnerProfile, arm: Arm, seed: Long, setting: String, outcome: Outcome) {
            with(outcome) {
                rows.append("$section,\"${learner.name}\",${arm.name},$seed,\"$setting\",$hours,$introduced,$unnecessary,")
                    .append("$skippedKnown,$knownShare,$reviewShare,$productive,$receptive,$weakTopics,$retained,")
                    .append("$retainedRecall,$falseRetained,$recallSuccess,$backlog,$topics\n")
            }
        }

        report.appendLine("## Strategies, $DAYS days, tested ${Simulation.TEST_DELAY} days later, ${SEEDS.count()} seeds each")
        val gainPerHour = mutableMapOf<Arm, MutableList<Double>>()
        for (learner in LEARNERS) {
            report.appendLine("\n### ${learner.name} (${learner.minutesPerDay} minutes a day)\n")
            report.appendLine(HEADER)
            for (arm in Arm.entries) {
                val outcomes = SEEDS.map { seed -> run(learner, arm, seed).also { record("strategies", learner, arm, seed, "", it) } }
                report.appendLine(line(arm.label, outcomes, learner))
                gainPerHour.getOrPut(arm) { mutableListOf() } += outcomes.map { it.productive / it.hours }.average()
            }
        }
        report.appendLine("\n### Words newly producible per study hour, relative to the fixed list\n")
        report.appendLine("| Strategy | Mean over learners | Lowest learner | Highest learner |")
        report.appendLine("|---|---|---|---|")
        val base = gainPerHour.getValue(Arm.FIXED)
        for (arm in Arm.entries) {
            val ratios = gainPerHour.getValue(arm).zip(base) { a, b -> a / b }
            report.appendLine("| ${arm.label} | ${f(ratios.average())} | ${f(ratios.min())} | ${f(ratios.max())} |")
        }

        report.appendLine("\n## One month for an intermediate learner at different daily times\n")
        report.appendLine("| Minutes a day | Strategy | Words taught | Newly producible | Credited retained |")
        report.appendLine("|---|---|---|---|---|")
        for (minutes in listOf(30, 60, 90, 120)) {
            val learner = LEARNERS[1].copy(minutesPerDay = minutes)
            for (arm in listOf(Arm.SPACED, Arm.ADAPTIVE)) {
                val outcomes = SEEDS.take(3).map { seed -> run(learner, arm, seed).also { record("month", learner, arm, seed, "$minutes", it) } }
                report.appendLine(
                    "| $minutes | ${arm.label} | ${mean(outcomes) { it.introduced.toDouble() }} | " +
                        "${mean(outcomes) { it.productive }} | ${mean(outcomes) { it.retained.toDouble() }} |",
                )
            }
        }

        report.appendLine("\n## Sensitivity to assessment error (intermediate learner, adaptive)\n")
        report.appendLine("| Setting | Unnecessary | Time on known | Newly producible | Credited retained | Recall of credited |")
        report.appendLine("|---|---|---|---|---|---|")
        val learner = LEARNERS[1]
        val settings = listOf(
            "slips 2%" to Pair(0.02, 0), "slips 8% (default)" to Pair(0.08, 0), "slips 20%" to Pair(0.20, 0),
            "placement two bands low" to Pair(0.08, -2), "placement two bands high" to Pair(0.08, 2),
        )
        for ((name, setting) in settings) {
            val outcomes = SEEDS.map { seed ->
                run(learner, Arm.ADAPTIVE, seed, slip = setting.first, bandError = setting.second)
                    .also { record("sensitivity", learner, Arm.ADAPTIVE, seed, name, it) }
            }
            report.appendLine(
                "| $name | ${mean(outcomes) { it.unnecessary.toDouble() }} | ${percent(outcomes) { it.knownShare }} | " +
                    "${mean(outcomes) { it.productive }} | ${mean(outcomes) { it.retained.toDouble() }} | " +
                    "${percent(outcomes) { it.retainedRecall }} |",
            )
        }

        File(folder!!).mkdirs()
        File(folder, "planner-simulation.md").writeText(report.toString())
        File(folder, "planner-simulation.csv").writeText(rows.toString())
    }

    private fun line(label: String, outcomes: List<Outcome>, learner: LearnerProfile): String {
        val weak = if (learner.topicOffsets.values.any { it < 0 }) mean(outcomes) { it.weakTopics } else "–"
        return "| $label | ${f(outcomes.map { it.hours }.average())} | ${mean(outcomes) { it.introduced.toDouble() }} | " +
            "${mean(outcomes) { it.unnecessary.toDouble() }} | ${percent(outcomes) { it.knownShare }} | " +
            "${percent(outcomes) { it.reviewShare }} | ${mean(outcomes) { it.productive }} | " +
            "${f(outcomes.map { it.productive / it.hours }.average())} | $weak | " +
            "${mean(outcomes) { it.retained.toDouble() }} | ${f(outcomes.map { it.retained / (it.hours * 60) }.average())} | " +
            "${percent(outcomes) { it.retainedRecall }} | ${percent(outcomes) { it.falseRetained }} | " +
            "${percent(outcomes) { it.recallSuccess }} | ${mean(outcomes) { it.backlog }} | ${mean(outcomes) { it.topics.toDouble() }} |"
    }

    private fun mean(outcomes: List<Outcome>, value: (Outcome) -> Double) = f(outcomes.map(value).average())

    private fun percent(outcomes: List<Outcome>, value: (Outcome) -> Double): String {
        val known = outcomes.map(value).filterNot { it.isNaN() }
        return if (known.isEmpty()) "–" else "${(known.average() * 100).toInt()}%"
    }

    private fun f(value: Double) = if (value >= 100) "%.0f".format(value) else "%.1f".format(value)

    private companion object {
        const val DAYS = 30
        val SEEDS = 1L..(System.getenv("VOCABSPRIG_SIMULATION_SEEDS")?.toLong() ?: 5L)

        const val HEADER =
            "| Strategy | Hours | Taught | Already known | Time on known | Reviews | Newly producible | per hour | " +
                "Weak topics | Credited retained | Retained per minute | Recall of credited | False credit | " +
                "First recall | Due left | Topics |\n|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|"

        val LEARNERS = listOf(
            LearnerProfile("Beginner", ability = 1.2),
            LearnerProfile("Intermediate", ability = 2.4),
            LearnerProfile("Advanced", ability = 3.8),
            LearnerProfile(
                "Strong academic vocabulary", ability = 2.4,
                topicOffsets = mapOf("academic" to 1.5, "education" to 1.5, "science" to 1.5, "argumentation" to 1.2),
            ),
            LearnerProfile(
                "Uneven topic knowledge", ability = 2.8,
                topicOffsets = mapOf(
                    "technology" to 1.5, "science" to 1.2, "environment" to -1.5, "government" to -1.5,
                    "society" to -1.5, "health" to -1.2,
                ),
            ),
            LearnerProfile("Recognises well, produces little", ability = 3.2, productiveGap = 2.5),
            LearnerProfile("Forgets quickly", ability = 2.4, retention = 0.4),
            LearnerProfile("Many stubborn words", ability = 2.4, leeches = 0.25),
            LearnerProfile(
                "Irregular schedule", ability = 2.4,
                studies = { day -> day !in 10..16 && day % 5 != 2 && day % 7 != 4 },
            ),
            LearnerProfile("Three overlapping collections", ability = 2.4, goals = listOf("ielts-academic", "academic", "general")),
            LearnerProfile("Reads well, mishears", ability = 2.4, missesByEar = 0.4),
            LearnerProfile("Learns fast, forgets fast", ability = 2.4, learningRate = 2.0, retention = 0.4),
            LearnerProfile("Learns slowly, remembers well", ability = 2.4, learningRate = 0.5, retention = 2.0),
            LearnerProfile("Guesses rather than skips", ability = 2.4, guess = 0.5),
            LearnerProfile("Away ten days", ability = 2.4, studies = { day -> day !in 8..17 }),
            LearnerProfile("Five minutes a day", ability = 2.4, minutesPerDay = 5),
            LearnerProfile("Knows most of the list", ability = 4.5),
            LearnerProfile("Interrupted sessions", ability = 2.4, sessionMinutes = 4),
            LearnerProfile("Never says \"I already know this\"", ability = 2.4, claims = 0.0),
        )
    }
}
