package com.arashsajjadi.vocabsprig.reports

import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.LearningEvent
import com.arashsajjadi.vocabsprig.learning.Purpose
import com.arashsajjadi.vocabsprig.learning.Skill
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.learning.History as EventLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class MotivationTest {
    private val zone = ZoneId.of("America/Regina")
    private val log = EventLog(zone = zone.id)

    // Day 1 is Sunday 1 March 2026, so day 2 is a Monday.
    private fun day(d: Int) = StudyDay.of(log.at(d), zone)

    private fun history(events: List<LearningEvent> = log.events) = History.replay(events, zone)

    /** Five different first attempts in one sitting. */
    private fun block(on: Int, device: EventLog = log, words: List<String> = listOf("a", "b", "c", "d", "e")) =
        words.forEachIndexed { index, word ->
            device.answer(word, device.at(on, 10, index), purpose = Purpose.DIAGNOSTIC)
        }

    private fun goal(daysMask: Int = 127) =
        GoalSpec("g", 1, "general", GoalMetric.RETAINED, 40, 30, daysMask, 0)

    private fun motivation(today: Int, daysMask: Int = 127, enabled: Boolean = true, events: List<LearningEvent> = log.events) =
        MotivationEngine.build(
            history(events), ReportContext(nowMs = log.at(today, 20), goal = goal(daysMask)), emptyList(), emptySet(), enabled,
        )

    @Test
    fun aDayNeedsFiveDifferentFirstAttemptsInOneSitting() {
        block(1, words = listOf("a", "b", "c", "d"))
        log.answer("d", log.at(1, 10, 6), attempt = 2) // A retry is not a new attempt.
        log.answer("a", log.at(1, 10, 7), purpose = Purpose.DIAGNOSTIC, question = "q-a") // Same question again.
        assertTrue(Consistency.qualifyingDays(history()).isEmpty())

        block(3)
        // Three in the morning and two at night are not one sitting.
        listOf("f", "g", "h").forEachIndexed { i, w -> log.answer(w, log.at(4, 8, i), purpose = Purpose.DIAGNOSTIC) }
        listOf("i", "j").forEachIndexed { i, w -> log.answer(w, log.at(4, 21, i), purpose = Purpose.DIAGNOSTIC) }
        assertEquals(setOf(day(3)), Consistency.qualifyingDays(history()))
    }

    @Test
    fun finishingTheDuePlanCountsEvenWhenItIsSmall() {
        log.introduce("a", log.at(1))
        log.answer("a", log.at(1, 11), purpose = Purpose.LEARNING)
        assertTrue(Consistency.qualifyingDays(history()).isEmpty())
        log.answer("a", log.at(20)) // The only due word.
        assertEquals(setOf(day(20)), Consistency.qualifyingDays(history()))
    }

    @Test
    fun aShorterAssignedSessionCountsOnTheDeviceThatFinishedIt() {
        log.answer("a", log.at(5), purpose = Purpose.DIAGNOSTIC)
        assertEquals(setOf(day(5)), Consistency.qualifyingDays(history(), setOf(day(5), day(6))))
    }

    @Test
    fun theSameDateOnTwoDevicesCountsOnce() {
        block(2)
        val tablet = EventLog(origin = "tablet", zone = zone.id)
        block(2, tablet, listOf("f", "g", "h", "i", "j"))
        val events = log.events + tablet.events
        assertEquals(setOf(day(2)), Consistency.qualifyingDays(history(events)))
        assertEquals(1, motivation(2, events = events)!!.doneThisWeek)
    }

    @Test
    fun restDaysAndOneMissDoNotBreakTheRun() {
        val weekdays = 0b0011111 // Monday to Friday.
        listOf(2, 3, 4, 6).forEach { block(it) } // Mon, Tue, Wed, Fri; Thursday missed.
        block(9) // The next Monday; the weekend was rest.
        val view = motivation(9, weekdays)!!
        assertEquals(5, view.run)
        assertEquals(1, view.doneThisWeek)
        assertEquals(5, view.plannedThisWeek)
        assertEquals(listOf(DayState.DONE, DayState.AHEAD, DayState.AHEAD, DayState.AHEAD, DayState.AHEAD, DayState.REST,
            DayState.REST), view.week.map { it.second })
    }

    @Test
    fun daysBeforeTheFirstStudyAreNotCountedAsPlanned() {
        block(5) // A Thursday.
        val view = motivation(5)!!
        assertEquals(1, view.doneThisWeek)
        assertEquals(4, view.plannedThisWeek)
    }

    @Test
    fun aLongAbsenceInvitesAReturnAndKeepsWhatWasEarned() {
        (2..6).forEach { block(it) }
        val view = motivation(20)!!
        assertEquals(0, view.run)
        assertEquals(5, view.longestRun)
        assertEquals(13, view.missedDays)
    }

    @Test
    fun milestonesAreEarnedOnceAndADeclineStaysVisible() {
        val senses = (1..11).map { "w$it" }
        senses.forEach { log.answer(it, log.at(1, 9), correct = false, purpose = Purpose.DIAGNOSTIC) }
        senses.forEach { log.introduce(it, log.at(1, 10)) }
        senses.forEach { log.answer(it, log.at(2), purpose = Purpose.LEARNING) }
        senses.forEach { log.answer(it, log.at(4)) }
        senses.forEach { log.answer(it, log.at(9), purpose = Purpose.DELAYED_CHECK) }
        log.answer("w1", log.at(30), correct = false)

        val once = log.project().milestones
        assertEquals(setOf("retained.10"), once.keys)
        assertEquals(once, com.arashsajjadi.vocabsprig.learning.Projector.project(log.events + log.events).milestones)

        val view = motivation(31)!!
        assertEquals(11, view.everRetained)
        assertEquals(10, view.retainedNow)
        assertEquals(1, view.waitingForRecovery)
        assertEquals(25, view.nextMilestone)
    }

    @Test
    fun thePersonalTargetIsItsOwnStepOnce() {
        assertEquals(40, MotivationEngine.nextMilestone(25, 40))
        assertEquals(50, MotivationEngine.nextMilestone(40, 40))
        assertEquals(25, MotivationEngine.nextMilestone(10, 25))
        assertNull(MotivationEngine.nextMilestone(1000, null))
    }

    @Test
    fun switchingAchievementsOffHidesThemAll() {
        block(2)
        assertNull(motivation(2, enabled = false))
    }

    @Test
    fun improvementAwardsNeedTwoComparableSetsOnDifferentDays() {
        fun listening(on: Int, correct: Int) = (1..20).forEach {
            log.answer("l$it", log.at(on, 10, it), correct = it <= correct, purpose = Purpose.DIAGNOSTIC)
        }
        listening(2, 10)
        listening(5, 12)
        val skilled = { events: List<LearningEvent> ->
            events.map { if (it is com.arashsajjadi.vocabsprig.learning.AnswerRecorded) it.copy(skill = Skill.LISTENING) else it }
        }
        assertTrue(MotivationEngine.improvements(history(skilled(log.events)), emptyMap()).isEmpty())

        listening(8, 16)
        val improvements = MotivationEngine.improvements(history(skilled(log.events)), emptyMap())
        assertEquals("improved.listening", improvements.single().key)
        assertEquals("Listening improved" to "Listening checks went from 12 of 20 to 16 of 20 right first time.",
            MotivationEngine.evidence("improved.listening", improvements, emptyMap()))
    }

    @Test
    fun thePersonalBestComparesOnlyRecallAfterADayOrMore() {
        val words = (1..20).map { "w$it" }
        words.forEach { log.introduce(it, log.at(1)) }
        words.forEachIndexed { i, w -> log.answer(w, log.at(3, 10, i), correct = i < 12) }
        words.forEachIndexed { i, w -> log.answer(w, log.at(10, 10, i), correct = i < 16) }
        // Perfect answers minutes after teaching, in a third week, are not a better week of recall.
        val fresh = (1..20).map { "n$it" }
        fresh.forEach { log.introduce(it, log.at(17)) }
        fresh.forEachIndexed { i, w -> log.answer(w, log.at(17, 10, i + 1), purpose = Purpose.LEARNING) }

        val best = motivation(18)!!.personalBest!!
        assertEquals(Tally(16, 20), best.best)
        assertEquals(Tally(), best.thisWeek)
    }

    @Test
    fun theWeeklyChallengeComesFromAShownGapBeforeThisWeek() {
        val topics = (1..30).associate { "w$it" to if (it <= 12) "environment" else "housing" }
        topics.keys.forEach { log.introduce(it, log.at(1)) }
        // Environment: 6 of 12 right after a week; Housing: all right.
        topics.keys.toList().forEachIndexed { index, word ->
            log.answer(word, log.at(9, 10, index), correct = !(index < 6))
        }
        val context = ReportContext(nowMs = log.at(16), goal = goal(), topicOf = topics, topicTitles = mapOf("environment" to "Environment"))
        val view = MotivationEngine.build(history(), context, emptyList(), emptySet(), true)!!
        assertEquals(Challenge("environment", "Environment", 10, 0), view.challenge)

        log.answer("w1", log.at(16, 9)) // Right on the first try this week.
        val later = MotivationEngine.build(history(), context, emptyList(), emptySet(), true)!!
        assertEquals(1, later.challenge!!.progress)
    }
    @Test
    fun daysAwayAreRestDaysAndNeverBreakARun() {
        val qualified = setOf(100L, 101L, 106L)
        assertEquals(1, Consistency.currentRun(106, 127, qualified, 100))
        assertEquals(3, Consistency.currentRun(106, 127, qualified, 100, away = 102L..105L))
        assertEquals(3, Consistency.longestRun(106, 127, qualified, 100, away = 102L..105L))
        assertEquals(0, Consistency.missedSinceLast(106, 127, setOf(101L), away = 102L..105L))
    }
}
