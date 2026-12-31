package com.arashsajjadi.vocabsprig.learning

data class Membership(
    val additionId: String,
    val collectionId: String,
    val collectionTitle: String,
    val ref: String,
    val position: Int,
    val chapter: String?,
    val originalLine: Int?,
)

data class GoalHeads(val active: GoalSpec, val activeEventId: String, val concurrent: List<Pair<String, GoalSpec>>) {
    val hasConflict: Boolean get() = concurrent.isNotEmpty()
}

data class Projection(
    val senses: Map<String, SenseState> = emptyMap(),
    val goals: Map<String, GoalHeads> = emptyMap(),
    val activeGoalId: String? = null,
    val milestones: Map<String, Long> = emptyMap(),
    /** Merged foreground intervals as [start, end) pairs in UTC milliseconds. */
    val studyIntervals: List<Pair<Long, Long>> = emptyList(),
    val memberships: List<Membership> = emptyList(),
    val personalEntries: Map<String, PersonalEntrySaved> = emptyMap(),
    val invalidated: Set<QuestionKey> = emptySet(),
    val clockSuspect: Set<String> = emptySet(),
    /** The one study-day zone of a linked history; null keeps each event's own zone. */
    val studyZone: String? = null,
) {
    val activeGoal: GoalSpec? get() = activeGoalId?.let { goals[it]?.active }
    fun sense(id: String): SenseState = senses[id] ?: SenseState(id)
}

object Projector {
    /** A clock that jumps back further than this within one device's history is not trusted. */
    const val REGRESSION_TOLERANCE_MS = 10L * 60 * 1000

    /** An event dated further ahead of the evaluating clock than this is deferred. */
    const val FUTURE_TOLERANCE_MS = 24L * 60 * 60 * 1000

    /**
     * Further ahead still, the date is simply wrong rather than a clock to measure later events against. A
     * smaller jump stays ambiguous: the later clock may be the one that was set back.
     */
    const val IMPLAUSIBLE_AHEAD_MS = 30 * FUTURE_TOLERANCE_MS

    val MILESTONE_STEPS = listOf(10, 25, 50, 100, 250, 500, 750, 1000)
    private const val RECOVERY_STEP = 10

    /**
     * Canonical order: each device's own sequence is preserved (its time never runs backwards in this
     * ordering), then devices interleave by time with stable origin and sequence tie-breakers.
     */
    fun ordered(events: Collection<LearningEvent>): List<LearningEvent> {
        val effective = HashMap<String, Long>(events.size * 2)
        events.groupBy { it.originId }.values.forEach { list ->
            var last = Long.MIN_VALUE
            list.sortedBy { it.originSeq }.forEach { event ->
                last = maxOf(last, event.occurredAtUtcMs)
                effective[event.eventId] = last
            }
        }
        return events.sortedWith(
            compareBy<LearningEvent> { effective.getValue(it.eventId) }
                .thenBy { it.originId }
                .thenBy { it.originSeq },
        )
    }

    /**
     * Events whose time can't be trusted: those after a device's clock ran backwards, and those dated in the
     * future of [nowMs].
     */
    fun clockSuspects(events: Collection<LearningEvent>, nowMs: Long? = null): Set<String> {
        val suspects = mutableSetOf<String>()
        events.groupBy { it.originId }.values.forEach { list ->
            var high = Long.MIN_VALUE
            list.sortedBy { it.originSeq }.forEach { event ->
                val ahead = if (nowMs == null) 0 else event.occurredAtUtcMs - nowMs
                val rewound = high != Long.MIN_VALUE && event.occurredAtUtcMs < high - REGRESSION_TOLERANCE_MS
                if (rewound || ahead > FUTURE_TOLERANCE_MS) suspects += event.eventId
                if (!rewound && ahead <= IMPLAUSIBLE_AHEAD_MS) high = maxOf(high, event.occurredAtUtcMs)
            }
        }
        return suspects
    }

    fun invalidations(events: Collection<LearningEvent>): Set<QuestionKey> =
        events.filterIsInstance<ItemInvalidated>()
            .mapTo(mutableSetOf()) { QuestionKey(it.questionId, it.questionRevision) }

    /** Revisions no later revision has replaced. More than one distinct goal among them needs a choice. */
    fun goalHeadEvents(events: Collection<LearningEvent>): List<GoalSet> {
        val sets = ordered(events.distinctBy { it.eventId }).filterIsInstance<GoalSet>()
        val superseded = sets.flatMapTo(mutableSetOf()) { it.supersedes }
        return sets.filter { it.eventId !in superseded }
    }

    /** The goals a learner would have to choose between, the one currently in force last. */
    fun goalChoices(events: Collection<LearningEvent>): List<GoalSpec> =
        goalHeadEvents(events).map { it.goal }.asReversed()
            .distinctBy { it.copy(goalId = "", revision = 0, startDay = 0) }
            .asReversed()

    fun project(events: Collection<LearningEvent>, fsrs: Fsrs6 = Fsrs6(), nowMs: Long? = null): Projection {
        val ordered = ordered(events.distinctBy { it.eventId })
        val invalidated = invalidations(ordered)
        val suspects = clockSuspects(ordered, nowMs)
        val zone = ordered.filterIsInstance<LearnerLinked>().firstOrNull()?.zone
        val senses = HashMap<String, SenseState>()
        val milestones = LinkedHashMap<String, Long>()
        val newlyRetained = HashSet<String>()
        val recovered = HashSet<String>()
        var goalTarget = 0

        for (event in ordered) {
            if (event is GoalSet && event.goal.metric == GoalMetric.RETAINED) goalTarget = event.goal.target
            val senseId = event.senseKey ?: continue
            val before = senses[senseId] ?: SenseState(senseId)
            val after = SenseReducer.apply(before, event, fsrs, invalidated, suspects, zone)
            senses[senseId] = after
            if (after.isNewlyRetained && newlyRetained.add(senseId)) {
                for (step in (MILESTONE_STEPS + listOfNotNull(goalTarget.takeIf { it > 0 }))) {
                    if (newlyRetained.size == step) milestones.putIfAbsent("retained.$step", event.occurredAtUtcMs)
                }
            }
            if (after.recoveredAtMs != null && before.recoveredAtMs != after.recoveredAtMs && recovered.add(senseId) &&
                recovered.size == RECOVERY_STEP
            ) {
                milestones.putIfAbsent("recovered.$RECOVERY_STEP", event.occurredAtUtcMs)
            }
        }

        // A deleted entry has nothing left to review; its answers stay in the event log.
        senses.keys.removeAll(erased(ordered, "personal_entry"))

        val goals = goalHeads(ordered)
        // A superseded revision can carry a later time when another device's clock was behind.
        val activeGoal = goalHeadEvents(ordered).lastOrNull()?.goal?.goalId
        return Projection(
            senses = senses,
            goals = goals,
            activeGoalId = activeGoal,
            milestones = milestones,
            studyIntervals = mergeIntervals(
                ordered.filterIsInstance<StudyInterval>().map { it.startUtcMs to it.endUtcMs },
            ),
            memberships = memberships(ordered),
            personalEntries = personalEntries(ordered),
            invalidated = invalidated,
            clockSuspect = suspects,
            studyZone = zone,
        )
    }

    fun mergeIntervals(intervals: List<Pair<Long, Long>>): List<Pair<Long, Long>> {
        val merged = mutableListOf<Pair<Long, Long>>()
        intervals.filter { it.second > it.first }.sortedBy { it.first }.forEach { (start, end) ->
            val last = merged.lastOrNull()
            if (last != null && start <= last.second) {
                merged[merged.lastIndex] = last.first to maxOf(last.second, end)
            } else {
                merged += start to end
            }
        }
        return merged
    }

    /** A revision is current until another revision names it as superseded. */
    private fun goalHeads(ordered: List<LearningEvent>): Map<String, GoalHeads> {
        val events = ordered.filterIsInstance<GoalSet>()
        val superseded = events.flatMapTo(mutableSetOf()) { it.supersedes }
        return events.filter { it.eventId !in superseded }.groupBy { it.goal.goalId }.mapValues { (_, heads) ->
            val latest = heads.last()
            GoalHeads(
                active = latest.goal,
                activeEventId = latest.eventId,
                concurrent = heads.dropLast(1).filter { it.goal != latest.goal }.map { it.eventId to it.goal },
            )
        }
    }

    private fun memberships(ordered: List<LearningEvent>): List<Membership> {
        val removed = ordered.filterIsInstance<MembershipRemoved>().flatMapTo(mutableSetOf()) { it.observedAdditions }
        val erasedCollections = erased(ordered, "collection")
        return ordered.filterIsInstance<MembershipAdded>()
            .filter { it.eventId !in removed && it.collectionId !in erasedCollections }
            .map {
                Membership(it.eventId, it.collectionId, it.collectionTitle, it.ref, it.position, it.chapter, it.originalLine)
            }
            .sortedWith(compareBy<Membership> { it.collectionId }.thenBy { it.position }.thenBy { it.additionId })
    }

    private fun personalEntries(ordered: List<LearningEvent>): Map<String, PersonalEntrySaved> {
        val gone = erased(ordered, "personal_entry")
        return ordered.filterIsInstance<PersonalEntrySaved>().filter { it.entryId !in gone }.associateBy { it.entryId }
    }

    /** Entries the learner deleted; nothing about them is reviewed or reported. */
    fun erasedEntries(ordered: List<LearningEvent>): Set<String> = erased(ordered, "personal_entry")

    private fun erased(ordered: List<LearningEvent>, kind: String): Set<String> =
        ordered.filterIsInstance<DataErased>().filter { it.kind == kind }.flatMapTo(mutableSetOf()) { it.ids }
}
