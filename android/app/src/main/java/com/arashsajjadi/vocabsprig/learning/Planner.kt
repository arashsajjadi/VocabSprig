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
    /** Supported recall: the words to choose from are shown. It is practice, never evidence. */
    val guided: Boolean = false,
    /** A check of a word not yet taught: the meaning and first letters are shown, so one answer fits. */
    val cue: Boolean = false,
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

/** Median active seconds per exercise type, and per study card as null, falling back to cold-start estimates. */
class Durations(samples: Map<ExerciseType, List<Long>> = emptyMap()) {
    private val medians: Map<ExerciseType, Int> = samples
        .filterValues { it.size >= MIN_SAMPLES }
        .mapValues { (_, values) -> (values.sorted()[values.size / 2] / 1000).toInt().coerceIn(3, 900) }

    fun of(type: ExerciseType?): Int = if (type == null) STUDY_SECONDS else medians[type] ?: type.seconds

    /** Recall with the choices shown is a tap, like picking a word out. */
    fun ofStep(step: PlannedStep): Int = when {
        step.kind == StepKind.STUDY -> of(null)
        step.guided -> of(ExerciseType.WORD_CHOICE)
        else -> of(step.type)
    }

    companion object {
        const val STUDY_SECONDS = 30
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
 * Deterministic session planning: due recovery first, then recall of words recognised or claimed earlier,
 * then new words taught from introduction to independent recall. Nothing is asked about before it has been
 * introduced, unless one of four words can answer it. Every choice is explainable through [Reason].
 */
object Planner {
    /** New words in one lesson: five by default, three to seven as time and results allow. */
    const val DEFAULT_NEW = 5
    const val MIN_NEW = 3
    const val MAX_NEW = 7
    /** Words introduced before the first of them is asked about. */
    private const val GROUP = 3
    private const val READING_QUESTIONS = 2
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

    /** Words never checked, claimed or taught, best first, with at most one stretch word. */
    fun newCandidates(input: PlanInput, count: Int, exclude: Set<String> = emptySet()): List<SenseCandidate> {
        val eligible = input.candidates.filter { candidate ->
            if (candidate.senseId in exclude) return@filter false
            val state = input.states[candidate.senseId] ?: return@filter true
            state.instructedAtMs == null && state.memory.isEmpty() && state.origin == Origin.UNKNOWN &&
                !state.blindCheckPending && state.recognisedAtMs == null && !seenWithin(state, input.nowMs)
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
     * Words picked out on an earlier day, or claimed as known, that still have to be recalled. Recognising a
     * word is not knowing it well enough to use it, so it is asked for again with its meaning and first letters.
     * One recalled that way is asked once more, on a later day, without the letters.
     */
    fun verifications(input: PlanInput, count: Int): List<PlannedStep> {
        val waiting = input.candidates.filter { candidate ->
            val state = input.states[candidate.senseId] ?: return@filter false
            state.instructedAtMs == null && state.memory.isEmpty() && !seenWithin(state, input.nowMs) &&
                (state.cuedRecallAtMs ?: Long.MIN_VALUE) < input.todayStartMs &&
                (state.blindCheckPending ||
                    state.origin == Origin.UNKNOWN && (state.recognisedAtMs ?: Long.MAX_VALUE) < input.todayStartMs)
        }
        return ranked(input, waiting).take(count).map { candidate ->
            val state = input.states.getValue(candidate.senseId)
            val claimed = state.blindCheckPending
            val cued = state.cuedRecallAtMs == null
            PlannedStep(
                StepKind.EXERCISE,
                if (claimed) Reason.CHECK_YOUR_CLAIM else Reason.CHECK_WHAT_YOU_KNOW,
                Purpose.DIAGNOSTIC,
                senseId = candidate.senseId,
                type = if (cued) ExerciseType.CLOZE else ExerciseType.DEFINITION_RECALL,
                cue = cued,
            )
        }
    }

    /**
     * Words a check has shown the learner does not know but no lesson has taught yet, for example because
     * the session ended first. They are taught before anything new is introduced.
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

    /** The theme first, then fit with the goal and level (or the collection's order). */
    private fun ranked(input: PlanInput, candidates: List<SenseCandidate>): List<SenseCandidate> {
        val ranking = compareByDescending<SenseCandidate> { input.theme != null && it.topic == input.theme }
        val order = if (input.originalOrder) {
            ranking.thenBy { it.order }
        } else {
            ranking.thenByDescending { it.relevance }
                .thenBy { bandDistance(it.band, input.estimatedBand) }
                .thenBy { it.order }
        }
        return candidates.sortedWith(order)
    }

    /**
     * One lesson for [words], from support to independence: each word is introduced, picked out, recalled
     * with the choices shown, used, and at last typed without them; a passage and a sentence of the learner's own
     * join while there is time. Words are introduced in two small groups so that every answer has other words
     * between it and its card.
     */
    fun instruction(
        input: PlanInput,
        words: List<String>,
        materials: List<Material>,
        budgetSeconds: Int,
    ): List<PlannedStep> {
        if (words.isEmpty()) return emptyList()
        val random = Random(input.seed)
        val steps = mutableListOf<PlannedStep>()
        fun add(step: PlannedStep) { steps += step }
        fun exercise(senseId: String, type: ExerciseType, purpose: Purpose, reason: Reason, guided: Boolean = false) =
            PlannedStep(StepKind.EXERCISE, reason, purpose, senseId = senseId, type = type, guided = guided)

        // Recognised words need no meaning practice, only recall.
        val recognised = words.filterTo(mutableSetOf()) { input.states[it]?.recognisedAtMs != null }
        val core = words.size * LessonRules.teachSeconds(input.durations)
        val spare = (minOf(budgetSeconds, LessonRules.LESSON_SECONDS) - core).coerceAtLeast(0)
        var used = 0
        fun affords(cost: Int) = cost <= spare - used

        val groups = if (words.size <= GROUP) listOf(words) else words.chunked((words.size + 1) / 2)
        var listening = input.durations.of(ExerciseType.LISTEN_AND_CHOOSE).takeIf(::affords)
        var picks = 0
        for (group in groups) {
            group.forEach { add(PlannedStep(StepKind.STUDY, Reason.NEW_TO_YOU, Purpose.PRACTICE, senseId = it)) }
            val order = group.filterNot { it in recognised }.shuffled(random).toMutableList()
            // The card just read is not asked about first.
            if (order.size > 1 && order.first() == group.last()) order.add(order.removeAt(0))
            order.forEachIndexed { index, senseId ->
                val type = when {
                    listening != null && index == order.lastIndex && group === groups.last() -> {
                        used += listening!!
                        listening = null
                        ExerciseType.LISTEN_AND_CHOOSE
                    }
                    picks++ % 2 == 0 -> ExerciseType.WORD_CHOICE
                    else -> ExerciseType.MEANING_IN_CONTEXT
                }
                add(exercise(senseId, type, Purpose.LEARNING, Reason.PRACTISE_NEW_WORD))
            }
        }

        val targetSet = words.toSet()
        fun best(kind: Material.Kind) = materials.filter { it.kind == kind && it.targets.count(targetSet::contains) >= 2 }
            .maxByOrNull { material -> material.targets.count(targetSet::contains) }

        // A passage that uses the words together, then one sentence of the learner's own, are kept room for first.
        // At most two of its questions: the one that infers a word's meaning, and one about the text.
        val reading = best(Material.Kind.READING)?.let { passage ->
            val questions = passage.exerciseIds.zip(passage.types)
            val kept = questions.sortedBy { if (it.second == ExerciseType.INFER_MEANING) 0 else 1 }
                .take(READING_QUESTIONS).toSet()
            val chosen = questions.filter { it in kept }
            val cost = chosen.sumOf { input.durations.of(it.second) }
            chosen.takeIf { affords(cost) }?.also { used += cost }
        }
        val task = materials.filter { it.kind == Material.Kind.TASK && it.targets.any(targetSet::contains) }
            .maxByOrNull { it.targets.count(targetSet::contains) }
        val longTask = task?.let {
            PlannedStep(StepKind.PRODUCTION, Reason.PRODUCE, Purpose.PRACTICE, type = it.types.first(),
                exerciseId = it.exerciseIds.first(), targets = it.targets.filter(targetSet::contains))
        }
        val sentence = PlannedStep(StepKind.PRODUCTION, Reason.PRODUCE, Purpose.PRACTICE, senseId = words.first(),
            type = ExerciseType.ORIGINAL_SENTENCE, targets = listOf(words.first()))
        // A task too long for the time left gives way to that sentence.
        val own = listOfNotNull(longTask, sentence).firstOrNull { affords(input.durations.of(it.type)) }
        own?.let { used += input.durations.of(it.type) }

        // Guided recall of every word, with a sentence to build and a common combination among them.
        val guided = words.shuffled(random).map {
            exercise(it, ExerciseType.CLOZE, Purpose.PRACTICE, Reason.PRACTISE_NEW_WORD, guided = true)
        }.toMutableList()
        val uses = listOf(ExerciseType.SENTENCE_BUILDING, ExerciseType.COLLOCATION)
        val first = random.nextInt(words.size)
        for ((index, type) in uses.withIndex()) {
            if (!affords(input.durations.of(type))) continue
            used += input.durations.of(type)
            guided += exercise(words[(first + index) % words.size], type, Purpose.PRACTICE, Reason.USE_IT)
        }
        interleave(guided).forEach(::add)

        reading?.forEach { (id, type) ->
            add(PlannedStep(StepKind.EXERCISE, Reason.READ_IN_CONTEXT, Purpose.LEARNING, type = type, exerciseId = id))
        }
        best(Material.Kind.LISTENING)?.let { audio ->
            val question = audio.exerciseIds.zip(audio.types).firstOrNull { it.second == ExerciseType.READING_COMPREHENSION }
            if (question != null && affords(input.durations.of(question.second))) {
                used += input.durations.of(question.second)
                add(PlannedStep(StepKind.EXERCISE, Reason.LISTEN_IN_CONTEXT, Purpose.LEARNING, type = question.second, exerciseId = question.first))
            }
        }

        // Then each word typed without the choices, after everything that came between.
        interleave(words.shuffled(random).map { exercise(it, ExerciseType.CLOZE, Purpose.LEARNING, Reason.VERIFY) }).forEach(::add)

        if (affords(input.durations.of(ExerciseType.DICTATION))) {
            used += input.durations.of(ExerciseType.DICTATION)
            add(exercise(words[(first + uses.size) % words.size], ExerciseType.DICTATION, Purpose.PRACTICE, Reason.USE_IT))
        }
        own?.let(::add)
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
        val open = candidates.filter {
            val state = states[it.senseId] ?: return@filter true
            state.instructedAtMs == null && state.origin == Origin.UNKNOWN && state.recognisedAtMs == null
        }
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
