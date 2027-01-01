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
    fun aMissedCheckThatNoLessonFollowedIsTaughtBeforeNewChecks() {
        val states = listOf(
            SenseState("missed", origin = Origin.NEW, lastEventAtMs = 1),
            SenseState("known", origin = Origin.PREVIOUSLY_KNOWN, lastEventAtMs = 1),
            SenseState("claimed", origin = Origin.NEW, blindCheckPending = true, lastEventAtMs = 1),
            instructed("taught", 2, due = 1),
        )
        val pool = listOf("fresh", "missed", "known", "claimed", "taught").mapIndexed { index, id -> candidate(id, order = index) }
        assertEquals(listOf("missed"), Planner.untaughtGaps(input(states, pool), 5).map { it.senseId })
        assertEquals(listOf("claimed", "fresh"), Planner.probeCandidates(input(states, pool), 5).map { it.senseId })
    }

    @Test
    fun synonymsAreTaughtInSeparateLessonsUnlessTheOrderIsTheLearners() {
        val pool = listOf("shortage", "scarcity", "surplus").mapIndexed { index, id -> candidate(id, order = index) }
            .map { if (it.senseId == "surplus") it else it.copy(related = setOf("shortage", "scarcity") - it.senseId) }
        assertEquals(listOf("shortage", "surplus"), Planner.probeCandidates(input(candidates = pool), 5).map { it.senseId })
        assertEquals(listOf("surplus"), Planner.probeCandidates(input(candidates = pool), 5, setOf("shortage")).map { it.senseId })
        val missed = listOf("shortage", "scarcity").map { SenseState(it, origin = Origin.NEW, lastEventAtMs = 1) }
        assertEquals(listOf("shortage"), Planner.untaughtGaps(input(missed, pool), 5).map { it.senseId })
        assertEquals(3, Planner.probeCandidates(input(candidates = pool, originalOrder = true), 5).size)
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
    fun probesPreferTheThemeThenFitAndAllowOneStretchWord() {
        val pool = listOf(
            candidate("common", topic = "work", relevance = 3),
            candidate("rare1", band = 5, relevance = 4),
            candidate("rare2", band = 5, relevance = 4),
            candidate("theme", relevance = 1),
            candidate("fit", topic = "work", relevance = 3, band = 4),
        )
        val chosen = Planner.probeCandidates(input(candidates = pool, theme = "env", band = 3), count = 4)
        assertEquals(listOf("rare1", "theme", "common", "fit"), chosen.map { it.senseId })
    }

    @Test
    fun probesSkipRecentlySeenDefinitionsAndKeepOriginalOrderWhenAsked() {
        val seen = SenseState("seen", exposedAtMs = todayStart - 1000)
        val known = SenseState("known", origin = Origin.PREVIOUSLY_KNOWN, lastEventAtMs = 1)
        val claimed = SenseState("claimed", blindCheckPending = true)
        val pool = listOf("a", "seen", "known", "claimed").mapIndexed { i, id -> candidate(id, order = i) }
        val chosen = Planner.probeCandidates(input(listOf(seen, known, claimed), pool, originalOrder = true), count = 4)
        assertEquals(listOf("claimed", "a"), chosen.map { it.senseId })
        assertEquals(Reason.CHECK_YOUR_CLAIM, Planner.probes(chosen, mapOf("claimed" to claimed)).first().reason)
    }

    @Test
    fun instructionTeachesBeforeRetrievalAndUsesMaterialsThatCoverTheWords() {
        val gaps = listOf("mitigate", "drainage", "allocate", "viable", "resilient")
        val notice = Material(listOf("q1", "q2"), setOf("mitigate", "allocate"), Material.Kind.READING,
            listOf(ExerciseType.READING_COMPREHENSION, ExerciseType.INFER_MEANING))
        val task = Material(listOf("t1"), setOf("mitigate", "viable"), Material.Kind.TASK, listOf(ExerciseType.SITUATIONAL_RESPONSE))
        val steps = Planner.instruction(input(), gaps, listOf(notice, task), budgetSeconds = 3600)

        assertEquals(List(5) { StepKind.STUDY }, steps.take(5).map { it.kind })
        assertEquals(listOf("q1", "q2"), steps.subList(5, 7).map { it.exerciseId })
        assertEquals(listOf("mitigate", "viable"), steps.single { it.kind == StepKind.PRODUCTION }.targets)
        assertEquals(List(5) { Reason.VERIFY }, steps.takeLast(5).map { it.reason })
        val retrieval = steps.filter { it.reason == Reason.PRACTISE_NEW_WORD }
        assertEquals(ExerciseType.MATCHING, retrieval.first().type)
        assertEquals(gaps, retrieval.first().targets)
        val single = retrieval.drop(1)
        assertEquals(10, single.size)
        assertTrue(single.zipWithNext().none { (a, b) -> a.senseId == b.senseId })
    }

    @Test
    fun aShortSessionKeepsCoreRetrievalAndDropsEnrichment() {
        val gaps = listOf("a", "b", "c", "d", "e")
        val task = Material(listOf("t1"), gaps.toSet(), Material.Kind.TASK, listOf(ExerciseType.SITUATIONAL_RESPONSE))
        val steps = Planner.instruction(input(), gaps, listOf(task), budgetSeconds = 600)
        assertTrue(steps.none { it.kind == StepKind.PRODUCTION && it.type == ExerciseType.SITUATIONAL_RESPONSE })
        assertEquals(10, steps.count { it.reason == Reason.PRACTISE_NEW_WORD })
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
        assertEquals(listOf("allocate", "drainage"), Planner.probeCandidates(input(states, pool), 5).map { it.senseId })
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
        assertEquals(listOf("a", "b"), Planner.probeCandidates(input(candidates = pool), 8).map { it.senseId })
        assertEquals("work", Planner.chooseTheme(pool, emptyMap(), emptyMap(), selection = 0))
        val known = pool.map { SenseState(it.senseId, origin = Origin.PREVIOUSLY_KNOWN, lastEventAtMs = 1) }
        assertTrue(Planner.probeCandidates(input(known, pool), 8).isEmpty())
        assertEquals(null, Planner.chooseTheme(pool, known.associateBy { it.senseId }, emptyMap(), selection = 0))
    }

    /**
     * A06 comparison on matched synthetic learners: each already knows common words more often than rare
     * ones. Checking before teaching should waste far fewer introductions than teaching in fixed or
     * frequency order, even with slips and lucky guesses in the check.
     */
    @Test
    fun checkingFirstWastesFewerIntroductionsThanFixedOrFrequencyOrder() {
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
                val batch = Planner.probeCandidates(input(states.values.toList(), pool), count = 8)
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
