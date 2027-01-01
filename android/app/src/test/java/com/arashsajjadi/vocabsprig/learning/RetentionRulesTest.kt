package com.arashsajjadi.vocabsprig.learning

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Acceptance rows A07 and A08: evidence, retention, lapse and replay. */
class RetentionRulesTest {
    private val s = "vs.s.1"

    /** Baseline miss, lesson on day 1, successes on days 1, 3 and a fresh check on day 8. */
    private fun qualifyingHistory(dayEightHour: Int = 11, dayEightMinute: Int = 0) = History().apply {
        answer(s, at(1, 9), correct = false, purpose = Purpose.DIAGNOSTIC, rating = null)
        introduce(s, at(1, 10))
        answer(s, at(1, 10, 30), purpose = Purpose.LEARNING)
        answer(s, at(3), channel = Channel.RECEPTIVE)
        answer(s, at(8, dayEightHour, dayEightMinute), purpose = Purpose.DELAYED_CHECK)
    }

    @Test
    fun exposureAndImmediateSuccessOnDayOneIsNotRetained() {
        val h = History()
        h.answer(s, h.at(1, 9), correct = false, purpose = Purpose.DIAGNOSTIC, rating = null)
        h.introduce(s, h.at(1, 10))
        h.answer(s, h.at(1, 10, 1), purpose = Purpose.LEARNING)
        val state = h.project().sense(s)
        assertEquals(Lifecycle.CONSOLIDATING, state.lifecycle)
        assertNull(state.retainedAtMs)
        assertEquals(Origin.NEW, state.origin)
        assertEquals(1, state.successDays.size)
    }

    @Test
    fun threeDaysProductiveRecallAndFreshWeekLaterCheckRetains() {
        val state = qualifyingHistory().project().sense(s)
        assertEquals(Lifecycle.RETAINED, state.lifecycle)
        assertTrue(state.isRetainedHere)
        assertNotNull(state.firstRetainedAtMs)
    }

    @Test
    fun oneMinuteBeforeOneHundredSixtyEightHoursDoesNotQualify() {
        // Instruction was 1 March 10:00, so 8 March 09:59 is 167 h 59 m later.
        val early = qualifyingHistory(dayEightHour = 9, dayEightMinute = 59).project().sense(s)
        assertEquals(Lifecycle.CONSOLIDATING, early.lifecycle)
        assertFalse(early.delayedFreshSuccess)
        val onTime = qualifyingHistory(dayEightHour = 10, dayEightMinute = 0).project().sense(s)
        assertEquals(Lifecycle.RETAINED, onTime.lifecycle)
    }

    @Test
    fun repeatedStemIsNotAFreshDelayedCheck() {
        val h = History()
        h.answer(s, h.at(1, 9), correct = false, purpose = Purpose.DIAGNOSTIC, rating = null)
        h.introduce(s, h.at(1, 10))
        h.answer(s, h.at(1, 11), purpose = Purpose.LEARNING, stem = "A")
        h.answer(s, h.at(3), stem = "B")
        h.answer(s, h.at(9), stem = "A", purpose = Purpose.DELAYED_CHECK)
        assertFalse(h.project().sense(s).delayedFreshSuccess)
        h.answer(s, h.at(10), stem = "C", purpose = Purpose.DELAYED_CHECK)
        assertTrue(h.project().sense(s).isRetainedHere)
    }

    @Test
    fun recognitionOnlyHistoryNeverRetains() {
        val h = History()
        h.answer(s, h.at(1, 9), correct = false, channel = Channel.RECEPTIVE, purpose = Purpose.DIAGNOSTIC, rating = null)
        h.introduce(s, h.at(1, 10))
        for (day in listOf(1, 3, 9, 20)) h.answer(s, h.at(day, 12), channel = Channel.RECEPTIVE)
        val state = h.project().sense(s)
        assertEquals(Lifecycle.CONSOLIDATING, state.lifecycle)
        assertNull(state.memory[Channel.PRODUCTIVE])
    }

    @Test
    fun baselineDecidesOriginAndOneReceptiveGuessProvesNothing() {
        val known = History()
        known.answer(s, known.at(1), purpose = Purpose.DIAGNOSTIC, rating = null)
        assertEquals(Origin.PREVIOUSLY_KNOWN, known.project().sense(s).origin)

        val guess = History()
        guess.answer(s, guess.at(1), channel = Channel.RECEPTIVE, purpose = Purpose.DIAGNOSTIC, rating = null)
        assertEquals(Origin.UNKNOWN, guess.project().sense(s).origin)

        val dontKnow = History()
        dontKnow.answer(
            s, dontKnow.at(1), correct = false, purpose = Purpose.DIAGNOSTIC, rating = null,
            result = AnswerResult.DONT_KNOW,
        )
        assertEquals(Origin.NEW, dontKnow.project().sense(s).origin)

        val untested = History()
        untested.introduce(s, untested.at(1))
        assertEquals(Origin.PREVIOUSLY_EXPOSED, untested.project().sense(s).origin)
    }

    @Test
    fun recallWithTheFirstLettersIsAskedAgainWithoutThem() {
        val h = History()
        h.claim(s, h.at(1))
        h.answer(s, h.at(3), purpose = Purpose.DIAGNOSTIC, rating = null, cued = true)
        val cued = h.project().sense(s)
        assertEquals("the letters carry part of the answer", Origin.UNKNOWN, cued.origin)
        assertTrue(cued.blindCheckPending)
        assertEquals(h.at(3), cued.cuedRecallAtMs)
        assertTrue("no scheduling from an untaught word", cued.memory.isEmpty())

        h.answer(s, h.at(5), purpose = Purpose.DIAGNOSTIC, rating = null)
        val unaided = h.project().sense(s)
        assertEquals(Origin.PREVIOUSLY_KNOWN, unaided.origin)
        assertFalse(unaided.blindCheckPending)
    }

    @Test
    fun aClaimConfirmedBlindBeforeTeachingOutweighsAnEarlierMiss() {
        val h = History()
        h.answer(s, h.at(1, 9), correct = false, purpose = Purpose.DIAGNOSTIC, rating = null)
        h.claim(s, h.at(1, 9, 1))
        h.answer(s, h.at(1, 9, 2), purpose = Purpose.DIAGNOSTIC, rating = null)
        val state = h.project().sense(s)
        assertEquals(Origin.PREVIOUSLY_KNOWN, state.origin)
        assertFalse(state.blindCheckPending)

        val unclaimed = History()
        unclaimed.answer(s, unclaimed.at(1, 9), correct = false, purpose = Purpose.DIAGNOSTIC, rating = null)
        unclaimed.answer(s, unclaimed.at(1, 9, 2), purpose = Purpose.DIAGNOSTIC, rating = null)
        assertEquals("a second guess alone does not erase the gap", Origin.NEW, unclaimed.project().sense(s).origin)
    }

    @Test
    fun seeingTheDefinitionDefersTheBlindCheck() {
        val h = History()
        h.claim(s, h.at(1, 9))
        h.expose(s, h.at(1, 9, 5))
        h.answer(s, h.at(1, 9, 10), purpose = Purpose.DIAGNOSTIC, rating = null)
        val sameDay = h.project().sense(s)
        assertEquals("an exposed learner cannot confirm prior knowledge", Origin.UNKNOWN, sameDay.origin)
        assertTrue(sameDay.blindCheckPending)
        h.answer(s, h.at(3), purpose = Purpose.DIAGNOSTIC, rating = null)
        val later = h.project().sense(s)
        assertEquals(Origin.PREVIOUSLY_KNOWN, later.origin)
        assertFalse(later.blindCheckPending)
    }

    @Test
    fun anAuditMissOnARetainedWordIsALapse() {
        val h = qualifyingHistory()
        h.answer(s, h.at(20), correct = false, purpose = Purpose.AUDIT, rating = null)
        assertEquals(Lifecycle.LAPSED, h.project().sense(s).lifecycle)
    }

    @Test
    fun anAuditMissOnAWordKnownBeforeMakesItAGapThatStaysKnownBefore() {
        val h = History()
        h.answer(s, h.at(1), purpose = Purpose.DIAGNOSTIC, rating = null)
        h.answer(s, h.at(9), correct = false, purpose = Purpose.AUDIT, rating = null)
        val state = h.project().sense(s)
        assertEquals(Origin.PREVIOUSLY_KNOWN, state.origin)
        assertTrue(LessonRules.isGap(state))
        assertNull(Audit.pool(state))
    }

    @Test
    fun aVerifiedLapseRemovesCreditUntilTheFailedChannelIsRevalidatedLater() {
        val h = qualifyingHistory()
        val retainedAt = h.project().sense(s).firstRetainedAtMs
        h.answer(s, h.at(20), correct = false)
        val lapsed = h.project().sense(s)
        assertEquals(Lifecycle.LAPSED, lapsed.lifecycle)
        assertNull(lapsed.retainedAtMs)
        assertEquals(retainedAt, lapsed.firstRetainedAtMs)
        assertEquals(1, lapsed.lapseCount)

        h.answer(s, h.at(20, 12), purpose = Purpose.PRACTICE)
        assertEquals(Lifecycle.RELEARNING, h.project().sense(s).lifecycle)
        h.answer(s, h.at(20, 15))
        assertEquals("same day cannot revalidate", Lifecycle.RELEARNING, h.project().sense(s).lifecycle)
        h.answer(s, h.at(21), channel = Channel.RECEPTIVE)
        assertEquals("the other channel cannot revalidate", Lifecycle.RELEARNING, h.project().sense(s).lifecycle)
        h.answer(s, h.at(22))
        val recovered = h.project().sense(s)
        assertEquals(Lifecycle.RETAINED, recovered.lifecycle)
        assertNotNull(recovered.recoveredAtMs)
        assertEquals(retainedAt, recovered.firstRetainedAtMs)
        assertEquals(1, recovered.lapseCount)
    }

    @Test
    fun hintsRetriesPracticeAndSkipsNeverCreateEvidence() {
        val h = History()
        h.introduce(s, h.at(1))
        h.answer(s, h.at(2), hint = true)
        h.answer(s, h.at(3), attempt = 2)
        h.answer(s, h.at(4), purpose = Purpose.PRACTICE)
        h.answer(s, h.at(5), result = AnswerResult.SKIPPED, rating = null)
        h.answer(s, h.at(6), result = AnswerResult.INTERRUPTED, rating = null)
        val state = h.project().sense(s)
        assertTrue(state.successDays.isEmpty())
        assertTrue(state.memory.isEmpty())
        assertEquals(Lifecycle.LEARNING, state.lifecycle)
    }

    @Test
    fun recognitionSuccessDoesNotMoveTheProductiveSchedule() {
        val h = History()
        h.introduce(s, h.at(1))
        h.answer(s, h.at(1, 11), purpose = Purpose.LEARNING)
        val before = h.project().sense(s).memory.getValue(Channel.PRODUCTIVE)
        h.answer(s, h.at(5), channel = Channel.RECEPTIVE, rating = Rating.Easy)
        val after = h.project().sense(s).memory
        assertEquals(before, after.getValue(Channel.PRODUCTIVE))
        assertNotNull(after[Channel.RECEPTIVE])
    }

    @Test
    fun oneOutstandingOpportunityAdvancesAChannelOnce() {
        val phone = History("phone")
        phone.introduce(s, phone.at(1))
        phone.answer(s, phone.at(1, 11), purpose = Purpose.LEARNING)
        val due = phone.project().sense(s).opportunityId(Channel.PRODUCTIVE)
        val tablet = History("tablet")
        phone.answer(s, phone.at(4), opportunity = due)
        tablet.answer(s, tablet.at(4, 18), correct = false, opportunity = due)
        val merged = Projector.project(phone.events + tablet.events).sense(s)
        assertEquals("phone answered first, so it advanced the schedule", 2, merged.memory.getValue(Channel.PRODUCTIVE).reps)
        assertEquals(Lifecycle.CONSOLIDATING, merged.lifecycle)
        assertTrue("the later conflicting miss asks for a fresh check", merged.needsFreshCheck)
        assertEquals(merged, Projector.project(tablet.events + phone.events.reversed()).sense(s))
    }

    @Test
    fun threeFailuresInFiveFlagsADifferentApproach() {
        val h = History()
        h.introduce(s, h.at(1))
        h.answer(s, h.at(1, 11), purpose = Purpose.LEARNING)
        h.answer(s, h.at(3), correct = false)
        h.answer(s, h.at(4), correct = false)
        assertFalse(h.project().sense(s).needsNewApproach)
        h.answer(s, h.at(5), correct = false)
        assertTrue(h.project().sense(s).needsNewApproach)
    }

    @Test
    fun invalidatingAQuestionRebuildsWithoutIt() {
        val h = History()
        h.introduce(s, h.at(1))
        h.answer(s, h.at(1, 11), purpose = Purpose.LEARNING, question = "good")
        h.answer(s, h.at(3), correct = false, question = "broken")
        assertEquals(Lifecycle.LAPSED, h.project().sense(s).lifecycle)
        h.invalidate("broken", h.at(4))
        assertEquals(Lifecycle.CONSOLIDATING, h.project().sense(s).lifecycle)
    }

    @Test
    fun aClockThatJumpsBackwardsDefersThatEvidence() {
        val h = History()
        h.introduce(s, h.at(5))
        val bad = h.answer(s, h.at(2), purpose = Purpose.LEARNING)
        val projection = h.project()
        assertTrue(bad.eventId in projection.clockSuspect)
        assertTrue(projection.sense(s).memory.isEmpty())
    }

    @Test
    fun replayIsIndependentOfDeliveryOrderAndDuplicates() {
        val events = qualifyingHistory().apply { answer(s, at(30), correct = false) }.events
        val expected = Projector.project(events)
        val shuffled = events.shuffled(java.util.Random(7)) + events.take(3)
        assertEquals(expected, Projector.project(shuffled))
    }

    @Test
    fun retentionTargetComesFromTheStoredSchedulerConfiguration() {
        val strict = History()
        strict.introduce(s, strict.at(1))
        strict.answer(s, strict.at(1, 11), purpose = Purpose.LEARNING, config = SchedulerConfig.idFor(0.97))
        val relaxed = History()
        relaxed.introduce(s, relaxed.at(1))
        relaxed.answer(s, relaxed.at(1, 11), purpose = Purpose.LEARNING, config = SchedulerConfig.idFor(0.8))
        val strictDue = strict.project().sense(s).memory.getValue(Channel.PRODUCTIVE).intervalDays
        val relaxedDue = relaxed.project().sense(s).memory.getValue(Channel.PRODUCTIVE).intervalDays
        assertTrue("higher retention means shorter intervals ($strictDue vs $relaxedDue)", strictDue < relaxedDue)
        assertEquals(0.9, SchedulerConfig.retentionOf(SchedulerConfig.BASE)!!, 0.0)
        assertNull(SchedulerConfig.retentionOf("rules.fsrs7"))
    }

    @Test
    fun aMissAfterAHintStillCounts() {
        val h = History()
        h.introduce(s, h.at(1))
        h.answer(s, h.at(1, 11), purpose = Purpose.LEARNING)
        h.answer(s, h.at(3), correct = false, hint = true)
        val state = h.project().sense(s)
        assertEquals(Lifecycle.LAPSED, state.lifecycle)
        assertEquals(1, state.lapseCount)
    }

    @Test
    fun theWeekLaterCheckMustBeRecalledNotPicked() {
        val h = History()
        h.introduce(s, h.at(1))
        h.answer(s, h.at(1, 11), purpose = Purpose.LEARNING)
        h.answer(s, h.at(3))
        h.answer(s, h.at(9), channel = Channel.RECEPTIVE)
        assertFalse(h.project().sense(s).delayedFreshSuccess)
        h.answer(s, h.at(10), purpose = Purpose.DELAYED_CHECK)
        assertTrue(h.project().sense(s).delayedFreshSuccess)
    }

    @Test
    fun unaidedPracticeRecordsTheSkillButSchedulesNothing() {
        val h = History()
        h.introduce(s, h.at(1))
        h.answer(s, h.at(2), purpose = Purpose.PRACTICE, skill = Skill.SPELLING)
        h.answer(s, h.at(3), purpose = Purpose.PRACTICE, skill = Skill.SPELLING, correct = false)
        h.answer(s, h.at(4), purpose = Purpose.PRACTICE, skill = Skill.SPELLING, hint = true)
        val state = h.project().sense(s)
        assertEquals(1 to 2, state.skills.getValue(Skill.SPELLING).let { it.successes to it.attempts })
        assertTrue(state.memory.isEmpty())
        assertTrue(state.successDays.isEmpty())
    }

    @Test
    fun lookingAWordUpAfterAnsweringDoesNotUndoTheAnswer() {
        val h = History()
        h.expose(s, h.at(2, 10, 1))
        h.answer(s, h.at(2, 10, 2), purpose = Purpose.DIAGNOSTIC, rating = null, answeredAt = h.at(2, 10))
        assertEquals(Origin.PREVIOUSLY_KNOWN, h.project().sense(s).origin)
    }

    @Test
    fun aWeekLaterCheckTheDayAfterALookupDoesNotCount() {
        val h = History()
        h.answer(s, h.at(1, 9), correct = false, purpose = Purpose.DIAGNOSTIC, rating = null)
        h.introduce(s, h.at(1, 10))
        h.answer(s, h.at(1, 10, 30), purpose = Purpose.LEARNING)
        h.answer(s, h.at(3), channel = Channel.RECEPTIVE)
        h.expose(s, h.at(7, 20))
        h.answer(s, h.at(8, 11), purpose = Purpose.DELAYED_CHECK)
        assertFalse(h.project().sense(s).delayedFreshSuccess)
        h.answer(s, h.at(10), purpose = Purpose.DELAYED_CHECK)
        assertTrue(h.project().sense(s).delayedFreshSuccess)
    }
}
