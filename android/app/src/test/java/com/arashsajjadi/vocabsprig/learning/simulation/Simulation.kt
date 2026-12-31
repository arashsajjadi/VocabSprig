package com.arashsajjadi.vocabsprig.learning.simulation

import com.arashsajjadi.vocabsprig.exercises.ExerciseType
import com.arashsajjadi.vocabsprig.learning.AnswerRecorded
import com.arashsajjadi.vocabsprig.learning.AnswerResult
import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.Durations
import com.arashsajjadi.vocabsprig.learning.Fsrs6
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.LearningEvent
import com.arashsajjadi.vocabsprig.learning.LessonRules
import com.arashsajjadi.vocabsprig.learning.Lifecycle
import com.arashsajjadi.vocabsprig.learning.Material
import com.arashsajjadi.vocabsprig.learning.PlanInput
import com.arashsajjadi.vocabsprig.learning.PlannedStep
import com.arashsajjadi.vocabsprig.learning.Planner
import com.arashsajjadi.vocabsprig.learning.Purpose
import com.arashsajjadi.vocabsprig.learning.Reason
import com.arashsajjadi.vocabsprig.learning.SchedulerConfig
import com.arashsajjadi.vocabsprig.learning.SenseCandidate
import com.arashsajjadi.vocabsprig.learning.SenseIntroduced
import com.arashsajjadi.vocabsprig.learning.SenseReducer
import com.arashsajjadi.vocabsprig.learning.SenseState
import com.arashsajjadi.vocabsprig.learning.StepKind
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.learning.TierProbe
import com.arashsajjadi.vocabsprig.learning.TopicAnswer
import com.arashsajjadi.vocabsprig.learning.TopicStat
import com.arashsajjadi.vocabsprig.learning.ratingFor
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random

/** A way of choosing words and reviews. All of them teach the chosen words with the app's lesson. */
internal enum class Arm(val label: String) {
    FIXED("Fixed order, reviews on set days"),
    FREQUENCY("Most frequent first, reviews on set days"),
    TOPIC("Topic by topic, reviews on set days"),
    SPACED("Spaced repetition, words in list order"),
    UNCHECKED("Adaptive choice of words, no checks"),
    ADAPTIVE("Adaptive with checks (the app)"),
}

internal data class Outcome(
    val hours: Double,
    val introduced: Int,
    /** Taught words the learner could already produce. */
    val unnecessary: Int,
    /** Words the checks found already known, so they were not taught. */
    val skippedKnown: Int,
    /** Share of study time spent on words the learner could already produce. */
    val knownShare: Double,
    val reviewShare: Double,
    /** Expected number of words newly producible, and recognisable, at the delayed test. */
    val productive: Double,
    val receptive: Double,
    /** The productive gain in the topics the learner is weak in. */
    val weakTopics: Double,
    /** Words the app credits as retained, and how likely each really is to be produced at the test. */
    val retained: Int,
    val retainedRecall: Double,
)

/**
 * Runs one learner against one [Arm]. The planner, lesson rules, scheduler and reducer are the app's own;
 * only the answers come from the [SimulatedLearner]. Every arm gets exactly the same minutes a day.
 */
internal class Simulation(
    private val arm: Arm,
    private val learner: SimulatedLearner,
    private val candidates: List<SenseCandidate>,
    private val materials: List<Material>,
    private val goal: GoalSpec,
    private val topicOrder: List<String>,
    private val bandError: Int = 0,
) {
    private val fsrs = Fsrs6()
    private val states = HashMap<String, SenseState>()
    private val targetsOf = materials.flatMap { material -> material.exerciseIds.map { it to material.targets } }.toMap()
    private val attempts = mutableListOf<Attempt>()
    private val reviewsDue = HashMap<String, ArrayDeque<Long>>()
    private var events = 0L
    private var sessions = 0
    private var themed = 0
    private var lastStudyDay: Long? = null
    private var estimatedBand = TierProbe.START_BAND

    private var day = 0
    private var used = 0
    private var budget = 0
    private var seconds = 0
    private var knownSeconds = 0
    private var reviewSeconds = 0
    private var inReview = false
    private var introduced = 0
    private var unnecessary = 0
    private val skippedKnown = HashSet<String>()

    private data class Attempt(val day: Long, val senseId: String, val correct: Boolean, val atMs: Long, val channel: Channel?)

    private val start = LocalDate.of(2027, 3, 1).toEpochDay()
    private val zone = "UTC"

    fun run(days: Int): Outcome {
        budget = learner.profile.minutesPerDay * 60
        var placed = arm != Arm.ADAPTIVE && arm != Arm.UNCHECKED
        for (index in 0 until days) {
            if (!learner.profile.studies(index)) continue
            day = index
            used = 0
            if (!placed) {
                placement()
                placed = true
            }
            while (used < budget) {
                val before = used
                lesson()
                if (used == before) break
                sessions++
                lastStudyDay = start + day
            }
        }
        return measure(days - 1 + TEST_DELAY)
    }

    private fun now(): Double = day + (9 * 3600 + used) / 86_400.0

    private fun nowMs(): Long = (start + day) * 86_400_000L + (9 * 3600 + used) * 1000L

    private fun input() = PlanInput(
        today = start + day,
        todayStartMs = StudyDay.startMillis(start + day, ZoneId.of(zone)),
        nowMs = nowMs(),
        states = states,
        candidates = candidates,
        durations = Durations(),
        estimatedBand = estimatedBand,
        seed = sessions.toLong(),
    )

    private fun lesson() {
        val remaining = budget - used
        val reviews = when (arm) {
            Arm.FIXED, Arm.FREQUENCY, Arm.TOPIC -> setDayReviews(remaining)
            else -> Planner.recovery(input(), remaining)
        }
        inReview = true
        reviews.forEach { execute(it) }
        inReview = false
        if (budget - used < LessonRules.MIN_BLOCK_SECONDS) return

        val input = input()
        val daysSinceLast = lastStudyDay?.let { start + day - it }
        val limit = LessonRules.newLimit(goal.metric, budget - used, daysSinceLast, Durations())
        val words = when (arm) {
            Arm.FIXED, Arm.SPACED -> inOrder(compareBy { it.order }, limit)
            Arm.FREQUENCY -> inOrder(compareBy<SenseCandidate> { it.band ?: TierProbe.START_BAND }.thenBy { it.order }, limit)
            Arm.TOPIC -> inOrder(compareBy<SenseCandidate> { topicOrder.indexOf(it.topic) }.thenBy { it.order }, limit)
            Arm.UNCHECKED, Arm.ADAPTIVE -> {
                val theme = Planner.chooseTheme(candidates, states, topicStats(), themed++)
                val gaps = if (arm == Arm.UNCHECKED) {
                    emptyList()
                } else {
                    Planner.untaughtGaps(input.copy(theme = theme), limit).map { it.senseId }
                }
                val chosen = Planner.probeCandidates(input.copy(theme = theme), limit - gaps.size, gaps.toSet()).map { it.senseId }
                if (arm == Arm.UNCHECKED) chosen else checked(gaps, chosen, theme)
            }
        }
        val selected = words.take(LessonRules.teachNow(words.size, budget - used, Durations()))
        if (selected.isEmpty()) return
        val wanted = selected.toSet()
        val lessonMaterials = materials.filter { material -> material.targets.any(wanted::contains) }
        Planner.instruction(input(), selected, lessonMaterials, (budget - used).coerceAtLeast(0)).forEach { execute(it) }
    }

    private fun inOrder(order: Comparator<SenseCandidate>, limit: Int): List<String> =
        candidates.filter { states[it.senseId]?.instructedAtMs == null }.sortedWith(order).take(limit).map { it.senseId }

    /** Checks the chosen words, checks more if too few turn out to be gaps, and returns the gaps. */
    private fun checked(untaught: List<String>, chosen: List<String>, theme: String?): List<String> {
        var probed = untaught + chosen
        var rounds = 1
        Planner.probes(candidates.filter { it.senseId in chosen.toSet() }, states).forEach { execute(it) }
        while (true) {
            val gaps = probed.filter { LessonRules.isGap(states[it] ?: SenseState(it)) }
            val extra = LessonRules.moreChecks(gaps.size, rounds, used, budget, Durations())
            if (extra == 0) return gaps
            val more = Planner.probeCandidates(input().copy(theme = theme), extra, probed.toSet())
            if (more.isEmpty()) return gaps
            Planner.probes(more, states).forEach { execute(it) }
            probed = probed + more.map { it.senseId }
            rounds++
        }
    }

    private fun setDayReviews(limit: Int): List<PlannedStep> {
        val today = start + day
        val due = reviewsDue.filterValues { it.firstOrNull()?.let { first -> first <= today } == true }
            .keys.sortedBy { reviewsDue.getValue(it).first() }
        val steps = mutableListOf<PlannedStep>()
        var planned = 0
        for (id in due) {
            val pair = listOf(ExerciseType.MEANING_IN_CONTEXT, ExerciseType.DEFINITION_RECALL)
            planned += pair.sumOf { it.seconds }
            if (planned > limit) break
            reviewsDue.getValue(id).removeFirst()
            steps += pair.map { PlannedStep(StepKind.EXERCISE, Reason.DUE_REVIEW, Purpose.SCHEDULED_REVIEW, id, it) }
        }
        return Planner.interleave(steps)
    }

    /** The app's quick start: a short staircase over the bands, its answers kept as diagnostic evidence. */
    private fun placement() {
        var probe = TierProbe()
        val asked = HashSet<String>()
        val random = Random(learner.profile.name.hashCode())
        while (!probe.finished && used < budget) {
            val type = if (probe.answered % 2 == 0) ExerciseType.MEANING_IN_CONTEXT else ExerciseType.DEFINITION_RECALL
            val band = probe.tier(checkNotNull(type.channel)).band
            val pool = candidates.filter { (it.band ?: TierProbe.START_BAND) == band && it.senseId !in asked }
            if (pool.isEmpty()) break
            val candidate = pool[random.nextInt(pool.size)]
            asked += candidate.senseId
            val step = PlannedStep(StepKind.PROBE, Reason.PLACEMENT, Purpose.DIAGNOSTIC, candidate.senseId, type)
            val result = execute(step) ?: break
            probe = probe.record(type.channel ?: Channel.PRODUCTIVE, result, candidate.topic)
        }
        estimatedBand = (probe.estimatedBand() + bandError).coerceIn(TierProbe.MIN_BAND, TierProbe.MAX_BAND)
    }

    /** Carries out one step if the day's time allows; returns the result of a graded answer. */
    private fun execute(step: PlannedStep): AnswerResult? {
        val cost = when (step.kind) {
            StepKind.STUDY -> Durations.STUDY_SECONDS
            StepKind.CHECKPOINT -> 0
            else -> Durations().of(step.type)
        }
        if (cost == 0 || used + cost > budget) return null
        val id = step.senseId
        val touched = listOfNotNull(id) + step.targets
        seconds += cost
        if (touched.isNotEmpty() && touched.all { it in learner.knownProductive }) knownSeconds += cost
        if (inReview) reviewSeconds += cost
        used += cost
        val type = step.type
        when {
            step.kind == StepKind.STUDY && id != null -> introduce(id)
            step.kind == StepKind.PRODUCTION -> step.targets.forEach { learner.meet(it, productive = true, now()) }
            type == ExerciseType.MATCHING -> step.targets.forEach { learner.meet(it, productive = false, now()) }
            id != null && type != null -> return answer(step, id, type)
            else -> targetsOf[step.exerciseId].orEmpty().forEach { learner.meet(it, productive = false, now()) }
        }
        return null
    }

    private fun introduce(id: String) {
        if (states[id]?.instructedAtMs == null) {
            introduced++
            if (id in learner.knownProductive) unnecessary++
            val today = start + day
            reviewsDue[id] = ArrayDeque(SET_DAYS.map { today + it })
        }
        apply(id) { eventId, at ->
            SenseIntroduced(1, eventId, "sim", "sim", events, at, zone, 0, id)
        }
        learner.study(id, now())
    }

    private fun answer(step: PlannedStep, id: String, type: ExerciseType): AnswerResult {
        val result = if (learner.answer(id, type, now())) AnswerResult.CORRECT else AnswerResult.INCORRECT
        if (step.purpose == Purpose.DIAGNOSTIC && result == AnswerResult.CORRECT && id in learner.knownProductive &&
            type.channel == Channel.PRODUCTIVE
        ) {
            skippedKnown += id
        }
        val counts = step.purpose != Purpose.PRACTICE
        val before = states[id] ?: SenseState(id)
        apply(id) { eventId, at ->
            AnswerRecorded(
                eventId = eventId, learnerId = "sim", originId = "sim", originSeq = events, occurredAtUtcMs = at,
                studyZone = zone, offsetMinutes = 0, senseId = id, questionId = "$id.${type.code}",
                opportunityId = type.channel?.let(before::opportunityId), channel = type.channel, exercise = type.code,
                purpose = step.purpose, activeMs = Durations().of(type) * 1000L, result = result,
                rating = ratingFor(result, counts), schedulerConfig = SchedulerConfig.idFor(goal.retention),
                stemId = eventId, skill = type.skill,
            )
        }
        if (LessonRules.measuresKnowledge(type.channel, step.purpose, result, independent = true, attemptIndex = 1)) {
            attempts += Attempt(start + day, id, result == AnswerResult.CORRECT, nowMs(), type.channel)
        }
        return result
    }

    private fun apply(id: String, event: (String, Long) -> LearningEvent) {
        events++
        states[id] = SenseReducer.apply(states[id] ?: SenseState(id), event("sim-$events", nowMs()), fsrs, zone = zone)
    }

    private val topicOfSense = candidates.associate { it.senseId to it.topic }
    private val bandOfSense = candidates.associate { it.senseId to it.band }

    private fun topicStats(): Map<String, TopicStat> {
        val since = start + day - 30
        return LessonRules.topicStats(
            attempts.filter { it.day >= since }.map {
                TopicAnswer(it.senseId, topicOfSense.getValue(it.senseId), it.correct, it.atMs, it.channel, bandOfSense[it.senseId])
            },
            states.values.filter { it.instructedAtMs != null }.map { topicOfSense.getValue(it.senseId) },
        )
    }

    private fun measure(testDay: Int): Outcome {
        val at = testDay + 0.4
        val weak = learner.profile.topicOffsets.filterValues { it < 0 }.keys
        var productive = 0.0
        var receptive = 0.0
        var weakGain = 0.0
        for (candidate in candidates) {
            val id = candidate.senseId
            if (id !in learner.knownProductive) {
                val recall = learner.recall(id, Channel.PRODUCTIVE, at)
                productive += recall
                if (candidate.topic in weak) weakGain += recall
            }
            if (id !in learner.knownReceptive) receptive += learner.recall(id, Channel.RECEPTIVE, at)
        }
        val retained = states.values.filter { it.lifecycle == Lifecycle.RETAINED }
        return Outcome(
            hours = seconds / 3600.0,
            introduced = introduced,
            unnecessary = unnecessary,
            skippedKnown = skippedKnown.size,
            knownShare = if (seconds == 0) 0.0 else knownSeconds.toDouble() / seconds,
            reviewShare = if (seconds == 0) 0.0 else reviewSeconds.toDouble() / seconds,
            productive = productive,
            receptive = receptive,
            weakTopics = weakGain,
            retained = retained.size,
            retainedRecall = if (retained.isEmpty()) Double.NaN else {
                retained.sumOf { learner.recall(it.senseId, Channel.PRODUCTIVE, at) } / retained.size
            },
        )
    }

    companion object {
        const val TEST_DELAY = 7
        private val SET_DAYS = listOf(1L, 3L, 7L, 14L, 30L)
    }
}
