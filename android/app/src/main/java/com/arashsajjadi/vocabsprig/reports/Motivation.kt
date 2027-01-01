package com.arashsajjadi.vocabsprig.reports

import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.Lifecycle
import com.arashsajjadi.vocabsprig.learning.Projector
import com.arashsajjadi.vocabsprig.learning.Purpose
import com.arashsajjadi.vocabsprig.learning.Skill
import com.arashsajjadi.vocabsprig.learning.StudyDay

/** An award already recorded, with the sentence that ties it to evidence. */
data class MilestoneView(val key: String, val title: String, val evidence: String, val day: Long, val new: Boolean)

/** Comparable first answers that improved between two sets of twenty. */
data class Improvement(val key: String, val atMs: Long, val before: Tally, val after: Tally)

data class PersonalBest(val best: Tally, val weekStart: Long, val thisWeek: Tally)

/** One topic with a shown gap, fixed for the week it is shown in. */
data class Challenge(val topicId: String, val title: String, val target: Int, val progress: Int)

data class Motivation(
    val week: List<Pair<Long, DayState>>,
    val today: Long,
    val doneThisWeek: Int,
    val plannedThisWeek: Int,
    val run: Int,
    val longestRun: Int,
    /** Planned days missed since the last counted day; above zero invites a short recovery session. */
    val missedDays: Int,
    val dueNow: Int,
    val everRetained: Int,
    val retainedNow: Int,
    /** The next count of newly retained words that earns a milestone, or null past the last one. */
    val nextMilestone: Int?,
    val milestones: List<MilestoneView>,
    val recovered: Int,
    val waitingForRecovery: Int,
    val personalBest: PersonalBest?,
    val challenge: Challenge?,
)

/** What the learner has earned and what comes next. No points, streak penalties or comparisons with others. */
object MotivationEngine {
    private const val SET = 20
    private const val GAIN = 3
    private const val FLOOR = 14
    private const val BEST_WEEK_CHECKS = 20
    private const val CHALLENGE_TARGET = 10
    private const val CHALLENGE_LOOKBACK_DAYS = 28
    private const val DAY_MS = 24L * 60 * 60 * 1000

    private val notDelayed = setOf(Purpose.AUDIT, Purpose.DIAGNOSTIC)

    /** Improvement awards, each earned at the first moment the comparison held. */
    fun improvements(history: History, topicOf: Map<String, String>): List<Improvement> {
        val series = mutableMapOf<String, List<Check>>()
        series["improved.listening"] = history.checks.filter { it.skill == Skill.LISTENING }
        delayedRecall(history)
            .groupBy { topicOf[it.senseId] }
            .forEach { (topic, checks) -> if (topic != null) series["improved.topic.$topic"] = checks }
        return series.mapNotNull { (key, checks) -> firstImprovement(key, checks.sortedBy { it.atMs }) }
            .sortedBy { it.atMs }
    }

    private fun firstImprovement(key: String, checks: List<Check>): Improvement? {
        for (end in 2 * SET..checks.size) {
            val latest = checks.subList(end - SET, end)
            val earlier = checks.subList(end - 2 * SET, end - SET)
            // Two sets from the same day would compare one sitting with itself.
            if (latest.first().day <= earlier.last().day) continue
            val after = Tally.of(latest)
            val before = Tally.of(earlier)
            if (after.correct - before.correct >= GAIN && after.correct >= FLOOR) {
                return Improvement(key, latest.last().atMs, before, after)
            }
        }
        return null
    }

    fun evidence(key: String, improvements: List<Improvement>, topicTitles: Map<String, String>): Pair<String, String> {
        val number = key.substringAfterLast('.').toIntOrNull()
        val improvement = improvements.firstOrNull { it.key == key }
        val change = improvement?.let { "from ${it.before.correct} of $SET to ${it.after.correct} of $SET right first time" }
        return when {
            key.startsWith("retained.") -> "${ReportText.count(number ?: 0, "word")} retained" to
                "Each was recalled on three different days, once unaided from memory and at least a week after teaching."
            key.startsWith("recovered.") -> "${ReportText.count(number ?: 0, "word")} recovered" to
                "Each had been missed and was then recalled again on a later day."
            key == "improved.listening" -> "Listening improved" to
                (change?.let { "Listening checks went $it." } ?: "Comparable listening checks improved.")
            key.startsWith("improved.topic.") -> {
                val topic = key.removePrefix("improved.topic.")
                "${topicTitles[topic] ?: topic} recall improved" to
                    (change?.let { "Delayed recall checks went $it." } ?: "Comparable recall checks improved.")
            }
            else -> key to ""
        }
    }

    fun nextMilestone(everRetained: Int, goalTarget: Int?): Int? =
        (Projector.MILESTONE_STEPS + listOfNotNull(goalTarget?.takeIf { it > 0 }))
            .filter { it > everRetained }.minOrNull()

    /**
     * Typed recall of a taught word a day or more after it was last met. Only checks this alike are compared:
     * an answer a minute after teaching says far less than one a week later.
     */
    private fun delayedRecall(history: History) = history.checks.filter {
        it.channel == Channel.PRODUCTIVE && it.afterInstruction && (it.gapMs ?: 0) >= DAY_MS && it.purpose !in notDelayed
    }

    private fun personalBest(history: History, today: Long): PersonalBest? {
        val weeks = delayedRecall(history)
            .groupBy { Weeks.of(it.day) }
            .mapValues { Tally.of(it.value) }
        val full = weeks.filterValues { it.total >= BEST_WEEK_CHECKS }
        if (full.size < 2) return null
        val best = full.entries.maxWith(
            compareBy<Map.Entry<Long, Tally>> { it.value.correct.toDouble() / it.value.total }.thenBy { it.key },
        )
        return PersonalBest(best.value, Weeks.monday(best.key), weeks[Weeks.of(today)] ?: Tally())
    }

    /** Chosen from evidence before this week, so it does not change while the learner works on it. */
    private fun challenge(history: History, context: ReportContext, today: Long): Challenge? {
        val monday = Weeks.mondayOf(today)
        val earlier = delayedRecall(history).filter { it.day < monday && it.day >= monday - CHALLENGE_LOOKBACK_DAYS }
        val gap = Weakness.weakestTopic(earlier, context.topicOf) ?: return null
        val taught = history.states.values.count { it.instructedAtMs != null && context.topicOf[it.senseId] == gap.topicId }
        val target = minOf(CHALLENGE_TARGET, taught)
        if (target < 3) return null
        val done = history.checks.filter {
            it.day in monday..today && it.correct && it.channel == Channel.PRODUCTIVE && it.afterInstruction &&
                context.topicOf[it.senseId] == gap.topicId
        }.distinctBy { it.senseId }.size
        return Challenge(gap.topicId, context.topicTitles[gap.topicId] ?: gap.topicId, target, minOf(done, target))
    }

    /**
     * The motivation view, or null when the learner has switched achievements and habits off.
     * [awards] are the recorded milestones; [completedSessionDays] come from this device.
     */
    fun build(
        history: History,
        context: ReportContext,
        awards: List<Triple<String, Long, Boolean>>,
        completedSessionDays: Set<Long>,
        enabled: Boolean,
    ): Motivation? {
        if (!enabled) return null
        val zone = history.zone
        val today = StudyDay.of(context.nowMs, zone)
        val daysMask = context.goal?.daysMask ?: 0x7F
        val away = context.goal?.away ?: LongRange.EMPTY
        val qualified = Consistency.qualifyingDays(history, completedSessionDays)
        val firstDay = history.firstEventAtMs?.let { StudyDay.of(it, zone) }
        val week = Consistency.week(today, daysMask, qualified, firstDay, away)
        // Days before the learner began were never planned for them.
        val planned = week.filter { it.second != DayState.REST && it.second != DayState.BEFORE_START }
        val everRetained = history.states.values.count { history.isGain(it.senseId) && it.firstRetainedAtMs != null }
        val goalTarget = context.goal?.takeIf { it.metric == GoalMetric.RETAINED }?.target
        val improved = improvements(history, context.topicOf)
        return Motivation(
            week = week,
            today = today,
            doneThisWeek = planned.count { it.second == DayState.DONE },
            plannedThisWeek = planned.size,
            run = Consistency.currentRun(today, daysMask, qualified, firstDay, away),
            longestRun = Consistency.longestRun(today, daysMask, qualified, firstDay, away),
            missedDays = Consistency.missedSinceLast(today, daysMask, qualified, away),
            dueNow = ReportEngine.duePrompts(history, context).size,
            everRetained = everRetained,
            retainedNow = history.retainedBefore(context.nowMs + 1).size,
            nextMilestone = nextMilestone(everRetained, goalTarget),
            milestones = awards.sortedByDescending { it.second }.map { (key, atMs, seen) ->
                val (title, evidence) = evidence(key, improved, context.topicTitles)
                MilestoneView(key, title, evidence, StudyDay.of(atMs, zone), !seen)
            },
            recovered = history.states.values.count { it.recoveredAtMs != null },
            waitingForRecovery = history.states.values.count {
                it.lifecycle == Lifecycle.LAPSED || it.lifecycle == Lifecycle.RELEARNING
            },
            personalBest = personalBest(history, today),
            challenge = challenge(history, context, today),
        )
    }
}
