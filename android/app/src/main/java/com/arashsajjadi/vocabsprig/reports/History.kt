package com.arashsajjadi.vocabsprig.reports

import com.arashsajjadi.vocabsprig.learning.AnswerRecorded
import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.Fsrs6
import com.arashsajjadi.vocabsprig.learning.LearnerLinked
import com.arashsajjadi.vocabsprig.learning.LearningEvent
import com.arashsajjadi.vocabsprig.learning.Lifecycle
import com.arashsajjadi.vocabsprig.learning.Origin
import com.arashsajjadi.vocabsprig.learning.PlanInput
import com.arashsajjadi.vocabsprig.learning.Planner
import com.arashsajjadi.vocabsprig.learning.ProductionRecorded
import com.arashsajjadi.vocabsprig.learning.Projector
import com.arashsajjadi.vocabsprig.learning.Purpose
import com.arashsajjadi.vocabsprig.learning.SenseExposed
import com.arashsajjadi.vocabsprig.learning.SenseIntroduced
import com.arashsajjadi.vocabsprig.learning.SenseReducer
import com.arashsajjadi.vocabsprig.learning.SenseState
import com.arashsajjadi.vocabsprig.learning.Skill
import com.arashsajjadi.vocabsprig.learning.AnswerResult
import com.arashsajjadi.vocabsprig.learning.SENTENCE_CHECK
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.learning.StudyInterval
import java.time.ZoneId

/**
 * An unaided first answer that counts as evidence, with how long the word had not been studied before it.
 * Retries, hints, practice, disputed items and a second device's answer to the same review never appear.
 */
data class Check(
    /** Empty for passage questions that test no particular word. */
    val senseId: String,
    val exercise: String,
    val atMs: Long,
    val day: Long,
    val purpose: Purpose,
    val channel: Channel?,
    val skill: Skill?,
    val correct: Boolean,
    /** Time since the learner last met the word; null when this was the first meeting. */
    val gapMs: Long?,
    val afterInstruction: Boolean,
    val afterAcquisition: Boolean,
    val activeMs: Long,
)

/** A first answer of any kind, used by the study-day rules. */
data class Try(val itemKey: String, val senseId: String?, val atMs: Long, val day: Long)

enum class ChangeKind { INTRODUCED, FIRST_RETAINED, RETAINED, LOST, LAPSED, RECOVERED }

data class Change(val senseId: String, val atMs: Long, val day: Long, val kind: ChangeKind)

/** Everything a report needs, replayed from the event log with the same rules that wrote it. */
class History(
    val zone: ZoneId,
    val states: Map<String, SenseState>,
    val changes: List<Change>,
    val checks: List<Check>,
    /** Recall with the first letters shown, counted apart from unaided recall. */
    val guided: List<Check>,
    val tries: List<Try>,
    /** Words whose review was due at the start of each day with answers. */
    val plans: Map<Long, Set<String>>,
    /** Merged foreground intervals as [start, end) pairs, so overlapping time counts once. */
    val intervals: List<Pair<Long, Long>>,
    /** Open writing and speaking tasks, which are never scored. */
    val productions: List<ProductionRecorded>,
    /** Each time a word was used correctly in the learner's own checked sentence, with when; never scored. */
    val ownSentences: List<Pair<String, Long>>,
    val firstEventAtMs: Long?,
    /** Installations that contributed events. */
    val origins: Set<String>,
) {
    /** Words not known before teaching, which is what "retained" counts. */
    fun isGain(senseId: String): Boolean = states[senseId]?.origin != Origin.PREVIOUSLY_KNOWN

    /** Days with any answer or study time. */
    val activeDays: Set<Long> by lazy {
        buildSet {
            tries.forEach { add(it.day) }
            intervals.forEach { add(StudyDay.of(it.first, zone)) }
        }
    }

    /** Newly retained words holding their status just before [atMs]. */
    fun retainedBefore(atMs: Long): Set<String> {
        val retained = HashSet<String>()
        for (change in changes) {
            if (change.atMs >= atMs) continue
            when (change.kind) {
                ChangeKind.RETAINED -> if (isGain(change.senseId)) retained += change.senseId
                ChangeKind.LOST -> retained -= change.senseId
                else -> Unit
            }
        }
        return retained
    }

    fun studyMillis(fromMs: Long, toMs: Long): Long =
        intervals.sumOf { (start, end) -> (minOf(end, toMs) - maxOf(start, fromMs)).coerceAtLeast(0) }

    companion object {
        /** Replays as the projection does, so reports and the review plan agree. */
        fun replay(events: Collection<LearningEvent>, zone: ZoneId, nowMs: Long? = null, fsrs: Fsrs6 = Fsrs6()): History {
            val all = Projector.ordered(events.distinctBy { it.eventId })
            val invalidated = Projector.invalidations(all)
            val suspects = Projector.clockSuspects(all, nowMs)
            val studyZone = all.filterIsInstance<LearnerLinked>().firstOrNull()?.zone
            val erased = Projector.erasedEntries(all)
            val ordered = all.filterNot { it.senseKey in erased }
            val states = HashMap<String, SenseState>()
            val lastContact = HashMap<String, Long>()
            val changes = mutableListOf<Change>()
            val checks = mutableListOf<Check>()
            val guided = mutableListOf<Check>()
            val tries = mutableListOf<Try>()
            val plans = HashMap<Long, Set<String>>()
            val productions = mutableListOf<ProductionRecorded>()
            val ownSentences = mutableListOf<Pair<String, Long>>()
            var first: Long? = null

            for (event in ordered) {
                val trusted = event.eventId !in suspects
                val at = event.occurredAtUtcMs
                val day = StudyDay.of(at, zone)
                if (trusted) first = minOf(first ?: at, at)
                when (event) {
                    is AnswerRecorded -> {
                        if (trusted) plans.getOrPut(day) { duePlan(states, day, zone) }
                        val senseId = event.senseKey
                        val before = senseId?.let { states[it] ?: SenseState(it) }
                        if (trusted && event.attemptIndex == 1 && event.result.isScored) {
                            tries += Try(event.questionId, senseId, at, day)
                        }
                        val supplemental = event.channel != null && event.opportunityId != null &&
                            event.opportunityId in (before?.memory?.get(event.channel)?.appliedOpportunities ?: emptySet())
                        // A marked guess says too little either way, so it is no check result at all.
                        if (trusted && event.countsAsEvidence && !supplemental && event.guessed != true &&
                            invalidated.none { it.questionId == event.questionId && it.revision == event.questionRevision }
                        ) {
                            val list = if (event.cued == true) guided else checks
                            list += Check(
                                senseId = event.senseId,
                                exercise = event.exercise,
                                atMs = at,
                                day = day,
                                purpose = event.purpose,
                                channel = event.channel,
                                skill = event.skill,
                                correct = event.result == AnswerResult.CORRECT,
                                gapMs = senseId?.let { lastContact[it] }?.let { (at - it).coerceAtLeast(0) },
                                afterInstruction = before?.instructedAtMs != null,
                                afterAcquisition = before?.acquiredAtMs != null,
                                activeMs = event.activeMs,
                            )
                        }
                        if (trusted && senseId != null && event.exercise == SENTENCE_CHECK && event.result == AnswerResult.CORRECT &&
                            invalidated.none { it.questionId == event.questionId && it.revision == event.questionRevision }
                        ) {
                            ownSentences += senseId to at
                        }
                        if (senseId != null && event.result.isScored) lastContact[senseId] = at
                    }
                    is ProductionRecorded -> {
                        productions += event.copy(senseIds = event.senseIds - erased)
                        if (trusted) tries += Try(event.questionId, null, at, day)
                        event.senseIds.forEach { lastContact[it] = at }
                    }
                    is SenseIntroduced, is SenseExposed -> event.senseKey?.let { lastContact[it] = at }
                    else -> Unit
                }

                val senseId = event.senseKey ?: continue
                val before = states[senseId] ?: SenseState(senseId)
                val after = SenseReducer.apply(before, event, fsrs, invalidated, suspects, studyZone)
                states[senseId] = after
                fun change(kind: ChangeKind) {
                    changes += Change(senseId, at, day, kind)
                }
                if (before.instructedAtMs == null && after.instructedAtMs != null) change(ChangeKind.INTRODUCED)
                if (before.firstRetainedAtMs == null && after.firstRetainedAtMs != null) change(ChangeKind.FIRST_RETAINED)
                val was = before.lifecycle == Lifecycle.RETAINED
                val now = after.lifecycle == Lifecycle.RETAINED
                if (!was && now) change(ChangeKind.RETAINED)
                if (was && !now) change(ChangeKind.LOST)
                if (after.lapseCount > before.lapseCount) change(ChangeKind.LAPSED)
                if (after.recoveredAtMs != null && after.recoveredAtMs != before.recoveredAtMs) change(ChangeKind.RECOVERED)
            }

            return History(
                zone = zone,
                states = states,
                changes = changes,
                checks = checks,
                guided = guided,
                tries = tries,
                plans = plans,
                intervals = Projector.mergeIntervals(
                    ordered.filterIsInstance<StudyInterval>().map { it.startUtcMs to it.endUtcMs },
                ),
                productions = productions,
                ownSentences = ownSentences,
                firstEventAtMs = first,
                origins = ordered.mapTo(mutableSetOf()) { it.originId },
            )
        }

        /** The review plan as the planner would have drawn it up at the start of [day]. */
        private fun duePlan(states: Map<String, SenseState>, day: Long, zone: ZoneId): Set<String> {
            val start = StudyDay.startMillis(day, zone)
            val input = PlanInput(today = day, todayStartMs = start, nowMs = start, states = states, candidates = emptyList())
            return Planner.recovery(input, Int.MAX_VALUE).mapNotNullTo(mutableSetOf()) { it.senseId }
        }
    }
}
