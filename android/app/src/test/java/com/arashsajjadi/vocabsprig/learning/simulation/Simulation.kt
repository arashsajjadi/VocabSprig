package com.arashsajjadi.vocabsprig.learning.simulation

import com.arashsajjadi.vocabsprig.exercises.ExerciseType
import com.arashsajjadi.vocabsprig.learning.AnswerRecorded
import com.arashsajjadi.vocabsprig.learning.AnswerResult
import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.Durations
import com.arashsajjadi.vocabsprig.learning.Fsrs6
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.KnowledgeClaimed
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
import com.arashsajjadi.vocabsprig.learning.SenseExposed
import com.arashsajjadi.vocabsprig.learning.SenseIntroduced
import com.arashsajjadi.vocabsprig.learning.SenseReducer
import com.arashsajjadi.vocabsprig.learning.SenseState
import com.arashsajjadi.vocabsprig.learning.StepKind
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.learning.ProbeOutcome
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
    ASK_FIRST("Typed check before teaching (version 0.1.0-alpha.1)"),
    ADAPTIVE("Teach first, check recognised words later (the app)"),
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
    /** Share of credited words that would more likely than not fail to be produced. */
    val falseRetained: Double,
    /** Share of typed answers that counted and were right. */
    val recallSuccess: Double,
    /** Mean number of reviews still due when a study day ended. */
    val backlog: Double,
    /** Topics with at least one word taught. */
    val topics: Int,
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
    /** Where the current session is cut off, at or before the day's budget. */
    private var cutoff = 0
    private var seconds = 0
    private var knownSeconds = 0
    private var reviewSeconds = 0
    private var inReview = false
    private var introduced = 0
    private var unnecessary = 0
    private val skippedKnown = HashSet<String>()
    /** Claimed on their card in the current lesson, so nothing more is asked about them. */
    private val claimedNow = HashSet<String>()
    private val backlogs = mutableListOf<Int>()
    private var recalls = 0
    private var recalled = 0

    private data class Attempt(val day: Long, val senseId: String, val correct: Boolean, val atMs: Long, val channel: Channel?)

    private val start = LocalDate.of(2027, 3, 1).toEpochDay()
    private val zone = "UTC"

    fun run(days: Int): Outcome {
        budget = learner.profile.minutesPerDay * 60
        var placed = arm != Arm.ADAPTIVE && arm != Arm.ASK_FIRST
        for (index in 0 until days) {
            if (!learner.profile.studies(index)) continue
            day = index
            used = 0
            if (!placed) {
                cutoff = budget
                placement()
                placed = true
            }
            while (used < budget) {
                val before = used
                cutoff = minOf(budget, used + (learner.profile.sessionMinutes ?: learner.profile.minutesPerDay) * 60)
                lesson()
                if (used == before) break
                sessions++
                lastStudyDay = start + day
            }
            backlogs += Planner.recovery(input(), Int.MAX_VALUE).size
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

    /** The opening of a session as the app plans it: reviews, recall checks, then new words. */
    private fun lesson() {
        claimedNow.clear()
        val reviews = when (arm) {
            Arm.FIXED, Arm.FREQUENCY, Arm.TOPIC -> setDayReviews(budget - used)
            else -> Planner.recovery(input(), budget - used)
        }
        inReview = true
        reviews.forEach { execute(it) }
        inReview = false
        if (arm == Arm.ADAPTIVE) verify()
        if (budget - used < LessonRules.MIN_BLOCK_SECONDS) return

        val daysSinceLast = lastStudyDay?.let { start + day - it }
        val limit = LessonRules.newWords(budget - used, Durations(), daysSinceLast, recentAccuracy())
        val selected = when (arm) {
            Arm.FIXED, Arm.SPACED -> inOrder(compareBy { it.order }, limit)
            Arm.FREQUENCY -> inOrder(compareBy<SenseCandidate> { it.band ?: TierProbe.START_BAND }.thenBy { it.order }, limit)
            Arm.TOPIC -> inOrder(compareBy<SenseCandidate> { topicOrder.indexOf(it.topic) }.thenBy { it.order }, limit)
            Arm.ASK_FIRST -> askedFirst(limit)
            Arm.ADAPTIVE -> {
                val input = input().copy(theme = Planner.chooseTheme(candidates, states, topicStats(), themed++))
                val gaps = Planner.untaughtGaps(input, limit).map { it.senseId }
                gaps + Planner.newCandidates(input, limit - gaps.size, gaps.toSet()).map { it.senseId }
            }
        }
        if (selected.isEmpty()) return
        val wanted = selected.toSet()
        val lessonMaterials = materials.filter { material -> material.targets.any(wanted::contains) }
        Planner.instruction(input(), selected, lessonMaterials, (budget - used).coerceAtLeast(0)).forEach { execute(it) }
    }

    /** Recall of words recognised or claimed earlier; a miss is taught at once. */
    private fun verify() {
        val affordable = (budget - used) / Durations().of(ExerciseType.CLOZE)
        Planner.verifications(input(), minOf(LessonRules.VERIFICATIONS, affordable)).forEach { check ->
            val id = checkNotNull(check.senseId)
            val result = execute(check) ?: return@forEach
            if (result == AnswerResult.CORRECT) {
                if (id in learner.knownProductive) skippedKnown += id
            } else {
                execute(PlannedStep(StepKind.STUDY, Reason.NEW_TO_YOU, Purpose.PRACTICE, id))
                execute(
                    PlannedStep(StepKind.EXERCISE, Reason.PRACTISE_NEW_WORD, Purpose.PRACTICE, id, ExerciseType.CLOZE, guided = true),
                )
            }
        }
    }

    /** The earlier design: every new word is first asked for as typed recall, and only the misses are taught. */
    private fun askedFirst(limit: Int): List<String> {
        val theme = Planner.chooseTheme(candidates, states, topicStats(), themed++)
        var gaps = Planner.untaughtGaps(input().copy(theme = theme), limit).map { it.senseId }
        val asked = gaps.toMutableSet()
        var rounds = 0
        while (gaps.size < limit && rounds < 2) {
            val more = Planner.newCandidates(input().copy(theme = theme), limit - gaps.size, asked)
            if (more.isEmpty()) break
            for (candidate in more) {
                val id = candidate.senseId
                asked += id
                val check = PlannedStep(StepKind.PROBE, Reason.CHECK_WHAT_YOU_KNOW, Purpose.DIAGNOSTIC, id, ExerciseType.DEFINITION_RECALL)
                if (execute(check) == AnswerResult.CORRECT && id in learner.knownProductive) skippedKnown += id
            }
            gaps = asked.filter { LessonRules.isGap(states[it] ?: SenseState(it)) }
            rounds++
        }
        return gaps.take(limit)
    }

    private fun recentAccuracy(): Double? {
        val since = start + day - 14
        val recent = attempts.filter { it.day >= since && it.channel == Channel.PRODUCTIVE }
        return recent.takeIf { it.size >= 10 }?.let { list -> list.count { it.correct }.toDouble() / list.size }
    }

    private fun inOrder(order: Comparator<SenseCandidate>, limit: Int): List<String> =
        candidates.filter { states[it.senseId]?.instructedAtMs == null }.sortedWith(order).take(limit).map { it.senseId }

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

    /** The app's optional level check: one definition and four words, its answers kept as diagnostic evidence. */
    private fun placement() {
        var probe = TierProbe()
        val asked = HashSet<String>()
        val random = Random(learner.profile.name.hashCode())
        while (!probe.finished && used < budget) {
            val band = probe.receptive.band
            val pool = candidates.filter { (it.band ?: TierProbe.START_BAND) == band && it.senseId !in asked }
            if (pool.isEmpty()) break
            val candidate = pool[random.nextInt(pool.size)]
            asked += candidate.senseId
            val step = PlannedStep(StepKind.PROBE, Reason.PLACEMENT, Purpose.DIAGNOSTIC, candidate.senseId, ExerciseType.WORD_CHOICE)
            val outcome = when (execute(step) ?: break) {
                AnswerResult.CORRECT -> ProbeOutcome.CORRECT
                AnswerResult.INCORRECT -> ProbeOutcome.WRONG
                AnswerResult.DONT_KNOW -> ProbeOutcome.DONT_KNOW
                else -> ProbeOutcome.SKIPPED
            }
            probe = probe.record(outcome, band, candidate.topic)
        }
        val suggested = probe.suggestedBand() ?: TierProbe.START_BAND
        estimatedBand = (suggested + bandError).coerceIn(TierProbe.MIN_BAND, TierProbe.MAX_BAND)
    }

    /** Carries out one step if the session's time allows; returns the result of a graded answer. */
    private fun execute(step: PlannedStep): AnswerResult? {
        val id = step.senseId
        if (id != null && id in claimedNow) return null
        // A card answered with "I already know this" takes a glance, not a study.
        val claimed = arm == Arm.ADAPTIVE && step.kind == StepKind.STUDY && id != null &&
            states[id]?.blindCheckPending != true && learner.claims(id)
        val cost = when {
            claimed -> CLAIM_SECONDS
            step.kind == StepKind.CHECKPOINT -> 0
            else -> Durations().ofStep(step)
        }
        if (cost == 0 || used + cost > cutoff) return null
        val touched = listOfNotNull(id) + step.targets
        seconds += cost
        if (touched.isNotEmpty() && touched.all { it in learner.knownProductive }) knownSeconds += cost
        if (inReview) reviewSeconds += cost
        used += cost
        // Recall with the choices shown is closer to picking than to producing.
        val type = if (step.guided) ExerciseType.WORD_CHOICE else step.type
        when {
            claimed -> claim(checkNotNull(id))
            step.kind == StepKind.STUDY && id != null -> introduce(id)
            step.kind == StepKind.PRODUCTION -> step.targets.forEach { learner.meet(it, productive = true, now()) }
            type == ExerciseType.MATCHING -> step.targets.forEach { learner.meet(it, productive = false, now()) }
            id != null && type != null -> return answer(step, id, type)
            else -> targetsOf[step.exerciseId].orEmpty().forEach { learner.meet(it, productive = false, now()) }
        }
        return null
    }

    private fun claim(id: String) {
        claimedNow += id
        apply(id) { eventId, at -> SenseExposed(1, eventId, "sim", "sim", events, at, zone, 0, id) }
        apply(id) { eventId, at -> KnowledgeClaimed(1, eventId, "sim", "sim", events, at, zone, 0, id) }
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
        if (type.channel == Channel.PRODUCTIVE && step.purpose != Purpose.PRACTICE && step.purpose != Purpose.DIAGNOSTIC) {
            recalls++
            if (result == AnswerResult.CORRECT) recalled++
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
            falseRetained = if (retained.isEmpty()) Double.NaN else {
                retained.count { learner.recall(it.senseId, Channel.PRODUCTIVE, at) < 0.5 }.toDouble() / retained.size
            },
            recallSuccess = if (recalls == 0) Double.NaN else recalled.toDouble() / recalls,
            backlog = if (backlogs.isEmpty()) 0.0 else backlogs.average(),
            topics = states.values.filter { it.instructedAtMs != null }.mapTo(mutableSetOf()) { topicOfSense[it.senseId] }.size,
        )
    }

    companion object {
        const val TEST_DELAY = 7
        private const val CLAIM_SECONDS = 10
        private val SET_DAYS = listOf(1L, 3L, 7L, 14L, 30L)
    }
}
