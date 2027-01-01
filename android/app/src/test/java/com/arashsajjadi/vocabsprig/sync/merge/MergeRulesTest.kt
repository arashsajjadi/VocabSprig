package com.arashsajjadi.vocabsprig.sync.merge

import org.junit.Assert.assertNotNull
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.GoalSet
import com.arashsajjadi.vocabsprig.learning.DataErased
import com.arashsajjadi.vocabsprig.learning.EventCodec
import com.arashsajjadi.vocabsprig.learning.History
import com.arashsajjadi.vocabsprig.learning.LearningEvent
import com.arashsajjadi.vocabsprig.learning.PersonalEntrySaved
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MergeRulesTest {
    private fun stored(events: List<LearningEvent>) =
        events.map { StoredEvent(it.eventId, it.originId, it.originSeq, EventCodec.digest(it)) }

    private fun classify(incoming: List<LearningEvent>, local: List<LearningEvent>, erasures: Erasures = Erasures()) =
        runBlocking { MergeRules.classify(incoming, stored(local), erasures) { null } }

    @Test
    fun holdingsSeeAMissingSevenDespiteAnEight() {
        val mine = Holdings.of((1L..6L).map { "o" to it } + ("o" to 8L))
        assertEquals(6, mine.contiguous("o"))
        assertEquals(listOf(listOf(1L, 6L), listOf(8L, 8L)), mine.toWire().getValue("o"))
        assertEquals(listOf(7L..7L), mine.gaps().rangesOf("o"))
        assertFalse(mine.contains("o", 7))

        val peer = Holdings.of((1L..8L).map { "o" to it })
        assertEquals("only the gap is owed", listOf(7L..7L), (peer - mine).rangesOf("o"))
        assertTrue(peer.covers(mine))
        assertFalse(mine.covers(peer))
        assertEquals(peer, mine + Holdings.of(listOf("o" to 7L)))
        assertEquals(mine, Holdings.fromWire(mine.toWire()))
    }

    @Test
    fun rangeArithmeticHandlesSeveralOriginsAndPartialOverlaps() {
        val mine = Holdings.fromWire(mapOf("a" to listOf(listOf(1L, 10L)), "b" to listOf(listOf(5L, 9L))))
        val theirs = Holdings.fromWire(mapOf("a" to listOf(listOf(3L, 4L), listOf(8L, 20L)), "c" to listOf(listOf(1L, 1L))))
        assertEquals(listOf(1L..2L, 5L..7L), (mine - theirs).rangesOf("a"))
        assertEquals(listOf(5L..9L), (mine - theirs).rangesOf("b"))
        assertEquals(listOf(1L..20L), (mine + theirs).rangesOf("a"))
        assertEquals(1L, (theirs - mine).rangesOf("c").single().first)
        assertEquals(0, mine.contiguous("b"))
        for (bad in listOf(listOf(0L, 1L), listOf(3L, 2L), listOf(1L), listOf(1L, Long.MAX_VALUE))) {
            assertTrue("$bad", runCatching { Holdings.fromWire(mapOf("a" to listOf(bad))) }.isFailure)
        }
    }

    @Test
    fun repeatsAreIgnoredAndConflictsAreSetAside() {
        val history = History()
        val first = history.introduce("s1", history.at(1))
        val second = history.answer("s1", history.at(1, 11))
        val local = listOf(first, second)

        val again = classify(local, local)
        assertEquals(2, again.duplicates)
        assertTrue(again.fresh.isEmpty() && again.rejected.isEmpty())

        // The same id with different content, and a different event in an occupied sequence slot.
        val changed = second.copy(activeMs = 9)
        val squatter = second.copy(eventId = "other-id")
        val result = classify(listOf(changed, squatter), local)
        assertEquals(listOf(MergeRules.DIFFERENT_CONTENT, MergeRules.SEQUENCE_TAKEN), result.rejected.map { it.reason })
        assertTrue(result.fresh.isEmpty())
    }

    @Test
    fun aRepeatInsideOneBatchIsSeenToo() {
        val history = History()
        val event = history.introduce("s1", history.at(1))
        val result = classify(listOf(event, event, event.copy(senseId = "s2")), emptyList())
        assertEquals(listOf<LearningEvent>(event), result.fresh)
        assertEquals(1, result.duplicates)
        assertEquals(MergeRules.DIFFERENT_CONTENT, result.rejected.single().reason)
    }

    @Test
    fun anOlderWayOfWritingAnEventIsNotAConflict() {
        val history = History()
        val event = history.introduce("s1", history.at(1))
        val stored = listOf(StoredEvent(event.eventId, event.originId, event.originSeq, "digest-of-old-json"))
        val result = runBlocking {
            MergeRules.classify(listOf(event), stored, Erasures()) { EventCodec.digest(event) }
        }
        assertEquals(1, result.duplicates)
        assertTrue(result.rejected.isEmpty())
    }

    @Test
    fun badFieldsAreRejectedWithoutTouchingTheRest() {
        val history = History()
        val good = history.introduce("s1", history.at(1))
        val answer = history.answer("s1", history.at(2))
        val bad = listOf(
            answer.copy(originSeq = 0),
            answer.copy(activeMs = -1),
            answer.copy(occurredAtUtcMs = -5),
            answer.copy(senseId = "x".repeat(200)),
            answer.copy(eventId = "has space"),
        )
        val result = classify(bad + good, emptyList())
        assertEquals(bad.size, result.rejected.size)
        assertEquals(listOf<LearningEvent>(good), result.fresh)
        assertNull(MergeRules.problem(good))
    }

    @Test
    fun aPlannedAbsenceNeedsBothDaysAndASaneLength() {
        fun goal(from: Long?, to: Long?) = GoalSet(
            1, "goal-event", "learner-1", "origin-a", 1, 1_000, "UTC", 0,
            GoalSpec("g", 1, "general", GoalMetric.RETAINED, 100, 30, 127, 0, awayFromDay = from, awayToDay = to),
        )
        assertNull(MergeRules.problem(goal(null, null)))
        assertNull(MergeRules.problem(goal(10, 20)))
        assertNotNull(MergeRules.problem(goal(10, null)))
        assertNotNull(MergeRules.problem(goal(0, 100_000)))
    }

    @Test
    fun erasedEntriesAreScrubbedTheSameWayEverywhere() {
        val history = History()
        val entry = PersonalEntrySaved(
            1, "p1", "learner-1", "origin-a", 90, history.at(1), "UTC", 0, "mine", "zeitgeist", "noun",
            "the spirit of an age", "a private example",
        )
        val erase = DataErased(1, "e1", "learner-1", "origin-a", 91, history.at(2), "UTC", 0, "personal_entry", listOf("mine"))
        val erasures = Erasures.of(listOf(erase))

        val scrubbed = erasures.scrub(entry) as PersonalEntrySaved
        assertEquals("", scrubbed.lemma)
        assertNull(scrubbed.example)

        // A device that already scrubbed its copy sees a stale full copy as the same record, not a conflict.
        val result = classify(listOf(entry), listOf(scrubbed), erasures)
        assertEquals(1, result.duplicates)
        assertTrue(result.rejected.isEmpty())
        // Without the tombstone it would be a conflict.
        assertEquals(1, classify(listOf(entry), listOf(scrubbed)).rejected.size)
    }
}
