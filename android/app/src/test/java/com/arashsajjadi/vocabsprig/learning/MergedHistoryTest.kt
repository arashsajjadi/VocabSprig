package com.arashsajjadi.vocabsprig.learning

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rules that only matter once histories from two devices are replayed together. */
class MergedHistoryTest {
    private val day = 24L * 60 * 60 * 1000

    private fun History.link(time: Long, zone: String, ids: List<String>) =
        LearnerLinked(1, "link", "learner-1", "origin-link", 1, time, zone, -360, ids, zone).also { events += it }

    private fun goal(id: String, event: String, origin: String, seq: Long, at: Long, target: Int, supersedes: List<String> = emptyList()) =
        GoalSet(
            1, event, "learner-1", origin, seq, at, "UTC", 0,
            GoalSpec(id, 1, "general", GoalMetric.RETAINED, target, 30, 127, 0), supersedes,
        )

    @Test
    fun aRevisionMadeOnADeviceWithASlowClockStaysTheCurrentGoal() {
        val first = goal("g1", "a", "phone", 1, at = 2_000, target = 300)
        val revised = goal("g2", "b", "tablet", 1, at = 1_000, target = 500, supersedes = listOf("a"))
        val projection = Projector.project(listOf(first, revised))
        assertEquals("g2", projection.activeGoalId)
        assertEquals(500, projection.activeGoal?.target)
    }

    @Test
    fun aLinkedHistoryCountsStudyDaysInOneZone() {
        // 23:30 in Regina and 09:30 the next morning in Tehran are fifteen minutes apart.
        val regina = History("phone", "America/Regina")
        regina.introduce("s1", regina.at(1, 23, 0))
        regina.answer("s1", regina.at(1, 23, 30))
        val tehran = History("tablet", "Asia/Tehran")
        tehran.answer("s1", regina.at(1, 23, 45))
        val together = regina.events + tehran.events
        assertEquals("separate zones see two days", 2, Projector.project(together).sense("s1").successDays.size)

        regina.link(regina.at(2), "America/Regina", listOf("learner-1"))
        val linked = Projector.project(regina.events + tehran.events)
        assertEquals("America/Regina", linked.studyZone)
        assertEquals(1, linked.sense("s1").successDays.size)
    }

    @Test
    fun aFutureDatedEventIsDeferredWithoutCastingDoubtOnLaterOnes() {
        val history = History()
        history.introduce("s1", history.at(1))
        val wrong = history.answer("s1", history.at(400))
        val right = history.answer("s1", history.at(2))
        val now = history.at(3)

        val projection = Projector.project(history.events, nowMs = now)

        assertEquals(setOf(wrong.eventId), projection.clockSuspect)
        assertEquals(right.eventId, projection.sense("s1").memory.getValue(Channel.PRODUCTIVE).lastEventId)
        // Without a clock to compare against, the jump backwards is what looks wrong.
        assertEquals(setOf(right.eventId), Projector.project(history.events).clockSuspect)
    }

    @Test
    fun aDateAFewDaysAheadIsAmbiguousSoNothingAfterItIsTrustedEarly() {
        val history = History()
        history.introduce("s1", history.at(1))
        val ahead = history.answer("s1", history.at(5))
        val earlier = history.answer("s1", history.at(2))

        val projection = Projector.project(history.events, nowMs = history.at(2))

        assertEquals(setOf(ahead.eventId, earlier.eventId), projection.clockSuspect)
        assertTrue(projection.sense("s1").memory.isEmpty())
    }

    @Test
    fun goalsSetApartNeedAChoiceAndAReplacementSettlesIt() {
        val phone = goal("g-phone", "a", "phone", 1, 1 * day, 500)
        val tablet = goal("g-tablet", "b", "tablet", 1, 2 * day, 800)
        val apart = listOf(phone, tablet)

        assertEquals(listOf(500, 800), Projector.goalChoices(apart).map { it.target })
        assertEquals("the latest is in force meanwhile", 800, Projector.project(apart).activeGoal!!.target)

        val choice = goal("g-phone", "c", "phone", 2, 3 * day, 500, supersedes = listOf("a", "b"))
        assertEquals(listOf(500), Projector.goalChoices(apart + choice).map { it.target })
        assertEquals("g-phone", Projector.project(apart + choice).activeGoalId)

        // The same goal chosen separately on both devices is not a conflict.
        val same = listOf(phone, goal("g-tablet", "d", "tablet", 1, 2 * day, 500))
        assertEquals(1, Projector.goalChoices(same).size)
        assertTrue(Projector.goalHeadEvents(same).size == 2)
    }
}
