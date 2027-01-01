package com.arashsajjadi.vocabsprig.sync

import com.arashsajjadi.vocabsprig.data.learner.ConversationEntity
import com.arashsajjadi.vocabsprig.data.learner.Join
import com.arashsajjadi.vocabsprig.data.learner.MessageEntity
import com.arashsajjadi.vocabsprig.data.learner.erase
import com.arashsajjadi.vocabsprig.data.learner.merge
import com.arashsajjadi.vocabsprig.learning.AnswerRecorded
import com.arashsajjadi.vocabsprig.learning.AnswerResult
import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.LearningEvent
import com.arashsajjadi.vocabsprig.learning.MembershipAdded
import com.arashsajjadi.vocabsprig.learning.PersonalEntrySaved
import com.arashsajjadi.vocabsprig.sync.merge.Erasures
import com.arashsajjadi.vocabsprig.sync.merge.Holdings
import com.arashsajjadi.vocabsprig.sync.merge.MergeRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Exchanges between real databases through real encrypted files. */
@RunWith(RobolectricTestRunner::class)
class SyncEngineTest {
    private val devices = mutableListOf<TestDevice>()

    private fun device(name: String, zone: String = "America/Regina") = TestDevice(name, zone).also { devices += it }

    @After
    fun close() = devices.forEach { it.close() }

    private fun words(range: IntRange) = range.map { "s%02d".format(it) }

    /** A second device that joined the first one before either studied. */
    private suspend fun pair(): Pair<TestDevice, TestDevice> {
        val phone = device("phone")
        val tablet = device("tablet")
        phone.goal(100)
        val joined = tablet.receive(phone.file())
        assertEquals(1, joined.added)
        assertTrue("the second device takes over the first one's history", joined.joined)
        return phone to tablet
    }

    private suspend fun TestDevice.study(senses: List<String>, day: Int, hour: Int = 10) {
        senses.forEachIndexed { index, sense ->
            clock.at(day, hour, index)
            store.introduce(sense, 1)
            clock.at(day, hour + 1, index)
            answer(sense)
        }
    }

    private suspend fun assertConverged(first: TestDevice, vararg others: TestDevice) {
        // Convergence is defined for one evaluation time.
        val now = (listOf(first) + others).maxOf { it.clock.now }
        (listOf(first) + others).forEach { it.clock.now = now }
        val expected = first.canonical()
        for (other in others) {
            val actual = other.canonical()
            for ((key, value) in expected) assertEquals("$key on ${other.name}", value, actual[key])
        }
    }

    @Test
    fun thirtyAndTwentyWordsWithTenSharedBecomeFortyAndFiftyAttempts() = runBlocking {
        val (phone, tablet) = pair()
        phone.study(words(1..30), day = 2)
        tablet.study(words(21..40), day = 2, hour = 14)

        val fromPhone = phone.file()
        val intoTablet = tablet.receive(fromPhone)
        val intoPhone = phone.receive(tablet.file())

        for (device in listOf(phone, tablet)) {
            assertEquals(40, device.store.allSenseStates().size)
            assertEquals(50, device.db.dao().allAttempts().size)
        }
        assertEquals(60, intoTablet.added)
        assertEquals(40, intoPhone.added)
        assertConverged(phone, tablet)

        // The same files again change nothing.
        val before = tablet.canonical()
        val again = tablet.receive(fromPhone)
        assertEquals(false, again.joined)
        assertEquals(0, again.added)
        assertEquals(61, again.duplicates)
        assertEquals(0, again.conflicts)
        assertEquals(before, tablet.canonical())
    }

    @Test
    fun weeksApartClockChangesAndEqualTimesConverge() = runBlocking {
        val (phone, tablet) = pair()
        phone.study(listOf("a"), day = 2)
        tablet.receive(phone.file())
        for (day in listOf(3, 9, 33)) {
            phone.clock.at(day)
            phone.answer("a")
        }
        tablet.clock.at(3)
        tablet.answer("a", AnswerResult.INCORRECT) // Same instant as the phone's answer.
        tablet.clock.at(10)
        tablet.answer("a")
        tablet.clock.at(1, 8) // Set back nine days.
        tablet.answer("a")
        tablet.clock.at(34)

        phone.clock.at(34)
        phone.receive(tablet.file())
        tablet.receive(phone.file())
        assertConverged(phone, tablet)
        assertEquals("the answer after the clock went back", 1, phone.engine.overview().doubtfulTimes)
        val memory = phone.store.senseState("a").memory.getValue(Channel.PRODUCTIVE)
        assertTrue(memory.intervalDays > 0 && memory.lastReviewDay <= memory.dueDay)
    }

    @Test
    fun oneOutstandingReviewAnsweredOnBothDevicesAdvancesOnce() = runBlocking {
        val (phone, tablet) = pair()
        phone.study(listOf("a"), day = 2)
        tablet.receive(phone.file())
        val repsBefore = phone.store.senseState("a").memory.getValue(Channel.PRODUCTIVE).reps

        phone.clock.at(5, 9)
        phone.answer("a")
        tablet.clock.at(5, 20)
        tablet.answer("a", AnswerResult.INCORRECT)
        phone.receive(tablet.file())
        tablet.receive(phone.file())

        assertConverged(phone, tablet)
        val state = phone.store.senseState("a")
        assertEquals(repsBefore + 1, state.memory.getValue(Channel.PRODUCTIVE).reps)
        assertTrue("the later miss asks for a fresh check", state.needsFreshCheck)
        assertEquals("both attempts are kept", 3, phone.db.dao().allAttempts().size)
    }

    @Test
    fun differentGoalsAreShownUntilOneIsChosen() = runBlocking {
        val (phone, tablet) = pair()
        phone.clock.at(2)
        phone.goal(200, "goal-phone")
        tablet.clock.at(3)
        tablet.goal(300, "goal-phone")

        val result = phone.receive(tablet.file())
        assertEquals(2, result.goalChoices)
        tablet.receive(phone.file())
        assertEquals(phone.engine.goalChoices(), tablet.engine.goalChoices())
        assertConverged(phone, tablet)

        // Choosing on one device settles it on both.
        val chosen = phone.engine.goalChoices().first { it.target == 200 }
        phone.clock.at(4)
        phone.store.setGoal(chosen)
        tablet.receive(phone.file())
        assertEquals(1, tablet.engine.goalChoices().size)
        assertEquals(200, tablet.store.activeGoal()?.target)
        assertConverged(phone, tablet)
    }

    @Test
    fun wordsThisDeviceDoesNotHaveKeepTheirEvidence() = runBlocking {
        val (phone, tablet) = pair()
        phone.study(listOf("known", "from-a-pack"), day = 2)
        tablet.missingWords = setOf("from-a-pack")
        val preview = tablet.engine.preview(tablet.open(phone.file()))
        assertEquals(1, preview.unknownWords)
        assertEquals(2, preview.newWords)
        val result = tablet.receive(phone.file())
        assertEquals(1, result.unknownWords)
        assertEquals(1, tablet.store.senseState("from-a-pack").memory.getValue(Channel.PRODUCTIVE).reps)
    }

    @Test
    fun deletedPrivateDataDoesNotComeBack() = runBlocking {
        val (phone, tablet) = pair()
        phone.clock.at(2)
        phone.store.merge(
            listOf(
                PersonalEntrySaved(
                    1, "p1", phone.db.dao().learner()!!.id, "lists", 1, phone.clock.now, "UTC", 0,
                    entryId = "mine", lemma = "secretword", gloss = "a private meaning",
                ),
                MembershipAdded(
                    1, "m1", phone.db.dao().learner()!!.id, "lists", 2, phone.clock.now, "UTC", 0,
                    collectionId = "c1", collectionTitle = "My private list", ref = "mine", position = 1,
                ),
            ),
            join = { Join.Same },
        )
        tablet.receive(phone.file())
        val staleFile = tablet.file()

        phone.clock.at(3)
        phone.store.erase(Erasures.PERSONAL_ENTRY, listOf("mine"))
        phone.store.erase(Erasures.COLLECTION, listOf("c1"))
        val stale = phone.receive(staleFile)
        assertEquals("a stale copy is a repeat, not a conflict", 0, stale.conflicts)
        tablet.receive(phone.file())

        for (device in listOf(phone, tablet)) {
            val text = device.db.dao().allEventJson().joinToString()
            assertFalse(device.name, "secretword" in text || "private" in text)
            assertTrue(device.db.dao().memberships().isEmpty())
        }
        assertFalse("secretword" in tablet.file().decodeToString())
        assertConverged(phone, tablet)
    }

    @Test
    fun threeDevicesPassHistoryAround() = runBlocking {
        val (a, b) = pair()
        val c = device("third")
        c.receive(a.file())
        a.study(listOf("from-a"), day = 2)
        b.study(listOf("from-b"), day = 3)
        c.study(listOf("from-c"), day = 4)

        b.receive(a.file()) // A to B,
        c.receive(b.file()) // B to C, which carries A's work along,
        a.receive(c.file()) // and C back to A.
        b.receive(a.file())
        c.receive(b.file())
        assertConverged(a, b, c)
        assertEquals(3, c.store.allSenseStates().size)
    }

    @Test
    fun aMissingSequenceNumberIsAskedForAndFilled() = runBlocking {
        val (phone, tablet) = pair()
        phone.study(words(1..4), day = 2) // Phone events 2..9 after the goal.
        val origin = phone.db.dao().currentDevice()!!.originId
        tablet.receive(phone.file(ExportOptions(peerHas = Holdings.of(listOf(origin to 7L)))))

        val have = tablet.engine.holdings()
        assertEquals(6, have.contiguous(origin))
        assertTrue(have.contains(origin, 8))
        assertEquals(listOf(7L..7L), have.gaps().rangesOf(origin))
        val manifest = phone.open(tablet.file()).manifest
        assertEquals(mapOf(origin to listOf(listOf(7L, 7L))), manifest.requested)

        val reply = tablet.receive(phone.file(ExportOptions(peerHas = Holdings.fromWire(manifest.received))))
        assertEquals(1, reply.added)
        assertEquals(9, tablet.engine.holdings().contiguous(origin))
        assertConverged(phone, tablet)
    }

    @Test
    fun answersGivenWhileAnExchangeIsMergedAreKept() = runBlocking {
        val (phone, tablet) = pair()
        words(1..40).forEach { phone.answer(it) }
        val staged = tablet.open(phone.file())
        tablet.clock.now = maxOf(tablet.clock.now, staged.manifest.createdAt) + 60_000
        val here = words(41..50)
        val during = mutableListOf<Job>()
        tablet.store.merge(staged.events, join = {
            // The merge holds the write lock now, so these arrive while it is running.
            here.forEach { during += launch(Dispatchers.Default) { tablet.answer(it) } }
            Thread.sleep(200)
            assertTrue("an answer did not wait for the merge", during.none { it.isCompleted })
            Join.Same
        })
        during.joinAll()

        val answered = tablet.store.events().filterIsInstance<AnswerRecorded>().map { it.senseId }
        assertEquals((words(1..40) + here).sorted(), answered.sorted())
        suspend fun projection() = tablet.store.allSenseStates() to tablet.db.dao().allMemory().toSet()
        val live = projection()
        val replayed = tablet.canonical() // Rebuilds from the events first.
        assertEquals("the live projection differs from a replay", live, projection())
        phone.receive(tablet.file())
        val other = phone.canonical()
        for ((key, value) in replayed) assertEquals(key, value, other[key])
    }

    @Test
    fun everyOrderAndRepeatGivesTheSameResult() = runBlocking {
        val (a, b) = pair()
        val c = device("third")
        c.receive(a.file())
        a.study(listOf("shared", "from-a"), day = 2)
        b.study(listOf("shared", "from-b"), day = 2, hour = 11)
        c.clock.at(2, 12)
        c.answer("shared", AnswerResult.DONT_KNOW)
        c.goal(50, "goal-third")

        val files = listOf(a.file(), b.file(), c.file())
        val orders = listOf("012", "021", "102", "120", "201", "210")
        val results = orders.map { order ->
            val target = device("order$order")
            for (i in order) target.receive(files[i - '0'])
            for (i in order.reversed()) target.receive(files[i - '0'])
            target.canonical()
        }
        for ((index, result) in results.withIndex()) {
            for ((key, value) in results[0]) assertEquals("$key in order ${orders[index]}", value, result[key])
        }
    }

    @Test
    fun separateHistoriesNeedConfirmationAndKeepTheirSources() = runBlocking {
        val phone = device("phone")
        val tablet = device("tablet", "Europe/Paris")
        phone.study(listOf("a", "b"), day = 2)
        tablet.study(listOf("b", "c"), day = 2, hour = 3)

        val file = phone.file()
        assertEquals(Relation.SEPARATE, tablet.engine.preview(tablet.open(file)).relation)
        val before = tablet.canonical()
        assertTrue(runCatching { tablet.receive(file) }.exceptionOrNull() is SeparateHistoriesException)
        assertEquals(before, tablet.canonical())

        tablet.receive(file, mergeSeparate = true)
        assertEquals(3, tablet.store.allSenseStates().size)
        // The first device confirms too, because the reply brings an identity it has never seen.
        val reply = tablet.file()
        assertEquals(Relation.SEPARATE, phone.engine.preview(phone.open(reply)).relation)
        phone.receive(reply, mergeSeparate = true)
        tablet.receive(phone.file(), mergeSeparate = true)

        assertEquals(tablet.canonical()["senses"], phone.canonical()["senses"])
        assertEquals("one study zone for one learner", tablet.canonical()["zone"], phone.canonical()["zone"])
        val origins = phone.db.dao().sequences().map { it.originId }.toSet()
        assertEquals("both sources are kept", 2, origins.size)
    }

    @Test
    fun conflictingRecordsAreSetAsideAndACopiedOriginIsRetired() = runBlocking {
        val (phone, tablet) = pair()
        phone.study(listOf("a"), day = 2)
        tablet.receive(phone.file())
        val before = tablet.canonical()

        val answer = phone.store.events().filterIsInstance<AnswerRecorded>().single()
        val outcome = tablet.store.merge(listOf<LearningEvent>(answer.copy(result = AnswerResult.INCORRECT)), { Join.Same })
        assertEquals(MergeRules.DIFFERENT_CONTENT, outcome.rejected.single().reason)
        assertEquals("a corrupt record is never a learner failure", before, tablet.canonical())
        assertEquals(1, tablet.engine.overview().conflicts)
        tablet.engine.discardConflicts()
        assertEquals(0, tablet.engine.overview().conflicts)

        // Someone copied the phone's data: a record arrives under this device's own origin.
        val own = phone.db.dao().currentDevice()!!
        phone.store.merge(listOf<LearningEvent>(answer.copy(eventId = "copy", originSeq = own.nextSeq)), { Join.Same })
        assertNotEquals(own.originId, phone.db.dao().currentDevice()!!.originId)
    }

    @Test
    fun conversationsTravelOnlyWhenIncluded() = runBlocking {
        val (phone, tablet) = pair()
        phone.db.dao().saveConversation(ConversationEntity("chat", null, "Tutor", 1, 2))
        phone.db.dao().saveMessage(MessageEntity("m1", "chat", "user", "private question", 1, null, null, false, false))

        tablet.receive(phone.file())
        assertTrue(tablet.db.dao().conversations().isEmpty())

        val withChats = phone.file(ExportOptions(includeConversations = true))
        assertEquals(1, tablet.engine.preview(tablet.open(withChats)).conversations)
        tablet.receive(withChats)
        assertEquals("private question", tablet.db.dao().messages("chat").single().text)

        phone.clock.at(3)
        phone.store.erase(Erasures.CONVERSATION, listOf("chat"))
        tablet.receive(phone.file())
        assertTrue(tablet.db.dao().conversations().isEmpty() && tablet.db.dao().messages("chat").isEmpty())
        // The old file cannot bring the chat back.
        tablet.receive(withChats)
        assertTrue(tablet.db.dao().conversations().isEmpty())
    }

    @Test
    fun receiptsAreConfirmedOnlyByWhatTheOtherSideReportsHolding() = runBlocking {
        val (phone, tablet) = pair()
        val tabletId = tablet.db.dao().currentDevice()!!.originId
        phone.study(listOf("a"), day = 2)
        phone.file() // Shared, but nothing says it arrived.
        phone.receive(tablet.file())
        assertEquals(2, phone.engine.overview().peers.single { it.originId == tabletId }.unconfirmed)

        tablet.receive(phone.file())
        phone.receive(tablet.file())
        assertEquals(0, phone.engine.overview().peers.single { it.originId == tabletId }.unconfirmed)
        assertTrue(phone.db.dao().allReceipts().all { it.acknowledgedAt != null })
    }
}
