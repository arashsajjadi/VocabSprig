package com.arashsajjadi.vocabsprig.learning

import com.arashsajjadi.vocabsprig.exercises.ExerciseType
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.random.Random

/** A sense the learner could be taught for the current goal. */
data class SenseCandidate(
    val senseId: String,
    /** Source-supported frequency band 1 (common) to 5 (rare), or null when unknown. Not a test level. */
    val band: Int?,
    /** Fit with the goal profile; higher is better. */
    val relevance: Int,
    /** Position in the chosen collection or catalogue order. */
    val order: Int,
    val topic: String,
    /** Synonyms and other senses of the same word, taught apart: similar words interfere and give answers away. */
    val related: Set<String> = emptySet(),
)

@Serializable
enum class StepKind { PROBE, STUDY, EXERCISE, PRODUCTION, CHECKPOINT }

/** Shown when the learner asks why an item is in the session. */
@Serializable
enum class Reason {
    DUE_REVIEW, OVERDUE, REVALIDATE_LAPSE, DELAYED_CHECK, CHECK_WHAT_YOU_KNOW, CHECK_YOUR_CLAIM,
    NEW_TO_YOU, PRACTISE_NEW_WORD, READ_IN_CONTEXT, LISTEN_IN_CONTEXT, USE_IT, PRODUCE, VERIFY, PLACEMENT, WEEKLY_CHECK,
    PRACTISE_DIFFICULT, PRACTISE_SKILL, PRACTISE_CHOSEN, PRACTISE_TASK, RELEARN,
}

@Serializable
data class PlannedStep(
    val kind: StepKind,
    val reason: Reason,
    val purpose: Purpose,
    val senseId: String? = null,
    val type: ExerciseType? = null,
    /** A specific packaged item (passage question or task); otherwise the session picks a fresh one. */
    val exerciseId: String? = null,
    val targets: List<String> = emptyList(),
    /** For a checkpoint: the length of the lesson and the list it draws from, as the learner chose them. */
    val lessonSeconds: Int? = null,
    val collectionId: String? = null,
)

data class TopicStat(
    val attempts: Int = 0,
    val correct: Int = 0,
    val introduced: Int = 0,
    val lastStudiedDay: Long = 0,
    /** The success rate allowing for how hard the questions were, when it was measured that way. */
    val comparable: Double? = null,
) {
    val accuracy: Double get() = comparable ?: if (attempts == 0) 0.0 else correct.toDouble() / attempts
}

/** A reading or listening passage, or a production task, that can carry a group of new words. */
data class Material(val exerciseIds: List<String>, val targets: Set<String>, val kind: Kind, val types: List<ExerciseType>) {
    enum class Kind { READING, LISTENING, TASK }
}

/** Median active seconds per exercise type, falling back to cold-start estimates. */
class Durations(samples: Map<ExerciseType, List<Long>> = emptyMap()) {
    private val medians: Map<ExerciseType, Int> = samples
        .filterValues { it.size >= MIN_SAMPLES }
        .mapValues { (_, values) -> (values.sorted()[values.size / 2] / 1000).toInt().coerceIn(3, 900) }

    fun of(type: ExerciseType?): Int = if (type == null) STUDY_SECONDS else medians[type] ?: type.seconds

    companion object {
        const val STUDY_SECONDS = 45
        private const val MIN_SAMPLES = 3
    }
}

data class PlanInput(
    val today: Long,
    /** First instant of [today] in the goal zone. */
    val todayStartMs: Long,
    val nowMs: Long,
    val states: Map<String, SenseState>,
    val candidates: List<SenseCandidate>,
    val durations: Durations = Durations(),
    val estimatedBand: Int = TierProbe.START_BAND,
    val theme: String? = null,
    val originalOrder: Boolean = false,
    val seed: Long = 0,
    /** Words owed a week-later check with no unseen prompt left, so none is planned for them. */
    val delayedExhausted: Set<String> = emptySet(),
)

/**
 * Deterministic session planning (section 07): due recovery first, then checks of possible new words,
 * instruction for the gaps found, interleaved retrieval, guided use, independent production and a final
 * check. Every choice is explainable through [Reason].
 */
object Planner {
    const val MIN_NEW = 5
    const val MAX_NEW = 10
    const val MIN_MATCH = 3
    const val MAX_MATCH = 5
    private const val EXPOSURE_WAIT_MS = 24L * 60 * 60 * 1000
    private const val WEAK_ATTEMPTS = 8
    private const val WEAK_ACCURACY = 0.7

    /** Due reviews, lapses waiting for revalidation and delayed checks, within the time budget. */
    /** A meaning seen in the last day is still in short-term memory, so no check can measure it yet. */
    private fun seenWithin(state: SenseState, nowMs: Long): Boolean {
        val exposed = state.exposedAtMs ?: return false
        return nowMs - exposed < EXPOSURE_WAIT_MS
    }

    fun recovery(input: PlanInput, budgetSeconds: Int): List<PlannedStep> {
        data class Due(val senseId: String, val channel: Channel, val overdue: Long, val lapsed: Boolean, val delayed: Boolean)

        val due = mutableListOf<Due>()
        for (state in input.states.values) {
            val instructedAt = state.instructedAtMs ?: continue
            val delayedReady = !state.delayedFreshSuccess && input.nowMs - instructedAt >= SenseReducer.DELAY_MS &&
                state.senseId !in input.delayedExhausted && !seenWithin(state, input.nowMs)
            val lapsed = state.lifecycle == Lifecycle.LAPSED || state.lifecycle == Lifecycle.RELEARNING
            if (lapsed) {
                val channel = state.lapsedChannel ?: Channel.PRODUCTIVE
                if (input.today > (state.lapsedDay ?: input.today)) {
                    due += Due(state.senseId, channel, input.today - (state.lapsedDay ?: input.today), true, false)
                }
                continue
            }
            val channels = state.memory.filterValues { it.dueDay <= input.today }.keys
            for (channel in channels) {
                val overdue = input.today - state.memory.getValue(channel).dueDay
                due += Due(state.senseId, channel, overdue, false, delayedReady && channel == Channel.PRODUCTIVE)
            }
            // A delayed check is worth scheduling even when the productive track is not yet due.
            if (delayedReady && Channel.PRODUCTIVE !in channels && state.lastEventAtMs < input.todayStartMs) {
                due += Due(state.senseId, Channel.PRODUCTIVE, 0, false, true)
            }
            // Taught but not yet recalled in a way that schedules, for example after a lesson stopped early or a
            // miss that turned the rest into practice: its first typed recall is due from the next day.
            val introduced = state.introducedDay
            if (!delayedReady && Channel.PRODUCTIVE !in state.memory && introduced != null && introduced < input.today) {
                due += Due(state.senseId, Channel.PRODUCTIVE, input.today - introduced - 1, false, false)
            }
        }
        val ordered = due.sortedWith(
            compareByDescending<Due> { it.lapsed }.thenByDescending { it.delayed }
                .thenByDescending { it.overdue }.thenBy { it.senseId }.thenBy { it.channel },
        )
        var seconds = 0
        val steps = mutableListOf<PlannedStep>()
        for (item in ordered) {
            val reps = input.states.getValue(item.senseId).memory[item.channel]?.reps ?: 0
            val type = when {
                item.delayed -> ExerciseType.DELAYED_RECALL
                item.channel == Channel.RECEPTIVE ->
                    if (reps % 2 == 0) ExerciseType.MEANING_IN_CONTEXT else ExerciseType.LISTEN_AND_CHOOSE
                else -> if (reps % 2 == 0) ExerciseType.CLOZE else ExerciseType.DEFINITION_RECALL
            }
            seconds += input.durations.of(type)
            if (seconds > budgetSeconds && steps.isNotEmpty()) break
            steps += PlannedStep(
                kind = StepKind.EXERCISE,
                reason = when {
                    item.lapsed -> Reason.REVALIDATE_LAPSE
                    item.delayed -> Reason.DELAYED_CHECK
                    item.overdue > 0 -> Reason.OVERDUE
                    else -> Reason.DUE_REVIEW
                },
                purpose = if (item.delayed) Purpose.DELAYED_CHECK else Purpose.SCHEDULED_REVIEW,
                senseId = item.senseId,
                type = type,
            )
        }
        return interleave(steps)
    }

    /** New candidates whose knowledge is unknown, best first, with at most one stretch word. */
    fun probeCandidates(input: PlanInput, count: Int, exclude: Set<String> = emptySet()): List<SenseCandidate> {
        val eligible = input.candidates.filter { candidate ->
            if (candidate.senseId in exclude) return@filter false
            val state = input.states[candidate.senseId] ?: return@filter true
            state.instructedAtMs == null && state.memory.isEmpty() &&
                (state.blindCheckPending || state.origin == Origin.UNKNOWN) &&
                !seenWithin(state, input.nowMs)
        }
        val chosen = mutableListOf<SenseCandidate>()
        var stretch = 0
        for (candidate in ranked(input, eligible)) {
            if (chosen.size == count) break
            if (tooClose(input, candidate, chosen, exclude)) continue
            val isStretch = (candidate.band ?: input.estimatedBand) > input.estimatedBand + 1
            if (isStretch && !input.originalOrder && ++stretch > 1) continue
            chosen += candidate
        }
        return chosen
    }

    /**
     * Words a check has shown the learner does not know but no lesson has taught yet, for example because
     * the session ended first. They are taught before anything new is checked.
     */
    fun untaughtGaps(input: PlanInput, count: Int): List<SenseCandidate> {
        val gaps = input.candidates.filter { candidate ->
            val state = input.states[candidate.senseId]
            state != null && !state.blindCheckPending && LessonRules.isGap(state)
        }
        val chosen = mutableListOf<SenseCandidate>()
        for (candidate in ranked(input, gaps)) {
            if (chosen.size == count) break
            if (!tooClose(input, candidate, chosen)) chosen += candidate
        }
        return chosen
    }

    /**
     * A word related to one already in the lesson waits for a later one. A collection studied in its own order
     * keeps that order.
     */
    private fun tooClose(
        input: PlanInput,
        candidate: SenseCandidate,
        chosen: List<SenseCandidate>,
        taken: Set<String> = emptySet(),
    ): Boolean = !input.originalOrder &&
        candidate.related.any { other -> other in taken || chosen.any { it.senseId == other } }

    /** Claims to check first, then the theme, then fit with the goal and level (or the collection's order). */
    private fun ranked(input: PlanInput, candidates: List<SenseCandidate>): List<SenseCandidate> {
        val ranking = compareByDescending<SenseCandidate> { input.states[it.senseId]?.blindCheckPending == true }
            .thenByDescending { input.theme != null && it.topic == input.theme }
        val order = if (input.originalOrder) {
            ranking.thenBy { it.order }
        } else {
            ranking.thenByDescending { it.relevance }
                .thenBy { bandDistance(it.band, input.estimatedBand) }
                .thenBy { it.order }
        }
        return candidates.sortedWith(order)
    }

    fun probes(candidates: List<SenseCandidate>, states: Map<String, SenseState>): List<PlannedStep> =
        candidates.map {
            PlannedStep(
                kind = StepKind.PROBE,
                reason = if (states[it.senseId]?.blindCheckPending == true) Reason.CHECK_YOUR_CLAIM else Reason.CHECK_WHAT_YOU_KNOW,
                purpose = Purpose.DIAGNOSTIC,
                senseId = it.senseId,
                type = ExerciseType.DEFINITION_RECALL,
            )
        }

    /**
     * Teaching for the confirmed gaps: study cards, a passage and an audio question that use them,
     * interleaved recognition and recall, guided use, one independent production and a final check.
     */
    fun instruction(
        input: PlanInput,
        gaps: List<String>,
        materials: List<Material>,
        budgetSeconds: Int,
    ): List<PlannedStep> {
        if (gaps.isEmpty()) return emptyList()
        val random = Random(input.seed)
        val steps = mutableListOf<PlannedStep>()
        var seconds = 0
        fun add(step: PlannedStep) {
            steps += step
            seconds += if (step.kind == StepKind.STUDY) Durations.STUDY_SECONDS else input.durations.of(step.type)
        }
        gaps.forEach { add(PlannedStep(StepKind.STUDY, Reason.NEW_TO_YOU, Purpose.PRACTICE, senseId = it)) }

        val targetSet = gaps.toSet()
        fun best(kind: Material.Kind) = materials.filter { it.kind == kind && it.targets.count(targetSet::contains) >= 2 }
            .maxByOrNull { material -> material.targets.count(targetSet::contains) }

        // Core retrieval always fits; enrichment is added while time remains.
        val core = gaps.size * (input.durations.of(ExerciseType.MEANING_IN_CONTEXT) +
            input.durations.of(ExerciseType.CLOZE) + input.durations.of(ExerciseType.DEFINITION_RECALL))
        val spare = budgetSeconds - seconds - core

        var used = 0
        best(Material.Kind.READING)?.let { reading ->
            val cost = reading.types.sumOf { input.durations.of(it) }
            if (cost <= spare - used) {
                used += cost
                reading.exerciseIds.zip(reading.types).forEach { (id, type) ->
                    add(PlannedStep(StepKind.EXERCISE, Reason.READ_IN_CONTEXT, Purpose.LEARNING, type = type, exerciseId = id))
                }
            }
        }
        best(Material.Kind.LISTENING)?.let { listening ->
            val question = listening.exerciseIds.zip(listening.types).firstOrNull { it.second == ExerciseType.READING_COMPREHENSION }
            if (question != null && input.durations.of(question.second) <= spare - used) {
                used += input.durations.of(question.second)
                add(PlannedStep(StepKind.EXERCISE, Reason.LISTEN_IN_CONTEXT, Purpose.LEARNING, type = question.second, exerciseId = question.first))
            }
        }

        // One light first pass that links the new words to meanings, before they are tested one by one.
        if (gaps.size >= MIN_MATCH && input.durations.of(ExerciseType.MATCHING) <= spare - used) {
            used += input.durations.of(ExerciseType.MATCHING)
            add(PlannedStep(StepKind.EXERCISE, Reason.PRACTISE_NEW_WORD, Purpose.PRACTICE, type = ExerciseType.MATCHING,
                targets = gaps.take(MAX_MATCH)))
        }

        fun round(type: ExerciseType) = gaps.shuffled(random).map {
            PlannedStep(StepKind.EXERCISE, Reason.PRACTISE_NEW_WORD, Purpose.LEARNING, senseId = it, type = type)
        }
        interleave(round(ExerciseType.MEANING_IN_CONTEXT) + round(ExerciseType.CLOZE)).forEach(::add)

        val guided = listOf(
            ExerciseType.SENTENCE_BUILDING, ExerciseType.COLLOCATION,
            ExerciseType.ERROR_CORRECTION, ExerciseType.WORD_FORMATION,
        )
        // The starting format rotates from lesson to lesson, so each one gets its turn.
        val first = random.nextInt(guided.size)
        for ((index, senseId) in gaps.take(3).withIndex()) {
            val type = guided[(first + index) % guided.size]
            if (input.durations.of(type) > spare - used) break
            used += input.durations.of(type)
            add(PlannedStep(StepKind.EXERCISE, Reason.USE_IT, Purpose.PRACTICE, senseId = senseId, type = type))
        }

        val task = materials.filter { it.kind == Material.Kind.TASK && it.targets.any(targetSet::contains) }
            .maxByOrNull { it.targets.count(targetSet::contains) }
        val longTask = task?.let {
            PlannedStep(StepKind.PRODUCTION, Reason.PRODUCE, Purpose.PRACTICE, type = it.types.first(),
                exerciseId = it.exerciseIds.first(), targets = it.targets.filter(targetSet::contains))
        }
        val sentence = PlannedStep(StepKind.PRODUCTION, Reason.PRODUCE, Purpose.PRACTICE, senseId = gaps.first(),
            type = ExerciseType.ORIGINAL_SENTENCE, targets = listOf(gaps.first()))
        // A task too long for the time left gives way to one sentence of the learner's own.
        listOfNotNull(longTask, sentence).firstOrNull { input.durations.of(it.type) <= spare - used }?.let {
            used += input.durations.of(it.type)
            add(it)
        }

        gaps.shuffled(random).forEach {
            add(PlannedStep(StepKind.EXERCISE, Reason.VERIFY, Purpose.LEARNING, senseId = it, type = ExerciseType.DEFINITION_RECALL))
        }
        return steps
    }

    /**
     * Which theme the next new block should use. Weak areas need real evidence (eight recent first
     * attempts); every fifth choice checks an area that has not been assessed lately.
     */
    fun chooseTheme(
        candidates: List<SenseCandidate>,
        states: Map<String, SenseState>,
        stats: Map<String, TopicStat>,
        selection: Int,
    ): String? {
        val open = candidates.filter { states[it.senseId]?.instructedAtMs == null && (states[it.senseId]?.origin ?: Origin.UNKNOWN) == Origin.UNKNOWN }
        val byTopic = open.groupBy { it.topic }.filterValues { it.size >= MIN_NEW }
        if (byTopic.isEmpty()) return open.firstOrNull()?.topic
        if (selection % 5 == 4) {
            return byTopic.keys.minWith(compareBy<String> { stats[it]?.attempts ?: 0 }.thenBy { it })
        }
        val weak = byTopic.keys.filter { (stats[it]?.attempts ?: 0) >= WEAK_ATTEMPTS && stats.getValue(it).accuracy < WEAK_ACCURACY }
        if (weak.isNotEmpty()) return weak.minWith(compareBy<String> { stats.getValue(it).accuracy }.thenBy { it })
        return byTopic.keys.minWith(
            compareBy<String> { stats[it]?.introduced ?: 0 }
                .thenByDescending { topic -> byTopic.getValue(topic).sumOf { it.relevance } }
                .thenBy { it },
        )
    }

    /** Reorders so two consecutive items never test the same sense when another is available. */
    fun interleave(steps: List<PlannedStep>): List<PlannedStep> {
        val queue = ArrayDeque(steps)
        val result = mutableListOf<PlannedStep>()
        while (queue.isNotEmpty()) {
            val previous = result.lastOrNull()?.senseId
            val index = queue.indexOfFirst { it.senseId == null || it.senseId != previous }.takeIf { it >= 0 } ?: 0
            result += queue.removeAt(index)
        }
        return result
    }

    private fun bandDistance(band: Int?, estimate: Int): Int =
        // Prefer words at or just above the estimate; far easier words are the least useful new targets.
        if (band == null) 1 else abs(band - (estimate + 1)).coerceAtMost(abs(band - estimate))
}
