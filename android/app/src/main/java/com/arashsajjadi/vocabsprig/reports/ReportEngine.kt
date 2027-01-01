package com.arashsajjadi.vocabsprig.reports

import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.GoalCount
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.Lifecycle
import com.arashsajjadi.vocabsprig.learning.Origin
import com.arashsajjadi.vocabsprig.learning.PlanInput
import com.arashsajjadi.vocabsprig.learning.Planner
import com.arashsajjadi.vocabsprig.learning.Purpose
import com.arashsajjadi.vocabsprig.learning.Skill
import com.arashsajjadi.vocabsprig.learning.StudyDay
import java.time.Instant

/**
 * Deterministic progress figures from the event log (section 14.1). Nothing here is estimated by a model, and
 * a figure without evidence stays empty rather than becoming zero.
 */
object ReportEngine {
    private const val DAY_MS = 24L * 60 * 60 * 1000
    private const val WEEK_GAP_MS = 7 * DAY_MS
    private const val LONG_GAP_MS = 14 * DAY_MS
    private const val MAX_TREND_POINTS = 120

    private val reviewPurposes = setOf(Purpose.SCHEDULED_REVIEW, Purpose.DELAYED_CHECK)

    /** Every prompt a review would ask at [ReportContext.nowMs]. */
    fun duePrompts(history: History, context: ReportContext): List<DuePrompt> =
        due(history, context, View(context, ReportFilter()), StudyDay.of(context.nowMs, history.zone))

    fun report(history: History, context: ReportContext, range: ReportRange, filter: ReportFilter = ReportFilter()): Report {
        val zone = history.zone
        val today = StudyDay.of(context.nowMs, zone)
        val view = View(context, filter)
        val window = window(history, context, range, today)
        val windowStart = window?.fromMs ?: context.nowMs + 1
        val windowEnd = window?.toMs ?: context.nowMs + 1

        val retainedStart = history.retainedBefore(windowStart).filterTo(mutableSetOf(), view::has)
        val retainedEnd = history.retainedBefore(windowEnd).filterTo(mutableSetOf(), view::has)
        val changes = history.changes.filter { it.atMs >= windowStart && it.atMs < windowEnd && view.has(it.senseId) }
        val movement = movement(history, changes, retainedStart, retainedEnd)

        val checks = history.checks.filter { view.matches(it) }
        val windowChecks = checks.filter { it.atMs >= windowStart && it.atMs < windowEnd }
        val headlineChecks = delayed(windowChecks, filter)
        val recall = delays(delayed(windowChecks, filter.copy(channel = Channel.PRODUCTIVE, skill = null)))
        val recognition = delays(delayed(windowChecks, filter.copy(channel = Channel.RECEPTIVE, skill = null)))

        val states = history.states.filterKeys(view::has)
        val due = due(history, context, view, today).filter { filter.channel == null || it.channel == filter.channel }
        val topics = topics(context, view, headlineChecks, due, retainedEnd, history)
        val focus = focus(context, headlineChecks, due)

        return Report(
            range = range,
            filter = filter,
            nowMs = context.nowMs,
            today = today,
            historyStartDay = history.firstEventAtMs?.let { StudyDay.of(it, zone) },
            window = window,
            movement = movement,
            words = words(history, context, view, retainedEnd, checks.filter { it.atMs < windowEnd }, due)
                .copy(
                    ownSentences = history.ownSentences.filter { view.has(it.first) && it.second < windowEnd }
                        .distinctBy { it.first }.size,
                    pendingChecks = context.pendingChecks.count(view::has),
                ),
            recall = recall,
            recognition = recognition,
            headline = delays(headlineChecks).week,
            lapses = windowChecks.filter { it.purpose in reviewPurposes && it.afterAcquisition && it.channel != null }
                .let { Tally(correct = it.count { check -> !check.correct }, total = it.size) },
            audit = Tally.of(windowChecks.filter { it.purpose == Purpose.AUDIT }),
            firstPass = Tally.of(windowChecks),
            introducedInRange = changes.count { it.kind == ChangeKind.INTRODUCED },
            skills = windowChecks.filter { it.skill != null }.groupBy { it.skill!! }.mapValues { Tally.of(it.value) },
            topics = topics,
            due = due,
            dueNextWeek = states.values.sumOf { state ->
                state.memory.values.count { it.dueDay > today && it.dueDay <= today + 7 }
            },
            focus = focus,
            action = action(context, focus, filter),
            goal = goalProgress(history, context, today, windowStart, windowEnd),
            trend = window?.let { trend(history, view, it) }.orEmpty(),
            studyMillis = history.studyMillis(windowStart, windowEnd),
            activeDays = window?.let { w -> history.activeDays.count { it in w.fromDay..w.toDay } } ?: 0,
            previous = window?.let { previous(history, view, filter, range, it) },
            profile = profile(history, context, view, checks.filter { it.atMs < windowEnd }, windowEnd),
            sources = context.collections.mapNotNull { collection ->
                val members = collection.senses.filter(view::has)
                val introduced = members.count { history.states[it]?.instructedAtMs != null }
                if (introduced == 0) return@mapNotNull null
                SourceRow(collection.title, members.size, introduced, members.count { it in retainedEnd })
            },
            devices = history.origins.size,
            planEnd = planEnd(history, context, view, today),
        )
    }

    /** Which senses and answers the filter keeps. */
    private class View(val context: ReportContext, val filter: ReportFilter) {
        fun has(senseId: String): Boolean =
            (filter.profileSenses?.contains(senseId) ?: true) &&
                (filter.collectionSenses?.contains(senseId) ?: true) &&
                (filter.topicId == null || context.topicOf[senseId] == filter.topicId)

        fun matches(check: Check): Boolean {
            // Passage questions without a word only count when the view is not narrowed to particular words.
            val word = if (check.senseId.isEmpty()) !filter.narrowsWords else has(check.senseId)
            return word && (filter.channel == null || check.channel == filter.channel) &&
                (filter.skill == null || check.skill == filter.skill)
        }
    }

    private fun window(history: History, context: ReportContext, range: ReportRange, today: Long): Window? {
        val zone = history.zone
        val end = context.nowMs + 1
        val firstDay = history.firstEventAtMs?.let { StudyDay.of(it, zone) }
        fun days(from: Long, to: Long) = Window(
            fromMs = StudyDay.startMillis(from, zone),
            toMs = minOf(StudyDay.startMillis(to + 1, zone), end),
            fromDay = from,
            toDay = to,
            partial = firstDay != null && firstDay > from,
        )
        return when (range) {
            ReportRange.Session -> context.session?.let {
                Window(it.fromMs, minOf(it.toMs + 1, end), StudyDay.of(it.fromMs, zone), StudyDay.of(it.toMs, zone), false)
            }
            ReportRange.Today -> days(today, today)
            is ReportRange.Days -> days(today - range.count + 1, today)
            ReportRange.AllTime -> days(minOf(firstDay ?: today, today), today)
            is ReportRange.Custom -> days(minOf(range.fromDay, today), minOf(range.toDay, today))
        }
    }

    private fun movement(history: History, changes: List<Change>, start: Set<String>, end: Set<String>): Movement {
        val new = changes.filter { history.isGain(it.senseId) }
        val first = new.filter { it.kind == ChangeKind.FIRST_RETAINED }.mapTo(mutableSetOf()) { it.senseId }
        val lost = new.filter { it.kind == ChangeKind.LOST }.mapTo(mutableSetOf()) { it.senseId }
        val earlierMissed = lost.filter { it in start }
        return Movement(
            retainedStart = start.size,
            retainedEnd = end.size,
            newlyQualified = first.size,
            newlyQualifiedLost = first.count { it !in end },
            earlierMissed = earlierMissed.size,
            earlierMissedBack = earlierMissed.count { it in end },
            olderRecovered = end.count { it !in start && it !in first },
        )
    }

    /** First unaided answers after instruction, on the headline channel or the filtered skill. */
    private fun delayed(checks: List<Check>, filter: ReportFilter): List<Check> = checks.filter { check ->
        val channel = filter.channel ?: Channel.PRODUCTIVE.takeIf { filter.skill == null }
        check.senseId.isNotEmpty() && check.afterInstruction && check.gapMs != null &&
            check.purpose != Purpose.AUDIT && check.purpose != Purpose.DIAGNOSTIC &&
            (if (channel == null) check.channel != null || check.skill != null else check.channel == channel) &&
            (filter.skill == null || check.skill == filter.skill)
    }

    private fun delays(checks: List<Check>): Delays {
        fun between(from: Long, to: Long) = Tally.of(checks.filter { it.gapMs!! >= from && it.gapMs < to })
        return Delays(
            sameDay = between(0, DAY_MS),
            oneToSixDays = between(DAY_MS, WEEK_GAP_MS),
            week = between(WEEK_GAP_MS, LONG_GAP_MS),
            longer = between(LONG_GAP_MS, Long.MAX_VALUE),
        )
    }

    /** The same prompts a review would ask now, so the number shown is the number launched. */
    private fun due(history: History, context: ReportContext, view: View, today: Long): List<DuePrompt> {
        val input = PlanInput(
            today = today,
            todayStartMs = StudyDay.startMillis(today, history.zone),
            nowMs = context.nowMs,
            states = history.states.filterKeys { view.has(it) && it !in context.unavailable },
            candidates = emptyList(),
        )
        // One per word: reviews are counted in words everywhere.
        return Planner.recovery(input, Int.MAX_VALUE).mapNotNull { step ->
            step.senseId?.let { DuePrompt(it, step.type?.channel, context.topicOf[it]) }
        }.distinctBy { it.senseId }
    }

    private fun focus(context: ReportContext, checks: List<Check>, due: List<DuePrompt>): Focus {
        // Prefer the seven-day window; with too little there, use every answer after at least a day.
        val week = checks.filter { it.gapMs!! >= WEEK_GAP_MS && it.gapMs < LONG_GAP_MS }
        val pool = if (Weakness.enough(week, context.topicOf)) week else checks.filter { it.gapMs!! >= DAY_MS }
        val weak = Weakness.weakestTopic(pool, context.topicOf)
        return when {
            weak != null -> Focus.Weak(
                topicId = weak.topicId,
                title = context.topicTitles[weak.topicId] ?: weak.topicId,
                missed = weak.tally.total - weak.tally.correct,
                total = weak.tally.total,
                due = due.filter { it.topicId == weak.topicId }.map { it.senseId },
            )
            due.isNotEmpty() -> Focus.Due(due.map { it.senseId })
            !Weakness.enough(pool, context.topicOf) -> Focus.Sparse
            else -> Focus.Clear
        }
    }

    private fun action(context: ReportContext, focus: Focus, filter: ReportFilter): ReportAction = when {
        // A lesson in progress comes first; starting another would only resume it.
        context.openSessionId != null -> ReportAction.Resume(context.openSessionId)
        context.goal == null -> ReportAction.SetGoal
        else -> when (focus) {
            is Focus.Weak ->
                if (focus.due.isNotEmpty()) ReportAction.Practise(focus.due, focus.topicId, filter.channel)
                else ReportAction.PracticeTopic(focus.topicId)
            is Focus.Due -> ReportAction.Practise(focus.prompts, null, filter.channel)
            // Only lessons add delayed checks; the starting-point check would move where new words begin.
            Focus.Sparse, Focus.Clear -> ReportAction.StartLesson
        }
    }

    private fun topics(
        context: ReportContext,
        view: View,
        checks: List<Check>,
        due: List<DuePrompt>,
        retained: Set<String>,
        history: History,
    ): List<TopicRow> {
        val introduced = history.states.values.filter { it.instructedAtMs != null && view.has(it.senseId) }
            .groupingBy { context.topicOf[it.senseId] }.eachCount()
        val kept = retained.groupingBy { context.topicOf[it] }.eachCount()
        val dueByTopic = due.groupingBy { it.topicId }.eachCount()
        val byTopic = checks.groupBy { context.topicOf[it.senseId] }
        val ids = (introduced.keys + dueByTopic.keys + byTopic.keys).filterNotNull().toSet()
        return ids.map { id ->
            val list = byTopic[id].orEmpty()
            TopicRow(
                topicId = id,
                title = context.topicTitles[id] ?: id,
                week = delays(list).week,
                delayed = Tally.of(list.filter { it.gapMs!! >= DAY_MS }),
                due = dueByTopic[id] ?: 0,
                retained = kept[id] ?: 0,
                introduced = introduced[id] ?: 0,
            )
        }.sortedBy { it.title }
    }

    private fun words(
        history: History,
        context: ReportContext,
        view: View,
        retained: Set<String>,
        checks: List<Check>,
        due: List<DuePrompt>,
    ): WordCounts {
        val dueSenses = due.mapTo(mutableSetOf()) { it.senseId }
        val states = history.states.values.filter { view.has(it.senseId) }
        val assessed = states.filter { it.origin != Origin.UNKNOWN || it.instructedAtMs != null }
            .mapTo(mutableSetOf()) { it.senseId }
        return WordCounts(
            retained = retained.size,
            retainedProvenNew = states.count { it.lifecycle == Lifecycle.RETAINED && it.origin == Origin.NEW },
            everRetained = states.count { it.origin != Origin.PREVIOUSLY_KNOWN && it.firstRetainedAtMs != null },
            knownBefore = states.count { it.origin == Origin.PREVIOUSLY_KNOWN },
            introduced = states.count { it.instructedAtMs != null },
            beingLearned = states.count { it.lifecycle == Lifecycle.LEARNING || it.lifecycle == Lifecycle.CONSOLIDATING },
            waitingForRecovery = states.count { it.lifecycle == Lifecycle.LAPSED || it.lifecycle == Lifecycle.RELEARNING },
            recovered = states.count { it.recoveredAtMs != null },
            difficult = states.count { it.needsNewApproach },
            untested = context.goalCandidates.count { view.has(it) && it !in assessed },
            retainedDue = states.count { it.lifecycle == Lifecycle.RETAINED && it.senseId in dueSenses },
            productiveUse = checks.filter { it.correct && it.channel == Channel.PRODUCTIVE }.distinctBy { it.senseId }.size,
            receptiveUse = checks.filter { it.correct && it.channel == Channel.RECEPTIVE }.distinctBy { it.senseId }.size,
        )
    }

    private fun goalProgress(history: History, context: ReportContext, today: Long, start: Long, end: Long): GoalProgress? {
        val goal = context.goal ?: return null
        val scope = { id: String -> context.goalScope?.contains(id) ?: true }
        val introduced = history.states.values.filter { it.instructedAtMs != null && scope(it.senseId) }
        val taught = history.changes.filter {
            it.kind == ChangeKind.INTRODUCED && it.atMs >= start && it.atMs < end && scope(it.senseId)
        }
        val (done, target, change) = when (goal.metric) {
            GoalMetric.RETAINED -> Triple(
                GoalCount.done(history.states.values, goal, history.zone, context.goalScope),
                goal.target,
                history.retainedBefore(end).count(scope) - history.retainedBefore(start).count(scope),
            )
            GoalMetric.INTRODUCED ->
                Triple(GoalCount.done(history.states.values, goal, history.zone, context.goalScope), goal.target, taught.size)
            GoalMetric.COLLECTION_COVERAGE -> Triple(
                introduced.count { it.senseId in context.goalCandidates },
                context.goalCandidates.size,
                taught.count { it.senseId in context.goalCandidates },
            )
            GoalMetric.OPEN_PRACTICE -> return null
        }
        if (target <= 0) return null
        val from = today - Forecast.WINDOW_DAYS + 1
        val matured = history.states.values.filter { state ->
            state.origin != Origin.PREVIOUSLY_KNOWN && scope(state.senseId) && state.instructedAtMs != null &&
                StudyDay.of(state.instructedAtMs, history.zone) <= today - Forecast.MATURE_AFTER_DAYS
        }
        val evidence = PaceEvidence(
            today = today,
            firstDay = history.firstEventAtMs?.let { StudyDay.of(it, history.zone) },
            activeDays = history.activeDays,
            answerDays = history.tries.filter { it.day >= from }.map { it.day },
            introductionDays = history.changes.filter { it.kind == ChangeKind.INTRODUCED && it.day >= from && scope(it.senseId) }
                .map { it.day },
            matured = matured.size,
            maturedRetained = matured.count { it.lifecycle == Lifecycle.RETAINED },
            pipeline = introduced.count { it.origin != Origin.PREVIOUSLY_KNOWN && it.lifecycle != Lifecycle.RETAINED },
            remaining = context.goalCandidates.count { history.states[it]?.instructedAtMs == null },
            secondsPerDay = (
                history.studyMillis(StudyDay.startMillis(from, history.zone), context.nowMs + 1) / 1000 /
                    history.activeDays.count { it in from..today }.coerceAtLeast(1)
                ).toInt(),
        )
        return GoalProgress(goal.metric, done, target, change, Forecast.outlook(goal, done, target, evidence))
    }

    /** Retained words at the end of each day with activity; unobserved days are left out. */
    private fun trend(history: History, view: View, window: Window): List<TrendPoint> {
        val observed = history.activeDays.filter { it in window.fromDay..window.toDay }.sorted()
        val changes = history.changes.filter { view.has(it.senseId) && history.isGain(it.senseId) }
            .filter { it.kind == ChangeKind.RETAINED || it.kind == ChangeKind.LOST }
            .filter { it.atMs < window.toMs }
            .sortedBy { it.day }
        val retained = HashSet<String>()
        var next = 0
        fun advance(day: Long) {
            while (next < changes.size && changes[next].day <= day) {
                val change = changes[next++]
                if (change.kind == ChangeKind.RETAINED) retained += change.senseId else retained -= change.senseId
            }
        }
        val points = mutableListOf<TrendPoint>()
        // The count at the start of the window is known whenever there is any earlier history.
        if (history.firstEventAtMs != null && !window.partial && window.fromDay !in observed) {
            advance(window.fromDay - 1)
            points += TrendPoint(window.fromDay, retained.size)
        }
        for (day in observed) {
            advance(day)
            points += TrendPoint(day, retained.size)
        }
        return if (points.size <= MAX_TREND_POINTS) points else weekly(points)
    }

    /** Long ranges keep the last observed point of each week, still without inventing any. */
    private fun weekly(points: List<TrendPoint>): List<TrendPoint> =
        points.groupBy { Weeks.of(it.day) }.values.map { it.last() }

    /** The same length of time immediately before, up to the same time of day, if history covers it. */
    private fun previous(history: History, view: View, filter: ReportFilter, range: ReportRange, window: Window): Comparison? {
        if (range == ReportRange.AllTime || range == ReportRange.Session) return null
        val zone = history.zone
        val length = window.toDay - window.fromDay + 1
        val fromDay = window.fromDay - length
        val firstDay = history.firstEventAtMs?.let { StudyDay.of(it, zone) } ?: return null
        if (firstDay > fromDay) return null
        val from = StudyDay.startMillis(fromDay, zone)
        val to = Instant.ofEpochMilli(window.toMs - 1).atZone(zone).minusDays(length).toInstant().toEpochMilli() + 1
        val before = history.retainedBefore(from).count(view::has)
        val after = history.retainedBefore(to).count(view::has)
        val checks = delayed(history.checks.filter { it.atMs >= from && it.atMs < to && view.matches(it) }, filter)
        return Comparison(fromDay, window.toDay - length, after - before, delays(checks).week, history.studyMillis(from, to))
    }

    private fun profile(history: History, context: ReportContext, view: View, checks: List<Check>, end: Long): VocabularyProfile {
        fun latest(channel: Channel) = checks.filter { it.channel == channel }
            .groupBy { it.senseId }.mapValues { (_, list) -> list.maxBy { it.atMs }.correct }
        val recalled = latest(Channel.PRODUCTIVE)
        val recognised = latest(Channel.RECEPTIVE)
        fun <K : Comparable<K>> grouped(keyOf: Map<String, K>): List<Triple<K, Tally, Tally>> =
            (recalled.keys + recognised.keys).mapNotNull { keyOf[it] }.distinct().sorted().map { key ->
                fun tally(results: Map<String, Boolean>) = results.filterKeys { keyOf[it] == key }.values
                    .let { values -> Tally(values.count { it }, values.size) }
                Triple(key, tally(recalled), tally(recognised))
            }
        val bands = grouped(context.bandOf).map { (band, recall, recognition) -> BandEvidence(band, recall, recognition) }
        val tagged = grouped(context.cefrOf).map { (level, recall, recognition) -> TaggedEvidence(level, recall, recognition) }
        val productions = history.productions.filter { production ->
            production.occurredAtUtcMs < end && (!view.filter.narrowsWords || production.senseIds.any(view::has))
        }
        val guided = history.guided.filter { it.atMs < end && view.matches(it) }
            .groupBy { it.senseId }.values.map { list -> list.maxBy { it.atMs }.correct }
        return VocabularyProfile(
            guided = Tally(guided.count { it }, guided.size),
            bands = bands,
            tagged = tagged,
            reading = Tally.of(checks.filter { it.skill == Skill.READING }),
            listening = Tally.of(checks.filter { it.skill == Skill.LISTENING }),
            written = productions.count { !it.spoken },
            spoken = productions.count { it.spoken },
        )
    }

    private fun planEnd(history: History, context: ReportContext, view: View, today: Long): PlanEnd? {
        val goal: GoalSpec = context.goal ?: return null
        val deadline = goal.deadlineDay ?: return null
        if (goal.metric == GoalMetric.OPEN_PRACTICE || today <= deadline) return null
        val start = StudyDay.startMillis(goal.startDay, history.zone)
        val states = history.states.values.filter { view.has(it.senseId) }
        val newDurable = history.changes.filter {
            it.kind == ChangeKind.FIRST_RETAINED && it.atMs >= start && view.has(it.senseId) && history.isGain(it.senseId)
        }.distinctBy { it.senseId }.size
        return PlanEnd(
            netSinceStart = history.retainedBefore(context.nowMs + 1).count(view::has) -
                history.retainedBefore(start).count(view::has),
            previouslyKnown = states.count { it.origin == Origin.PREVIOUSLY_KNOWN },
            newDurable = newDurable,
            unresolved = states.count { it.lifecycle == Lifecycle.LAPSED || it.lifecycle == Lifecycle.RELEARNING },
            dueNow = due(history, context, view, today).size,
            dueNextWeek = states.sumOf { state -> state.memory.values.count { it.dueDay > today && it.dueDay <= today + 7 } },
        )
    }
}
