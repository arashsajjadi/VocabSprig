package com.arashsajjadi.vocabsprig.learning

import com.arashsajjadi.vocabsprig.exercises.ExerciseType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

private const val DAY = 24L * 60 * 60 * 1000

class PlannerTest {
    private val today = 20_000L
    private val todayStart = today * DAY

    private fun input(
        states: List<SenseState> = emptyList(),
        candidates: List<SenseCandidate> = emptyList(),
        theme: String? = null,
        originalOrder: Boolean = false,
        band: Int = 3,
    ) = PlanInput(
        today = today, todayStartMs = todayStart, nowMs = todayStart + DAY / 2,
        states = states.associateBy { it.senseId }, candidates = candidates, theme = theme,
        originalOrder = originalOrder, estimatedBand = band, seed = 7,
    )

    private fun candidate(id: String, topic: String = "env", relevance: Int = 2, band: Int? = 3, order: Int = 0) =
        SenseCandidate(id, band, relevance, order, topic)

    private fun instructed(id: String, daysAgo: Long, due: Long?, channel: Channel = Channel.PRODUCTIVE) = SenseState(
        senseId = id,
        origin = Origin.NEW,
        lifecycle = Lifecycle.CONSOLIDATING,
        instructedAtMs = todayStart - daysAgo * DAY,
        lastEventAtMs = todayStart - DAY,
        memory = if (due == null) emptyMap() else mapOf(
            channel to ChannelMemory(3.0, 5.0, today - 3, todayStart - 3 * DAY, 3, today + due, 2, 0, "e"),
        ),
    )

    @Test
    fun aWordRecalledWithItsFirstLettersIsAskedWithoutThemOnALaterDay() {
        val recalled = { at: Long ->
            SenseState("w", recognisedAtMs = todayStart - 3 * DAY, cuedRecallAtMs = at, lastEventAtMs = at)
        }
        val pool = listOf(candidate("w"))
        val fresh = SenseState("w", recognisedAtMs = todayStart - 3 * DAY, lastEventAtMs = 1)
        val first = Planner.verifications(input(listOf(fresh), pool), 5).single()
        assertEquals(ExerciseType.CLOZE to true, first.type to first.cue)
        assertEquals(emptyList<PlannedStep>(), Planner.verifications(input(listOf(recalled(todayStart + 1)), pool), 5))
        val second = Planner.verifications(input(listOf(recalled(todayStart - DAY)), pool), 5).single()
        assertEquals(ExerciseType.DEFINITION_RECALL to false, second.type to second.cue)
    }

    @Test
    fun aMissedCheckThatNoLessonFollowedIsTaughtBeforeNewWords() {
        val states = listOf(
            SenseState("missed", origin = Origin.NEW, lastEventAtMs = 1),
            SenseState("known", origin = Origin.PREVIOUSLY_KNOWN, lastEventAtMs = 1),
            SenseState("claimed", origin = Origin.NEW, blindCheckPending = true, lastEventAtMs = 1),
            instructed("taught", 2, due = 1),
        )
        val pool = listOf("fresh", "missed", "known", "claimed", "taught").mapIndexed { index, id -> candidate(id, order = index) }
        assertEquals(listOf("missed"), Planner.untaughtGaps(input(states, pool), 5).map { it.senseId })
        assertEquals(listOf("fresh"), Planner.newCandidates(input(states, pool), 5).map { it.senseId })
        assertEquals(listOf("claimed"), Planner.verifications(input(states, pool), 5).map { it.senseId })
    }

    @Test
    fun synonymsAreTaughtInSeparateLessonsUnlessTheOrderIsTheLearners() {
        val pool = listOf("shortage", "scarcity", "surplus").mapIndexed { index, id -> candidate(id, order = index) }
            .map { if (it.senseId == "surplus") it else it.copy(related = setOf("shortage", "scarcity") - it.senseId) }
        assertEquals(listOf("shortage", "surplus"), Planner.newCandidates(input(candidates = pool), 5).map { it.senseId })
        assertEquals(listOf("surplus"), Planner.newCandidates(input(candidates = pool), 5, setOf("shortage")).map { it.senseId })
        val missed = listOf("shortage", "scarcity").map { SenseState(it, origin = Origin.NEW, lastEventAtMs = 1) }
        assertEquals(listOf("shortage"), Planner.untaughtGaps(input(missed, pool), 5).map { it.senseId })
        assertEquals(3, Planner.newCandidates(input(candidates = pool, originalOrder = true), 5).size)
    }

    @Test
    fun recoveryPutsLapsesAndDelayedChecksBeforeOrdinaryReviews() {
        val lapsed = instructed("lapsed", 20, due = 2).copy(
            lifecycle = Lifecycle.LAPSED, lapsedDay = today - 1, lapsedChannel = Channel.RECEPTIVE,
        )
        val delayed = instructed("delayed", 8, due = 4)
        val overdue = instructed("overdue", 3, due = -5, channel = Channel.RECEPTIVE)
        val later = instructed("later", 3, due = 3)
        val steps = Planner.recovery(input(listOf(later, overdue, delayed, lapsed)), budgetSeconds = 600)
        assertEquals(listOf("lapsed", "delayed", "overdue"), steps.map { it.senseId })
        assertEquals(Reason.REVALIDATE_LAPSE, steps[0].reason)
        assertEquals(ExerciseType.DELAYED_RECALL, steps[1].type)
        assertEquals(Purpose.DELAYED_CHECK, steps[1].purpose)
    }

    @Test
    fun aLapseFromTodayWaitsForALaterDayAndTheBudgetLimitsReviews() {
        val lapsedToday = instructed("now", 20, due = 0).copy(lifecycle = Lifecycle.LAPSED, lapsedDay = today, lapsedChannel = Channel.PRODUCTIVE)
        val many = (1..20).map { instructed("s$it", 3, due = -1) }
        val steps = Planner.recovery(input(many + lapsedToday), budgetSeconds = 100)
        assertTrue(steps.none { it.senseId == "now" })
        assertEquals(4, steps.size) // Cloze is estimated at 25 seconds.
    }

    @Test
    fun newWordsPreferTheThemeThenFitAndAllowOneStretchWord() {
        val pool = listOf(
            candidate("common", topic = "work", relevance = 3),
            candidate("rare1", band = 5, relevance = 4),
            candidate("rare2", band = 5, relevance = 4),
            candidate("theme", relevance = 1),
            candidate("fit", topic = "work", relevance = 3, band = 4),
        )
        val chosen = Planner.newCandidates(input(candidates = pool, theme = "env", band = 3), count = 4)
        assertEquals(listOf("rare1", "theme", "common", "fit"), chosen.map { it.senseId })
    }

    @Test
    fun wordsRecognisedOrClaimedAreRecalledLaterAndNotTaughtAsNew() {
        val seen = SenseState("seen", exposedAtMs = todayStart - 1000)
        val known = SenseState("known", origin = Origin.PREVIOUSLY_KNOWN, lastEventAtMs = 1)
        val claimed = SenseState("claimed", blindCheckPending = true)
        val yesterday = SenseState("recognised", recognisedAtMs = todayStart - DAY, lastEventAtMs = 1)
        val today = SenseState("today", recognisedAtMs = todayStart + 1, lastEventAtMs = 1)
        val pool = listOf("a", "seen", "known", "claimed", "recognised", "today").mapIndexed { i, id -> candidate(id, order = i) }
        val plan = input(listOf(seen, known, claimed, yesterday, today), pool, originalOrder = true)
        assertEquals(listOf("a"), Planner.newCandidates(plan, count = 6).map { it.senseId })

        val checks = Planner.verifications(plan, count = 6)
        assertEquals(listOf("claimed", "recognised"), checks.map { it.senseId })
        assertEquals(listOf(Reason.CHECK_YOUR_CLAIM, Reason.CHECK_WHAT_YOU_KNOW), checks.map { it.reason })
        // Recall with the meaning shown, marked but never a hint: one unaided answer decides.
        assertTrue(checks.all { it.type == ExerciseType.CLOZE && it.cue && !it.guided && it.purpose == Purpose.DIAGNOSTIC })
    }

    @Test
    fun aLessonMovesFromTheCardThroughSupportToRecallAlone() {
        val words = listOf("mitigate", "drainage", "allocate", "viable", "resilient")
        val notice = Material(listOf("q1", "q2"), setOf("mitigate", "allocate"), Material.Kind.READING,
            listOf(ExerciseType.READING_COMPREHENSION, ExerciseType.INFER_MEANING))
        val steps = Planner.instruction(input(), words, listOf(notice), budgetSeconds = 3600)

        for (word in words) {
            val own = steps.filter { it.senseId == word }
            assertEquals(StepKind.STUDY, own.first().kind)
            val first = own[1]
            assertTrue(first.type in setOf(ExerciseType.WORD_CHOICE, ExerciseType.MEANING_IN_CONTEXT, ExerciseType.LISTEN_AND_CHOOSE))
            val guided = own.indexOfFirst { it.guided }
            val alone = own.indexOfLast { it.type == ExerciseType.CLOZE && !it.guided }
            assertTrue(guided > 1 && alone > guided)
            assertEquals(Purpose.PRACTICE, own[guided].purpose)
            assertEquals(Purpose.LEARNING, own[alone].purpose)
            assertEquals(Reason.VERIFY, own[alone].reason)
        }
        // Two small groups, never a question about the card just read, and the passage once the words are practised.
        assertEquals(List(3) { StepKind.STUDY }, steps.take(3).map { it.kind })
        assertTrue(steps.zipWithNext().none { (a, b) -> a.senseId != null && a.senseId == b.senseId && a.kind == StepKind.STUDY })
        assertTrue(steps.indexOfFirst { it.exerciseId == "q1" } > steps.indexOfLast { it.guided })
        assertTrue(steps.indexOfFirst { it.exerciseId == "q2" } < steps.indexOfFirst { it.reason == Reason.VERIFY })
    }

    @Test
    fun aShortLessonKeepsTheCoreAndDropsEnrichment() {
        val words = listOf("a", "b", "c", "d", "e")
        val task = Material(listOf("t1"), words.toSet(), Material.Kind.TASK, listOf(ExerciseType.SITUATIONAL_RESPONSE))
        val steps = Planner.instruction(input(), words, listOf(task), budgetSeconds = 420)
        assertTrue(steps.none { it.kind == StepKind.PRODUCTION })
        assertEquals(5, steps.count { it.kind == StepKind.STUDY })
        assertEquals(5, steps.count { it.guided })
        assertEquals(5, steps.count { it.reason == Reason.VERIFY })
    }

    @Test
    fun aRecognisedWordThatIsTaughtSkipsPickingItOut() {
        val steps = Planner.instruction(
            input(listOf(SenseState("a", origin = Origin.PREVIOUSLY_EXPOSED, recognisedAtMs = 1))),
            listOf("a", "b", "c"), emptyList(), budgetSeconds = 3600,
        )
        val picked = steps.filter {
            it.type == ExerciseType.WORD_CHOICE || it.type == ExerciseType.MEANING_IN_CONTEXT || it.type == ExerciseType.LISTEN_AND_CHOOSE
        }
        assertEquals(setOf("b", "c"), picked.map { it.senseId }.toSet())
    }

    @Test
    fun weakThemesNeedEvidenceAndEveryFifthChoiceChecksAnUnassessedOne() {
        val pool = (1..6).map { candidate("e$it", topic = "env") } + (1..6).map { candidate("t$it", topic = "tech") } +
            (1..6).map { candidate("w$it", topic = "work") }
        val stats = mapOf(
            "env" to TopicStat(attempts = 7, correct = 1, introduced = 3),
            "tech" to TopicStat(attempts = 10, correct = 9, introduced = 2),
        )
        assertEquals("work", Planner.chooseTheme(pool, emptyMap(), stats, selection = 0))
        val enough = stats + ("env" to TopicStat(attempts = 8, correct = 2, introduced = 3))
        assertEquals("env", Planner.chooseTheme(pool, emptyMap(), enough, selection = 0))
        assertEquals("work", Planner.chooseTheme(pool, emptyMap(), enough, selection = 4))
    }

    @Test
    fun aWeakAreaComesFirstAndEqualKnowledgeGoesToTheLessTaughtTopic() {
        val pool = (1..6).map { candidate("e$it", topic = "env") } + (1..6).map { candidate("t$it", topic = "tech") }
        val strongTech = mapOf("env" to TopicStat(10, 3, introduced = 4), "tech" to TopicStat(10, 9, introduced = 2))
        val strongEnv = mapOf("env" to TopicStat(10, 9, introduced = 2), "tech" to TopicStat(10, 3, introduced = 4))
        assertEquals("env", Planner.chooseTheme(pool, emptyMap(), strongTech, selection = 0))
        assertEquals("tech", Planner.chooseTheme(pool, emptyMap(), strongEnv, selection = 0))
        val equal = mapOf("env" to TopicStat(10, 8, introduced = 9), "tech" to TopicStat(10, 8, introduced = 2))
        assertEquals("tech", Planner.chooseTheme(pool, emptyMap(), equal, selection = 0))
    }

    @Test
    fun aNewExamChangesWhatComesNextButKeepsEveryReview() {
        val states = listOf(instructed("mitigate", 3, due = 0))
        // The new goal's words don't include the taught one and rank "allocate" first.
        val pool = listOf(candidate("drainage", relevance = 1), candidate("allocate", relevance = 4, order = 1))
        assertEquals(listOf("mitigate"), Planner.recovery(input(states, pool), 600).map { it.senseId })
        assertEquals(listOf("allocate", "drainage"), Planner.newCandidates(input(states, pool), 5).map { it.senseId })
    }

    @Test
    fun recognisingAWordWellLeavesItsRecallDue() {
        val memory = { due: Long -> ChannelMemory(30.0, 3.0, today - 3, todayStart - 3 * DAY, 3, today + due, 6, 0, "e") }
        val state = instructed("viable", 30, due = null)
            .copy(memory = mapOf(Channel.RECEPTIVE to memory(40), Channel.PRODUCTIVE to memory(0)), delayedFreshSuccess = true)
        val steps = Planner.recovery(input(listOf(state)), 600)
        assertEquals(1, steps.size)
        assertTrue(steps.single().type in setOf(ExerciseType.CLOZE, ExerciseType.DEFINITION_RECALL))
    }

    @Test
    fun aThinSupplyGivesWhatThereIsWithoutRepeats() {
        val pool = listOf(candidate("a", topic = "work"), candidate("b", topic = "work", order = 1))
        assertEquals(listOf("a", "b"), Planner.newCandidates(input(candidates = pool), 8).map { it.senseId })
        assertEquals("work", Planner.chooseTheme(pool, emptyMap(), emptyMap(), selection = 0))
        val known = pool.map { SenseState(it.senseId, origin = Origin.PREVIOUSLY_KNOWN, lastEventAtMs = 1) }
        assertTrue(Planner.newCandidates(input(known, pool), 8).isEmpty())
        assertEquals(null, Planner.chooseTheme(pool, known.associateBy { it.senseId }, emptyMap(), selection = 0))
    }

    /**
     * Comparison on matched synthetic learners: each already knows common words more often than rare ones.
     * Using what a recall check found should waste far fewer introductions than teaching in fixed or
     * frequency order, even with slips and lucky guesses in the check.
     */
    @Test
    fun usingCheckResultsWastesFewerIntroductionsThanFixedOrFrequencyOrder() {
        var planner = 0
        var fixed = 0
        var frequency = 0
        repeat(20) { seed ->
            val random = Random(seed)
            val pool = (1..400).map { candidate("s$it", band = 1 + random.nextInt(5), order = it) }
            val known = pool.filter { random.nextDouble() < 0.9 - 0.18 * it.band!! + 0.18 }.map { it.senseId }.toSet()
            fixed += pool.take(100).count { it.senseId in known }
            frequency += pool.sortedBy { it.band }.take(100).count { it.senseId in known }

            val states = mutableMapOf<String, SenseState>()
            val introduced = mutableListOf<String>()
            while (introduced.size < 100) {
                val batch = Planner.newCandidates(input(states.values.toList(), pool), count = 8)
                if (batch.isEmpty()) break
                for (candidate in batch) {
                    val succeeds = if (candidate.senseId in known) random.nextDouble() > 0.1 else random.nextDouble() < 0.05
                    val origin = if (succeeds) Origin.PREVIOUSLY_KNOWN else Origin.NEW
                    states[candidate.senseId] = SenseState(candidate.senseId, origin = origin, lastEventAtMs = 1)
                    if (!succeeds && introduced.size < 100) introduced += candidate.senseId
                }
            }
            planner += introduced.count { it in known }
        }
        println("Wasted introductions per 100: planner ${planner / 20}, fixed ${fixed / 20}, frequency ${frequency / 20}")
        assertTrue(planner * 3 < fixed)
        assertTrue(planner * 3 < frequency)
    }

    @Test
    fun aWordLookedUpTodayGetsItsWeekLaterCheckAnotherDay() {
        val looked = instructed("looked", 8, due = 0).copy(exposedAtMs = todayStart + DAY / 3)
        val steps = Planner.recovery(input(listOf(looked)), budgetSeconds = 600)
        assertEquals(listOf(Purpose.SCHEDULED_REVIEW), steps.map { it.purpose })
    }

    @Test
    fun aDelayedCheckWithNoUnseenPromptIsNotPlanned() {
        val states = listOf(instructed("used-up", 8, due = 4), instructed("fresh", 8, due = 4))
        val steps = Planner.recovery(input(states).copy(delayedExhausted = setOf("used-up")), budgetSeconds = 600)
        assertEquals(listOf("fresh"), steps.map { it.senseId })
    }

    @Test
    fun aTaughtWordNeverRecalledInAScheduledWayIsReviewedFromTheNextDay() {
        val taughtYesterday = instructed("yesterday", 1, due = null).copy(introducedDay = today - 1)
        val taughtToday = instructed("today", 0, due = null).copy(introducedDay = today)
        val steps = Planner.recovery(input(listOf(taughtYesterday, taughtToday)), budgetSeconds = 600)
        assertEquals(listOf("yesterday"), steps.map { it.senseId })
        assertEquals(Purpose.SCHEDULED_REVIEW, steps.single().purpose)
    }
}
