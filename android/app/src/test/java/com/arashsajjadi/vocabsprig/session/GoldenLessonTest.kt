package com.arashsajjadi.vocabsprig.session

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.data.AppClock
import com.arashsajjadi.vocabsprig.data.content.ContentRepository
import com.arashsajjadi.vocabsprig.data.learner.AnswerInput
import com.arashsajjadi.vocabsprig.data.learner.LearnerDatabase
import com.arashsajjadi.vocabsprig.data.learner.LearnerStore
import com.arashsajjadi.vocabsprig.data.learner.MembershipEntity
import com.arashsajjadi.vocabsprig.data.learner.SessionEntity
import com.arashsajjadi.vocabsprig.data.learner.SessionItemEntity
import com.arashsajjadi.vocabsprig.data.sources.SourceRepository
import com.arashsajjadi.vocabsprig.data.sources.TrustList
import com.arashsajjadi.vocabsprig.exercises.Exercise
import com.arashsajjadi.vocabsprig.exercises.ExerciseType
import com.arashsajjadi.vocabsprig.exercises.Interaction
import com.arashsajjadi.vocabsprig.exercises.Response
import com.arashsajjadi.vocabsprig.learning.AnswerRecorded
import com.arashsajjadi.vocabsprig.learning.EventCodec
import com.arashsajjadi.vocabsprig.reports.History
import com.arashsajjadi.vocabsprig.reports.ReportService
import com.arashsajjadi.vocabsprig.learning.AnswerResult
import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.Lifecycle
import com.arashsajjadi.vocabsprig.learning.Origin
import com.arashsajjadi.vocabsprig.learning.PlannedStep
import com.arashsajjadi.vocabsprig.learning.Practice
import com.arashsajjadi.vocabsprig.learning.Purpose
import com.arashsajjadi.vocabsprig.learning.Skill
import com.arashsajjadi.vocabsprig.learning.Reason
import com.arashsajjadi.vocabsprig.learning.StepKind
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.learning.TierProbe
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDateTime
import java.time.ZoneId

/** The first lesson of the specification, run end to end against the packaged content. */
@RunWith(RobolectricTestRunner::class)
class GoldenLessonTest {
    private val zone = ZoneId.of("America/Regina")

    private class Calendar(private val zoneId: ZoneId) : AppClock {
        var now = 0L
        fun at(day: Int) {
            now = LocalDateTime.of(2027, 3, 1, 9, 0).plusDays((day - 1).toLong()).atZone(zoneId).toInstant().toEpochMilli()
        }
        fun tick() {
            now += 20_000
        }
        override fun nowMs(): Long = now
        override fun zone(): ZoneId = zoneId
    }

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val calendar = Calendar(zone).apply { at(1) }
    private lateinit var db: LearnerDatabase
    private lateinit var store: LearnerStore
    private lateinit var content: ContentRepository

    @Before
    fun open() {
        db = Room.inMemoryDatabaseBuilder(context, LearnerDatabase::class.java).allowMainThreadQueries().build()
        store = LearnerStore(db, calendar)
        content = ContentRepository(context, db.dao())
    }

    @After
    fun close() = db.close()

    private fun engine() = SessionEngine(store, content, db.dao(), calendar)

    private fun correct(exercise: Exercise): Response {
        val payload = exercise.payload
        return when (exercise.type.interaction) {
            Interaction.CHOICE -> Response.Choice(payload.correct!!)
            Interaction.TYPED, Interaction.DICTATION -> Response.Typed(payload.accepted.first())
            Interaction.ORDER -> Response.Order(payload.orders.first())
            Interaction.MATCH -> Response.Matches(payload.parts.indices.associateWith { it })
            Interaction.CORRECTION -> if (payload.unchanged) Response.Unchanged else Response.Typed(payload.accepted.first())
            else -> error("unexpected ${exercise.type}")
        }
    }

    /** Plays a whole session; probes get "I don't know", everything else is answered correctly. */
    private suspend fun play(
        engine: SessionEngine,
        sessionId: String,
        canListen: (Exercise) -> Boolean = { true },
    ): List<String> {
        val seen = mutableListOf<String>()
        repeat(200) {
            calendar.tick()
            when (val item = engine.view(sessionId)!!.item ?: return seen) {
                is ItemView.Study -> {
                    seen += "study:${item.detail.sense.lemma}"
                    engine.studied(sessionId)
                }
                is ItemView.Question -> {
                    if (item.feedback != null) {
                        engine.proceed(sessionId)
                    } else {
                        seen += "${item.state.step.kind}:${item.exercise.type.code}"
                        val probe = item.state.step.kind == StepKind.PROBE
                        val response = if (probe) Response.DontKnow else correct(item.exercise)
                        engine.answer(sessionId, response, 5_000, canListen(item.exercise))
                    }
                }
                is ItemView.Production -> {
                    seen += "production:${item.exercise.type.code}"
                    engine.productionDone(sessionId, spoken = false, activeMs = 60_000)
                }
            }
        }
        error("session did not finish")
    }

    /** Studies every card until a question waits for an answer. */
    private suspend fun untilQuestion(engine: SessionEngine, sessionId: String): ItemView.Question {
        repeat(100) {
            calendar.tick()
            when (val item = engine.view(sessionId)!!.item) {
                is ItemView.Study -> engine.studied(sessionId)
                is ItemView.Question -> if (item.feedback != null) engine.proceed(sessionId) else return item
                is ItemView.Production -> engine.productionDone(sessionId, spoken = false, activeMs = 60_000)
                null -> error("the session ended without another question")
            }
        }
        error("no question")
    }

    /** Unaided recall before any teaching, as a later check of a recognised word records it. */
    private suspend fun recallBeforeTeaching(senseId: String) {
        val exercise = content.exercisesFor(senseId).first { it.type == ExerciseType.CLOZE }
        store.recordAnswer(
            AnswerInput(
                senseId = senseId, senseRevision = content.sense(senseId)!!.revision, questionId = exercise.id,
                questionRevision = exercise.revision, exercise = exercise.type.code, channel = Channel.PRODUCTIVE,
                skill = null, purpose = Purpose.DIAGNOSTIC, result = AnswerResult.CORRECT, hintUsed = false,
                attemptIndex = 1, independent = true, activeMs = 5_000, stemId = exercise.family, responseMode = "typed",
                attemptToken = "check-$senseId",
            ),
        )
    }

    private suspend fun goal(profile: String = "celpip-general") = store.setGoal(
        GoalSpec(
            "g", 0, profile, GoalMetric.RETAINED, 1200, 60, 127,
            startDay = StudyDay.of(calendar.now, zone), deadlineDay = StudyDay.of(calendar.now, zone) + 29,
        ),
    )

    private val golden = listOf("mitigate", "drainage", "allocate", "viable", "resilient")

    @Test
    fun aGoalThatNamesAListFollowsItsOrder() = runBlocking {
        goal()
        val sources = SourceRepository(db, store, content, calendar, { TrustList.EMPTY }, { Long.MAX_VALUE })
        val list = sources.createCollection("My order")
        // The list starts with its least relevant word, which the adaptive order would leave for later.
        val last = content.candidates(store.activeGoal()!!, "starter-flood").minBy { it.relevance }.senseId
        (listOf(last) + (senseIds() - last)).forEach { sources.addSense(list, it) }
        store.setGoal(store.activeGoal()!!.copy(collectionIds = listOf(list)))
        val engine = engine()
        val id = (engine.start(SessionRequest()) as StartResult.Started).sessionId
        calendar.tick()
        val first = engine.view(id)!!.item as ItemView.Study
        assertEquals(last, first.detail.sense.id)
    }

    @Test
    fun thePlanShownBeforeStartingIsTheLessonThatRuns() = runBlocking {
        store.setGoal(
            GoalSpec("g", 0, "celpip-general", GoalMetric.RETAINED, 600, 20, 127, StudyDay.of(calendar.now, zone)),
        )
        val engine = engine()
        // Today, the first-lesson screen and Learn all ask for "the next lesson".
        val preview = engine.preview(SessionRequest())!!
        assertEquals(preview, engine.preview(SessionRequest()))
        val id = (engine.start(SessionRequest()) as StartResult.Started).sessionId
        val taught = play(engine, id).filter { it.startsWith("study:") }.distinct()
        assertEquals(preview.newWords, taught.size)
    }

    @Test
    fun retriesAndSkipsAreNotEvidence() = runBlocking {
        goal()
        val engine = engine()
        val id = (engine.start(SessionRequest(collectionId = "starter-flood")) as StartResult.Started).sessionId
        val first = untilQuestion(engine, id)
        engine.answer(id, Response.DontKnow, 5_000, true)
        engine.retry(id)
        calendar.tick()
        engine.answer(id, correct(first.exercise), 5_000, true)
        engine.proceed(id)
        val tries = db.dao().allAttempts().filter { it.questionId == first.exercise.id }
        assertEquals(listOf("DONT_KNOW", "CORRECT"), tries.map { it.result })
        assertEquals(listOf(Purpose.LEARNING.name, Purpose.PRACTICE.name), tries.map { it.purpose })
        val second = untilQuestion(engine, id).exercise.senseId!!
        val before = store.senseState(second).memory
        engine.skip(id)
        assertEquals(before, store.senseState(second).memory)
        assertTrue(db.dao().allAttempts().any { it.senseId == second && it.result == "SKIPPED" })
    }

    @Test
    fun aSecondMissShowsHowTheWordIsUsed() = runBlocking {
        goal()
        val engine = engine()
        val id = (engine.start(SessionRequest(collectionId = "starter-flood")) as StartResult.Started).sessionId
        calendar.tick()
        val first = untilQuestion(engine, id)
        val once = engine.answer(id, Response.DontKnow, 5_000, true)!!
        engine.retry(id)
        calendar.tick()
        val twice = engine.answer(id, Response.DontKnow, 5_000, true)!!
        assertTrue("${first.exercise.senseId}: ${twice.closerLook}", twice.closerLook.size > once.closerLook.size)
    }

    @Test
    fun withoutAVoiceNoQuestionNeedsSound() = runBlocking {
        goal()
        val engine = SessionEngine(store, content, db.dao(), calendar, capabilities = { Capabilities(canSpeak = false) })
        val id = (engine.start(SessionRequest(collectionId = "starter-flood")) as StartResult.Started).sessionId
        val types = mutableSetOf<ExerciseType>()
        repeat(200) {
            calendar.tick()
            when (val item = engine.view(id)!!.item ?: return@repeat) {
                is ItemView.Study -> engine.studied(id)
                is ItemView.Production -> engine.productionDone(id, spoken = false, activeMs = 60_000)
                is ItemView.Question -> if (item.feedback != null) {
                    engine.proceed(id)
                } else {
                    types += item.exercise.type
                    val answer = if (item.state.step.kind == StepKind.PROBE) Response.DontKnow else correct(item.exercise)
                    engine.answer(id, answer, 5_000, false)
                }
            }
        }
        assertTrue("$types", ExerciseType.CLOZE in types)
        val audio = listOf(ExerciseType.LISTEN_AND_CHOOSE, ExerciseType.DICTATION, ExerciseType.LISTEN_AND_COMPLETE)
        assertTrue("$types", types.none { it in audio })
    }

    @Test
    fun otherSensesOfAWordAreRelatedSoTheyAreTaughtApart() = runBlocking {
        goal()
        val candidates = content.candidates(store.activeGoal()!!)
        val senses = content.senses(candidates.map { it.senseId })
        val (first, second) = candidates.filter { senses[it.senseId]?.lemma == "address" }
        assertTrue(second.senseId in first.related && first.senseId in second.related)
    }

    private suspend fun senseIds() = content.collectionSenseIds("starter-flood").take(5)

    @Test
    fun wordsALevelCheckFoundUnknownAreTaughtFirstWithoutAnotherCheck() = runBlocking {
        goal()
        val engine = engine()
        place(engine, knows = false)
        val missed = store.allSenseStates().values.filter { it.origin == Origin.NEW }.map { it.senseId }.toSet()
        assertTrue(missed.size >= 5)
        calendar.at(2)
        val lesson = (engine.start(SessionRequest()) as StartResult.Started).sessionId
        val since = calendar.now
        val taught = mutableListOf<String>()
        while (true) {
            calendar.tick()
            when (val item = engine.view(lesson)!!.item ?: break) {
                is ItemView.Study -> {
                    taught += item.detail.sense.id
                    engine.studied(lesson)
                }
                is ItemView.Question -> if (item.feedback != null) engine.proceed(lesson)
                else engine.answer(lesson, correct(item.exercise), 5_000, true)
                is ItemView.Production -> engine.productionDone(lesson, spoken = false, activeMs = 60_000)
            }
        }
        assertTrue("$taught", taught.isNotEmpty() && missed.containsAll(taught))
        assertTrue(db.dao().attemptsBetween(since, Long.MAX_VALUE).none { it.purpose == "DIAGNOSTIC" })
    }

    @Test
    fun aMissedRecallComesBackOnAnotherCardAsPracticeAtMostTwice() = runBlocking {
        goal()
        val engine = engine()
        val id = (engine.start(SessionRequest(collectionId = "starter-flood")) as StartResult.Started).sessionId
        var missed: Pair<String, String>? = null
        val again = mutableListOf<ItemView.Question>()
        repeat(200) {
            calendar.tick()
            when (val item = engine.view(id)!!.item ?: return@repeat) {
                is ItemView.Study -> engine.studied(id)
                is ItemView.Production -> engine.productionDone(id, spoken = false, activeMs = 60_000)
                is ItemView.Question -> if (item.feedback != null) {
                    engine.proceed(id)
                } else {
                    val step = item.state.step
                    if (step.reason == Reason.RELEARN && step.senseId == missed?.first) again += item
                    val miss = step.kind == StepKind.PROBE || step.reason == Reason.RELEARN ||
                        missed == null && step.purpose == Purpose.LEARNING && step.senseId != null
                    if (miss && step.kind != StepKind.PROBE && missed == null) {
                        missed = step.senseId!! to item.exercise.id
                    }
                    engine.answer(id, if (miss) Response.DontKnow else correct(item.exercise), 5_000, true)
                }
            }
        }
        val (sense, card) = missed!!
        assertEquals(2, again.size)
        assertTrue(again.none { it.exercise.id == card })
        assertTrue(again.all { it.state.step.purpose == Purpose.PRACTICE })
        val tries = db.dao().allAttempts().filter { it.senseId == sense && it.questionId == again.first().exercise.id }
        assertTrue(tries.all { it.purpose == Purpose.PRACTICE.name && !it.independent })
    }

    @Test
    fun aWordMissedRepeatedlyShowsItsUseAndIsReAskedOnce() = runBlocking {
        goal()
        val sense = senseIds().first()
        store.introduce(sense, content.sense(sense)!!.revision)
        repeat(3) { i ->
            store.recordAnswer(
                AnswerInput(
                    senseId = sense, senseRevision = content.sense(sense)!!.revision, questionId = "seed-$i",
                    questionRevision = 1, exercise = ExerciseType.CLOZE.code, channel = Channel.PRODUCTIVE, skill = null,
                    purpose = Purpose.LEARNING, result = AnswerResult.INCORRECT, hintUsed = false, attemptIndex = 1,
                    independent = true, activeMs = 5_000, stemId = "seed-$i", responseMode = "typed",
                    attemptToken = "seed-$i",
                ),
            )
        }
        assertTrue(store.senseState(sense).needsNewApproach)

        calendar.at(3)
        val engine = engine()
        val id = (engine.start(SessionRequest()) as StartResult.Started).sessionId
        var closerLook: List<String>? = null
        var reAsked = 0
        repeat(200) {
            calendar.tick()
            when (val item = engine.view(id)!!.item ?: return@repeat) {
                is ItemView.Study -> engine.studied(id)
                is ItemView.Production -> engine.productionDone(id, spoken = false, activeMs = 60_000)
                is ItemView.Question -> if (item.feedback != null) {
                    engine.proceed(id)
                } else {
                    val step = item.state.step
                    if (step.reason == Reason.RELEARN && step.senseId == sense) {
                        reAsked++
                        assertEquals(ExerciseType.LISTEN_AND_CHOOSE, item.exercise.type)
                    }
                    val miss = step.kind == StepKind.PROBE || step.senseId == sense
                    val feedback = engine.answer(id, if (miss) Response.DontKnow else correct(item.exercise), 5_000, true)
                    if (step.senseId == sense && closerLook == null) closerLook = feedback!!.closerLook
                }
            }
        }
        assertTrue("$closerLook", closerLook!!.isNotEmpty())
        assertEquals(1, reAsked)
    }

    @Test
    fun aCheckOffersNoHint() = runBlocking {
        goal()
        val engine = engine()
        val id = (engine.startPlacement() as StartResult.Started).sessionId
        val probe = engine.view(id)!!.item as ItemView.Question
        assertEquals(StepKind.PROBE, probe.state.step.kind)
        assertEquals(ExerciseType.SCREEN_CHOICE, probe.exercise.type)
        engine.hint(id)
        assertFalse((engine.view(id)!!.item as ItemView.Question).state.hintUsed)
    }

    @Test
    fun aSynonymAsksForAnotherWordWithoutRecordingAMiss() = runBlocking {
        goal()
        val engine = engine()
        val id = (engine.start(SessionRequest(collectionId = "starter-flood")) as StartResult.Started).sessionId
        repeat(200) {
            calendar.tick()
            val item = engine.view(id)!!.item
            if (item is ItemView.Study) {
                engine.studied(id)
            } else if (item is ItemView.Question && item.feedback != null) {
                engine.proceed(id)
            } else if (item is ItemView.Question) {
                val synonym = item.exercise.payload.synonyms.firstOrNull()
                if (synonym != null && item.exercise.type.interaction == Interaction.TYPED) {
                    val before = db.dao().allAttempts().size
                    assertNull(engine.answer(id, Response.Typed(synonym), 5_000, true))
                    assertEquals(before, db.dao().allAttempts().size)
                    val again = engine.view(id)!!.item as ItemView.Question
                    assertEquals(synonym, again.state.synonymTried)
                    assertNull(again.feedback)
                    val feedback = engine.answer(id, correct(item.exercise), 5_000, true)
                    assertEquals(AnswerResult.CORRECT, feedback?.result)
                    return@runBlocking
                }
                val probe = item.state.step.kind == StepKind.PROBE
                engine.answer(id, if (probe) Response.DontKnow else correct(item.exercise), 5_000, true)
            } else {
                engine.productionDone(id, spoken = false, activeMs = 60_000)
            }
        }
        error("no recall question with a synonym")
    }

    @Test
    fun aFiveMinuteLessonTeachesOnlyWhatFits() = runBlocking {
        goal()
        val engine = engine()
        val short = engine.start(SessionRequest(collectionId = "starter-flood", minutes = 5)) as StartResult.Started
        val seen = play(engine, short.sessionId)
        assertEquals(3, seen.count { it.startsWith("study:") })
        assertTrue("$seen", seen.none { it.startsWith("PROBE") })
    }

    @Test
    fun aLessonFromAListTeachesOnlyItsWords() = runBlocking {
        goal()
        val engine = engine()
        val id = (engine.start(SessionRequest(collectionId = "starter-flood")) as StartResult.Started).sessionId
        play(engine, id)
        val words = content.collectionSenseIds("starter-flood").toSet()
        val asked = db.dao().allAttempts().map { it.senseId }.filter { it.isNotEmpty() }
        assertTrue(asked.isNotEmpty() && words.containsAll(asked))
    }

    @Test
    fun aWeekLaterTheAuditAsksKnownWordsWithUnseenPromptsAndSchedulesNothing() = runBlocking {
        goal()
        val engine = engine()
        senseIds().forEach { recallBeforeTeaching(it) }
        val lesson = (engine.start(SessionRequest(collectionId = "starter-flood")) as StartResult.Started).sessionId
        play(engine, lesson)
        engine.finish(lesson)
        assertEquals(false, engine.auditDue())

        calendar.at(8)
        assertEquals(true, engine.auditDue())
        val known = senseIds().filter { store.senseState(it).origin == Origin.PREVIOUSLY_KNOWN }
        assertEquals(5, known.size)
        val audit = (engine.start(SessionRequest(audit = true)) as StartResult.Started).sessionId
        val asked = mutableListOf<String>()
        while (true) {
            calendar.tick()
            val item = engine.view(audit)!!.item as? ItemView.Question ?: break
            if (item.feedback == null) {
                asked += item.exercise.id
                engine.answer(audit, correct(item.exercise), 5_000, true)
            } else {
                engine.proceed(audit)
            }
        }
        val summary = engine.finish(audit)!!
        assertEquals("audit", summary.kind)
        assertEquals(5, asked.size)
        assertTrue(asked.all { it.endsWith(".e27-2") || it.endsWith(".e02-a") })
        assertTrue(db.dao().allAttempts().filter { it.questionId in asked }.all { it.purpose == "AUDIT" })
        assertTrue(known.all { store.senseState(it).memory.isEmpty() })
        assertEquals(false, engine.auditDue())

        // Later weeks: the check is offered only while unused prompts remain, never as an empty session.
        var day = 15
        calendar.at(day)
        while (engine.auditDue() && day < 100) {
            val again = (engine.start(SessionRequest(audit = true)) as StartResult.Started).sessionId
            assertTrue(play(engine, again).isNotEmpty())
            engine.finish(again)
            day += 7
            calendar.at(day)
        }
        assertTrue(day < 100)
    }

    @Test
    fun focusedPracticeRepeatsWordsWithoutMovingTheirDates() = runBlocking {
        goal()
        val engine = engine()
        play(engine, (engine.start(SessionRequest(collectionId = "starter-flood")) as StartResult.Started).sessionId)
            .also { engine.finish(db.dao().recentSessions(1).single().id) }
        calendar.at(2)
        assertEquals(StartResult.NothingToLearn, engine.start(SessionRequest(practice = Practice.Difficult)))

        val before = store.allSenseStates().mapValues { it.value.memory }
        val skill = engine.start(SessionRequest(practice = Practice.OneSkill(Skill.COLLOCATION))) as StartResult.Started
        val practised = play(engine, skill.sessionId)
        engine.finish(skill.sessionId)
        assertEquals(List(5) { "EXERCISE:E10" }, practised)
        assertEquals("practice", db.dao().session(skill.sessionId)!!.kind)
        assertEquals("Collocation practice", db.dao().session(skill.sessionId)!!.title)
        assertEquals(before, store.allSenseStates().mapValues { it.value.memory })

        // Two misses in review make a word difficult; practising it asks for recognition, then recall.
        val word = senseIds()[2]
        repeat(2) { miss ->
            calendar.tick()
            store.recordAnswer(
                AnswerInput(
                    senseId = word, senseRevision = 1, questionId = "miss$miss", questionRevision = 1, exercise = "E03",
                    channel = Channel.PRODUCTIVE, skill = null, purpose = Purpose.SCHEDULED_REVIEW,
                    result = AnswerResult.INCORRECT, hintUsed = false, attemptIndex = 1, independent = true,
                    activeMs = 4_000, stemId = "stem$miss", responseMode = "typed", attemptToken = "miss$miss",
                ),
            )
        }
        val afterMisses = store.allSenseStates().mapValues { it.value.memory }
        val difficult = engine.start(SessionRequest(practice = Practice.Difficult)) as StartResult.Started
        assertEquals(listOf("EXERCISE:E02", "EXERCISE:E06"), play(engine, difficult.sessionId))
        assertEquals(afterMisses, store.allSenseStates().mapValues { it.value.memory })
    }

    @Test
    fun soundPairsNeedNoLearnedWords() = runBlocking {
        goal()
        val engine = engine()
        val session = engine.start(SessionRequest(practice = Practice.OneSkill(Skill.PRONUNCIATION))) as StartResult.Started
        assertEquals(List(3) { "EXERCISE:E20" }, play(engine, session.sessionId))
    }

    @Test
    fun skillPracticeReachesSpeakingSummaryAndParaphraseTasks() = runBlocking {
        goal()
        val engine = engine()
        play(engine, (engine.start(SessionRequest(collectionId = "starter-flood")) as StartResult.Started).sessionId)
            .also { engine.finish(db.dao().recentSessions(1).single().id) }
        suspend fun practise(skill: Skill, using: SessionEngine = engine()): List<String> {
            calendar.tick()
            val session = using.start(SessionRequest(practice = Practice.OneSkill(skill))) as StartResult.Started
            return play(using, session.sessionId).also { using.finish(session.sessionId) }
        }
        val speaking = practise(Skill.PRONUNCIATION)
        assertEquals(List(3) { "EXERCISE:E20" }, speaking.take(3))
        assertEquals(listOf("E17", "E18", "E19", "E22", "E17").map { "production:$it" }, speaking.drop(3))
        val listening = practise(Skill.LISTENING)
        assertEquals("production:E14", listening.last())
        val usage = practise(Skill.USAGE)
        assertTrue("$usage", "production:E09" in usage)
        val silent = SessionEngine(store, content, db.dao(), calendar, capabilities = { Capabilities(canSpeak = false) })
        val quiet = practise(Skill.PRONUNCIATION, silent)
        assertTrue("$quiet", quiet.isNotEmpty() && quiet.none { it.endsWith("E18") || it.endsWith("E19") || it.endsWith("E20") })
    }

    /** One packaged item of every exercise type, and some exam variants, answered correctly or completed. */
    @Test
    fun everyExerciseTypeIsAnsweredThroughTheLessonEngine() = runBlocking {
        goal()
        val engine = engine()
        val ids = (1..13).filter { it != 4 }.map { "vs.q.000001.e%02d".format(it) } + listOf(
            "vs.q.p000001.s", "vs.q.000229.item", "vs.q.p000001.4", "vs.q.000001.e17", "vs.q.000001.e18",
            "vs.q.000001.e19", "vs.q.pair.ankle-uncle", "vs.q.000001.e21", "vs.q.000001.e22", "vs.q.000001.task",
            "vs.q.000020.task", "vs.q.000015.task", "vs.q.000004.task", "vs.q.000001.e27-1",
            // Exam forms: letters missing from a word, a Cambridge cloze and word formation, and a dictation.
            "vs.q.000223.item", "vs.q.000175.item", "vs.q.000183.item", "vs.q.000249.item",
            // One definition and four words, in a lesson and in the starting-point check.
            "vs.q.000001.e28", "vs.q.000001.e29",
        )
        val exercises = ids.map { checkNotNull(content.exercise(it)) { it } }
        val matched = senseIds().take(4)
        val steps = exercises.map { exercise ->
            val produced = exercise.type.interaction in setOf(Interaction.WRITE, Interaction.SPEAK, Interaction.DIALOGUE)
            PlannedStep(
                if (produced) StepKind.PRODUCTION else StepKind.EXERCISE, Reason.PRACTISE_TASK, Purpose.PRACTICE,
                senseId = exercise.senseId, type = exercise.type, exerciseId = exercise.id, targets = exercise.payload.targets,
            )
        } + PlannedStep(StepKind.EXERCISE, Reason.PRACTISE_TASK, Purpose.PRACTICE, type = ExerciseType.MATCHING, targets = matched)

        val session = "every-type"
        db.dao().saveSession(
            SessionEntity(session, "practice", calendar.nowMs(), null, store.today(), "active", 1, "Every type", null, 0),
        )
        db.dao().saveItems(
            steps.mapIndexed { position, step ->
                SessionItemEntity(
                    sessionId = session, position = position, kind = step.kind.name, exerciseId = step.exerciseId,
                    senseId = step.senseId, purpose = step.purpose.name, attemptToken = "$session:$position",
                    status = "pending", payload = Json.encodeToString(ItemState.serializer(), ItemState(step, step.exerciseId)),
                )
            },
        )

        val done = mutableListOf<ExerciseType>()
        var current = engine
        while (true) {
            calendar.tick()
            val shown = current.view(session)!!.item ?: break
            // Each step is left and reopened, as after the app was closed, and comes back unchanged.
            current = engine()
            assertEquals(StartResult.Started(session), current.start(SessionRequest()))
            when (val item = current.view(session)!!.item!!) {
                is ItemView.Question -> {
                    assertEquals((shown as ItemView.Question).exercise.id, item.exercise.id)
                    assertEquals(item.exercise.id, shown.feedback?.result, item.feedback?.result)
                    val feedback = item.feedback
                    if (feedback == null) {
                        current.answer(session, correct(item.exercise), 5_000)
                    } else {
                        assertEquals(item.exercise.id, AnswerResult.CORRECT, feedback.result)
                        done += item.exercise.type
                        current.proceed(session)
                    }
                }
                is ItemView.Production -> {
                    assertEquals((shown as ItemView.Production).exercise.id, item.exercise.id)
                    done += item.exercise.type
                    current.productionDone(session, spoken = false, activeMs = 30_000)
                }
                is ItemView.Study -> error("unexpected study card")
            }
        }
        assertEquals(steps.size, done.size)
        assertEquals(ExerciseType.entries.toSet(), done.toSet())
        assertTrue("practice schedules nothing", store.allSenseStates().values.all { it.memory.isEmpty() })
    }

    @Test
    fun everyExamTaskCanBePractisedToTheEnd() = runBlocking {
        goal()
        val engine = engine()
        var practised = 0
        for (profile in content.profiles().filter { it.id != "custom" }) {
            val tasks = content.examTasks(profile.id)
            assertTrue(profile.id, tasks.isNotEmpty())
            for ((task, items) in tasks) {
                calendar.tick()
                val request = SessionRequest(practice = Practice.ExamTask(profile.id, task))
                val session = (engine.start(request) as StartResult.Started).sessionId
                val seen = mutableSetOf<String>()
                while (true) {
                    calendar.tick()
                    when (val item = engine.view(session)!!.item ?: break) {
                        is ItemView.Question -> {
                            val feedback = item.feedback
                            if (feedback == null) {
                                engine.answer(session, correct(item.exercise), 5_000)
                            } else {
                                assertEquals("$task ${item.exercise.id}", AnswerResult.CORRECT, feedback.result)
                                seen += item.exercise.id
                                engine.proceed(session)
                            }
                        }
                        is ItemView.Production -> {
                            seen += item.exercise.id
                            engine.productionDone(session, spoken = false, activeMs = 30_000)
                        }
                        is ItemView.Study -> error("a study card in $task")
                    }
                }
                assertEquals(task, minOf(items.size, 10), seen.size)
                engine.finish(session)
                practised++
            }
        }
        assertTrue("$practised", practised > 60)
        assertTrue("practice schedules nothing", store.allSenseStates().values.all { it.memory.isEmpty() })
    }

    @Test
    fun aWordJustReadAboutCanBePractisedWithoutCountingAsStudied() = runBlocking {
        goal()
        val engine = engine()
        val word = senseIds().first()
        val practice = engine.start(SessionRequest(practice = Practice.Words(setOf(word)))) as StartResult.Started
        assertEquals(listOf("EXERCISE:E02", "EXERCISE:E06"), play(engine, practice.sessionId))
        engine.finish(practice.sessionId)
        val state = store.senseState(word)
        assertEquals(null, state.instructedAtMs)
        assertTrue(state.memory.isEmpty())
        assertEquals("completed", db.dao().session(practice.sessionId)!!.status)
        val days = ReportService(store, content, db.dao(), calendar).completedSessionDays()
        assertTrue("a short practice does not make the day count", days.isEmpty())
    }

    @Test
    fun theFirstLessonTeachesPractisesAndSchedules() = runBlocking {
        goal()
        val engine = engine()
        val start = engine.start(SessionRequest(collectionId = "starter-flood")) as StartResult.Started
        val seen = play(engine, start.sessionId)

        // The first card comes first: nothing is asked about a word before it is taught.
        assertEquals(golden.take(3).map { "study:$it" }, seen.take(3))
        assertEquals(golden.map { "study:$it" }, seen.filter { it.startsWith("study:") })
        assertTrue("$seen", seen.none { it.startsWith("PROBE") })
        assertTrue("picking a word out", "EXERCISE:E28" in seen)
        assertTrue("reading passage", "EXERCISE:E16" in seen)
        assertTrue("word order bridge", "EXERCISE:E07" in seen)
        assertTrue("a sentence of one's own", seen.any { it == "production:E21" })
        assertTrue(db.dao().allAttempts().none { it.purpose == "DIAGNOSTIC" })

        val summary = engine.finish(start.sessionId)!!
        assertEquals(1, ReportService(store, content, db.dao(), calendar).completedSessionDays().size)
        assertEquals(golden, summary.introduced.map { it.lemma })
        assertTrue(!summary.stoppedEarly)
        for (id in senseIds()) {
            val state = store.senseState(id)
            // Taught without a test first, so nothing says the word was new.
            assertEquals(Origin.PREVIOUSLY_EXPOSED, state.origin)
            assertEquals(Lifecycle.CONSOLIDATING, state.lifecycle)
            assertTrue(Channel.PRODUCTIVE in state.memory && Channel.RECEPTIVE in state.memory)
        }
    }

    @Test
    fun aListeningPassageShownAsTextCountsAsReading() = runBlocking {
        goal()
        val engine = engine()
        val id = (engine.start(SessionRequest(collectionId = "starter-flood")) as StartResult.Started).sessionId
        val listening = mutableListOf<String>()
        // No voice for the first listening question, a working one for the rest.
        play(engine, id) { exercise ->
            if (exercise.payload.skill == "listening") listening += exercise.id
            listening.firstOrNull() != exercise.id
        }

        val recorded = db.dao().allAttempts().filter { it.questionId in listening }.associate { it.questionId to it.skill }
        assertTrue("the lesson has listening questions", listening.isNotEmpty())
        assertEquals("READING", recorded[listening.first()])
        assertTrue(listening.drop(1).all { recorded[it] == "LISTENING" })
    }

    @Test
    fun aNewProcessResumesTheSameItemAndRepeatedTapsDoNothing() = runBlocking {
        goal()
        val first = engine()
        val id = (first.start(SessionRequest(collectionId = "starter-flood")) as StartResult.Started).sessionId
        val before = untilQuestion(first, id)
        first.answer(id, Response.DontKnow, 3_000)
        first.answer(id, Response.DontKnow, 3_000)

        val resumed = engine()
        assertEquals(StartResult.Started(id), resumed.start(SessionRequest()))
        val after = resumed.view(id)!!.item as ItemView.Question
        assertEquals(before.exercise.id, after.exercise.id)
        assertTrue(after.feedback != null)
        resumed.proceed(id)
        resumed.proceed(id) // The next item is unanswered; this advances past it without recording anything.
        assertEquals(1, db.dao().allAttempts().size)
    }

    private suspend fun place(engine: SessionEngine, knows: Boolean): String {
        val id = (engine.startPlacement() as StartResult.Started).sessionId
        repeat(40) {
            calendar.tick()
            val item = engine.view(id)!!.item as ItemView.Question? ?: return id
            engine.answer(id, if (knows) correct(item.exercise) else Response.DontKnow, 4_000)
        }
        error("placement did not end")
    }

    @Test
    fun placementClimbsWhenAnswersAreRightAndNotesWhatWasRecognised() = runBlocking {
        goal()
        val engine = engine()
        val id = place(engine, knows = true)
        val result = engine.placementResult(id)!!
        assertTrue("prompts ${result.answered}", result.answered in TierProbe.MIN_PROMPTS..TierProbe.MAX_PROMPTS)
        assertTrue("band ${result.suggestedBand()}", result.suggestedBand()!! >= 4)
        // Picking a word out of four proves recognition only.
        val states = store.allSenseStates().values
        assertTrue(states.any { it.recognisedAtMs != null })
        assertTrue(states.all { it.origin == Origin.UNKNOWN && it.memory.isEmpty() })
    }

    @Test
    fun placementStopsAtItsTimeLimit() = runBlocking {
        goal()
        val engine = engine()
        val id = (engine.startPlacement() as StartResult.Started).sessionId
        var answered = 0
        while (true) {
            calendar.tick()
            val item = engine.view(id)!!.item as ItemView.Question? ?: break
            engine.answer(id, Response.DontKnow, TierProbe.MAX_ACTIVE_MS / 4)
            if (item.feedback == null) answered++
        }
        assertEquals(4, answered)
    }

    @Test
    fun placementDropsWhenWordsAreUnknownAndTeachesNothing() = runBlocking {
        goal()
        val engine = engine()
        val id = place(engine, knows = false)
        val result = engine.placementResult(id)!!
        assertEquals(TierProbe.MIN_BAND, result.suggestedBand())
        assertTrue(store.allSenseStates().values.all { it.origin == Origin.NEW && it.instructedAtMs == null })
    }

    /** Plays a whole check, returning what was asked. [respond] may also skip by returning null. */
    private suspend fun sit(
        engine: SessionEngine,
        guessed: Boolean = false,
        respond: (ItemView.Question) -> Response?,
    ): Pair<String, List<ItemView.Question>> {
        val id = (engine.startPlacement() as StartResult.Started).sessionId
        val asked = mutableListOf<ItemView.Question>()
        repeat(40) {
            calendar.tick()
            val item = engine.view(id)!!.item as ItemView.Question? ?: return id to asked
            asked += item
            val response = respond(item)
            if (response == null) engine.skip(id) else engine.answer(id, response, 4_000, guessed = guessed)
        }
        error("the check did not end")
    }

    @Test
    fun theCheckAsksOnlyComparableSingleWordsThatHaveNotBeenMet() = runBlocking {
        goal()
        val engine = engine()
        // A word the learner has looked at, and one they added to a list of their own.
        val items = content.screeningItems()
        val (looked, listed) = items.filter { it.band == TierProbe.START_BAND }.take(2)
        store.expose(looked.senseId)
        db.dao().saveMemberships(listOf(MembershipEntity("a1", "mine", "Mine", listed.senseId, 0, null, null)))
        val (id, asked) = sit(engine) { correct(it.exercise) }
        assertTrue(asked.size >= TierProbe.MIN_PROMPTS)
        val words = mutableListOf<String>()
        for (item in asked) {
            assertEquals(ExerciseType.SCREEN_CHOICE, item.exercise.type)
            val sense = content.sense(item.exercise.senseId!!)!!
            assertTrue(sense.lemma, sense.kind == "word" && " " !in sense.lemma && sense.band != null)
            assertTrue(item.exercise.payload.options.none { " " in it })
            words += item.exercise.payload.options.map { it.lowercase() }
            assertTrue(item.exercise.senseId !in setOf(looked.senseId, listed.senseId))
        }
        assertEquals("no word is shown twice", words.size, words.toSet().size)
        assertTrue(looked.lemma.lowercase() !in asked.map { content.sense(it.exercise.senseId!!)!!.lemma.lowercase() })
        assertEquals(asked.size, engine.placementResult(id)!!.scored)
    }

    @Test
    fun theFirstQuestionDoesNotDependOnTheGoal() = runBlocking {
        goal()
        val engine = engine()
        val first = (engine.view((engine.startPlacement() as StartResult.Started).sessionId)!!.item as ItemView.Question)
        db.clearAllTables()
        store = LearnerStore(db, calendar)
        calendar.at(1)
        goal(profile = "general")
        val again = engine()
        val other = (again.view((again.startPlacement() as StartResult.Started).sessionId)!!.item as ItemView.Question)
        assertEquals(first.exercise.id, other.exercise.id)
    }

    @Test
    fun skippingEveryQuestionSuggestsNothing() = runBlocking {
        goal()
        val engine = engine()
        val (id, asked) = sit(engine) { null }
        val result = engine.placementResult(id)!!
        assertEquals(TierProbe.MAX_PROMPTS, asked.size)
        assertEquals(TierProbe.MAX_PROMPTS, result.skipped)
        assertEquals(0, result.scored)
        assertNull(result.suggestedBand())
    }

    @Test
    fun aMarkedGuessIsRecordedApartAndCheckedAgainLater() = runBlocking {
        goal()
        val engine = engine()
        val (id, _) = sit(engine, guessed = true) { correct(it.exercise) }
        val result = engine.placementResult(id)!!
        assertEquals(0, result.correct)
        assertTrue(result.guessed > 0)
        assertNull(result.suggestedBand())
        val answers = db.dao().eventRows().map { EventCodec.decode(it.json) }.filterIsInstance<AnswerRecorded>()
        assertTrue(answers.all { it.guessed == true && it.result == AnswerResult.CORRECT })
        // Provisional: a later recall, without choices, settles it. No check result is claimed meanwhile.
        assertTrue(store.allSenseStates().values.all { it.origin == Origin.UNKNOWN && it.memory.isEmpty() })
        val history = History.replay(answers, zone)
        assertTrue(history.checks.isEmpty())
    }

    @Test
    fun aWeekLaterTheDelayedChecksUseHeldOutSentences() = runBlocking {
        goal()
        val engine = engine()
        val first = (engine.start(SessionRequest(collectionId = "starter-flood")) as StartResult.Started).sessionId
        play(engine, first)
        engine.finish(first)

        calendar.at(9)
        // Previewed reviews are counted in words, the unit Today uses for what is due.
        val waiting = db.dao().dueCount(StudyDay.of(calendar.now, zone))
        assertEquals(waiting, engine.preview(SessionRequest(reviewOnly = true))!!.reviews)
        val second = (engine.start(SessionRequest(reviewOnly = true)) as StartResult.Started).sessionId
        val seen = play(engine, second)
        assertTrue(seen.count { it == "EXERCISE:${ExerciseType.DELAYED_RECALL.code}" } == 5)
        engine.finish(second)

        // The third success day comes when the scheduler brings the words back.
        val due = senseIds().maxOf { id -> store.senseState(id).memory.values.maxOf { it.dueDay } }
        calendar.at((due - StudyDay.of(calendar.now, zone)).toInt() + 9)
        val third = (engine.start(SessionRequest(reviewOnly = true)) as StartResult.Started).sessionId
        play(engine, third)
        engine.finish(third)
        for (id in senseIds()) {
            val state = store.senseState(id)
            assertEquals(state.senseId, Lifecycle.RETAINED, state.lifecycle)
            assertTrue(state.origin != Origin.PREVIOUSLY_KNOWN)
        }
    }

    @Test
    fun writingSurvivesAPauseAndIsForgottenWhenTheTaskEnds() = runBlocking {
        goal()
        val engine = engine()
        val id = (engine.start(SessionRequest(collectionId = "starter-flood")) as StartResult.Started).sessionId
        val task = untilWriting(engine, id)
        assertEquals(null, task.draft)
        val written = WritingDraft(text = "We should clear the drains before spring.")
        engine.saveDraft(id, task.token, written)
        engine.interrupt(id)

        assertEquals(written, (engine.view(id)!!.item as ItemView.Production).draft)

        engine.productionDone(id, spoken = false, activeMs = 60_000)
        engine.saveDraft(id, task.token, written)
        assertEquals(null, db.dao().draft("writing:$id:${task.token}"))
    }

    @Test
    fun aReportedWritingTaskIsSetAsideWithItsDraft() = runBlocking {
        goal()
        val engine = engine()
        val id = (engine.start(SessionRequest(collectionId = "starter-flood")) as StartResult.Started).sessionId
        val task = untilWriting(engine, id)
        engine.saveDraft(id, task.token, WritingDraft(text = "Half a sentence"))
        engine.report(id, "ambiguous", null)
        assertEquals(null, db.dao().draft("writing:$id:${task.token}"))
        assertTrue(store.invalidations().any { it.questionId == task.exercise.id })
        assertTrue((engine.view(id)!!.item as? ItemView.Production)?.token != task.token)
    }

    private suspend fun untilWriting(engine: SessionEngine, sessionId: String): ItemView.Production {
        repeat(200) {
            calendar.tick()
            when (val item = engine.view(sessionId)!!.item) {
                is ItemView.Production -> return item
                is ItemView.Study -> engine.studied(sessionId)
                is ItemView.Question -> if (item.feedback != null) {
                    engine.proceed(sessionId)
                } else {
                    val probe = item.state.step.kind == StepKind.PROBE
                    engine.answer(sessionId, if (probe) Response.DontKnow else correct(item.exercise), 5_000)
                }
                null -> error("no writing task")
            }
        }
        error("no writing task")
    }

    /** Plays until the first study card appears, without finishing it. */
    private suspend fun untilStudy(engine: SessionEngine, sessionId: String): ItemView.Study {
        repeat(100) {
            calendar.tick()
            when (val item = engine.view(sessionId)!!.item) {
                is ItemView.Study -> return item
                is ItemView.Question -> if (item.feedback != null) {
                    engine.proceed(sessionId)
                } else {
                    engine.answer(sessionId, Response.DontKnow, 5_000)
                }
                else -> error("expected a study card, got $item")
            }
        }
        error("no study card")
    }

    /** Answers everything correctly until the blind check of a claimed word appears. */
    private suspend fun untilClaimCheck(engine: SessionEngine, sessionId: String): ItemView.Question {
        repeat(100) {
            calendar.tick()
            when (val item = engine.view(sessionId)!!.item) {
                is ItemView.Study -> engine.studied(sessionId)
                is ItemView.Production -> engine.productionDone(sessionId, spoken = false, activeMs = 60_000)
                is ItemView.Question -> when {
                    item.feedback != null -> engine.proceed(sessionId)
                    item.state.step.reason == Reason.CHECK_YOUR_CLAIM -> return item
                    else -> engine.answer(sessionId, correct(item.exercise), 5_000)
                }
                null -> error("the session ended without a claim check")
            }
        }
        error("no claim check")
    }

    /** Claims the first study card's word, then comes back a day later. */
    private suspend fun claimThenReturn(engine: SessionEngine): Pair<String, String> {
        goal()
        val first = (engine.start(SessionRequest(collectionId = "starter-flood")) as StartResult.Started).sessionId
        val senseId = untilStudy(engine, first).detail.sense.id
        val claimedAt = calendar.now
        engine.claimKnown(first)
        play(engine, first)
        val asked = db.dao().attemptsBetween(claimedAt, Long.MAX_VALUE).filter { it.senseId == senseId }
        assertTrue("the card showed the word, so nothing is asked about it now: $asked", asked.isEmpty())
        assertTrue(db.dao().items(first).none { it.senseId == senseId && it.status == "pending" })
        calendar.at(3)
        val second = (engine.start(SessionRequest(collectionId = "starter-flood")) as StartResult.Started).sessionId
        return senseId to second
    }

    @Test
    fun aClaimIsCheckedBlindOnALaterDayNotWhileTheWordIsOnScreen() = runBlocking<Unit> {
        val engine = engine()
        val (senseId, second) = claimThenReturn(engine)
        val check = untilClaimCheck(engine, second)
        assertEquals(senseId, check.exercise.senseId)
        assertTrue("the first check shows the first letter", check.state.step.cue)
        engine.answer(second, correct(check.exercise), 5_000)
        engine.proceed(second)
        assertEquals("guided recall settles nothing yet", Origin.UNKNOWN, store.senseState(senseId).origin)
        play(engine, second)
        engine.finish(second)

        calendar.at(5)
        val third = (engine.start(SessionRequest(collectionId = "starter-flood")) as StartResult.Started).sessionId
        val unaided = untilClaimCheck(engine, third)
        assertEquals(senseId to ExerciseType.DEFINITION_RECALL, unaided.exercise.senseId to unaided.exercise.type)
        assertFalse(unaided.state.step.cue)
        engine.answer(third, correct(unaided.exercise), 5_000)
        engine.proceed(third)
        assertEquals(Origin.PREVIOUSLY_KNOWN, store.senseState(senseId).origin)
        play(engine, third)
        assertNull("a confirmed word is not taught", store.senseState(senseId).instructedAtMs)
    }

    @Test
    fun aFailedClaimCheckTeachesTheWord() = runBlocking<Unit> {
        val engine = engine()
        val (senseId, second) = claimThenReturn(engine)
        assertEquals(senseId, untilClaimCheck(engine, second).exercise.senseId)
        engine.answer(second, Response.DontKnow, 5_000)
        engine.proceed(second)
        play(engine, second)
        assertEquals(Origin.NEW, store.senseState(senseId).origin)
        assertNotNull(store.senseState(senseId).instructedAtMs)
    }

    @Test
    fun recallingAWordAfterFeedbackShowedItIsPracticeAndItComesBackTheNextDay() = runBlocking<Unit> {
        goal()
        val engine = engine()
        val session = (engine.start(SessionRequest(collectionId = "starter-flood")) as StartResult.Started).sessionId
        var missed: String? = null
        repeat(200) {
            calendar.tick()
            when (val item = engine.view(session)!!.item ?: return@repeat) {
                is ItemView.Study -> engine.studied(session)
                is ItemView.Production -> engine.productionDone(session, spoken = false, activeMs = 60_000)
                is ItemView.Question -> {
                    val step = item.state.step
                    val senseId = item.exercise.senseId ?: step.senseId
                    when {
                        item.feedback != null -> engine.proceed(session)
                        step.kind == StepKind.PROBE -> engine.answer(session, Response.DontKnow, 5_000)
                        missed == null && step.purpose == Purpose.LEARNING && senseId != null -> {
                            missed = senseId
                            engine.answer(session, Response.DontKnow, 5_000)
                        }
                        else -> engine.answer(session, correct(item.exercise), 5_000)
                    }
                }
            }
        }
        val senseId = checkNotNull(missed)
        assertNull("recall straight after the answer was shown proves little", store.senseState(senseId).acquiredAtMs)
        calendar.at(2)
        val next = (engine.start(SessionRequest(collectionId = "starter-flood")) as StartResult.Started).sessionId
        assertTrue(db.dao().items(next).any { it.senseId == senseId && it.kind == StepKind.EXERCISE.name })
    }

    @Test
    fun aCorrectAnswerIsDatedWhenItWasGivenNotWhenContinueWasTapped() = runBlocking<Unit> {
        goal()
        val engine = engine()
        val session = (engine.start(SessionRequest(collectionId = "starter-flood")) as StartResult.Started).sessionId
        val probe = untilQuestion(engine, session)
        engine.answer(session, correct(probe.exercise), 5_000)
        val answered = calendar.now
        calendar.now += 60 * 60 * 1000
        engine.proceed(session)
        val attempt = db.dao().attemptsBetween(0, Long.MAX_VALUE).single()
        assertEquals(answered, attempt.occurredAt)
    }

    @Test
    fun aPausedLessonIsReplacedOnlyWhenSomethingCanStartInItsPlace() = runBlocking<Unit> {
        goal()
        val engine = engine()
        val paused = (engine.start(SessionRequest(collectionId = "starter-flood")) as StartResult.Started).sessionId
        val probe = untilQuestion(engine, paused)
        engine.answer(paused, correct(probe.exercise), 5_000)
        engine.interrupt(paused)
        // Nothing has been taught, so there are no difficult words to practise and the paused lesson stays.
        val nothing = SessionRequest(practice = Practice.Difficult)
        assertEquals(StartResult.NothingToLearn, engine.start(nothing, replacing = true))
        assertEquals("interrupted", db.dao().session(paused)!!.status)
        // Without the choice to replace it, the paused one is continued.
        assertEquals(StartResult.Started(paused), engine.start(SessionRequest(reviewOnly = true)))

        val next = engine.start(SessionRequest(collectionId = "starter-flood"), replacing = true) as StartResult.Started
        assertNotEquals(paused, next.sessionId)
        assertEquals("abandoned", db.dao().session(paused)!!.status)
        assertEquals("the saved correct answer is kept", 1, db.dao().attemptsBetween(0, Long.MAX_VALUE).size)
    }

    @Test
    fun aLessonLeftOpenFromAnEarlierDayIsClosedBeforeANewOneStarts() = runBlocking<Unit> {
        goal()
        val engine = engine()
        val first = (engine.start(SessionRequest(collectionId = "starter-flood")) as StartResult.Started).sessionId
        val probe = untilQuestion(engine, first)
        engine.answer(first, correct(probe.exercise), 5_000)
        val answered = calendar.now
        calendar.at(2)
        val second = (engine.start(SessionRequest(collectionId = "starter-flood")) as StartResult.Started).sessionId
        assertNotEquals(first, second)
        val closed = db.dao().session(first)!!
        assertEquals("abandoned" to answered, closed.status to closed.endedAt)
        assertEquals("the unsaved correct answer is kept", 1, db.dao().attemptsBetween(0, Long.MAX_VALUE).size)
    }

    @Test
    fun aReportedQuestionIsNotAskedAgain() = runBlocking<Unit> {
        goal()
        val engine = engine()
        val first = (engine.start(SessionRequest(collectionId = "starter-flood")) as StartResult.Started).sessionId
        val probe = untilQuestion(engine, first)
        engine.answer(first, Response.DontKnow, 5_000)
        engine.report(first, "wrong answer", null)
        play(engine, first)
        val reportedAt = calendar.now
        calendar.at(2)
        val second = (engine.start(SessionRequest(collectionId = "starter-flood")) as StartResult.Started).sessionId
        play(engine, second)
        val asked = db.dao().attemptsBetween(reportedAt, Long.MAX_VALUE).map { it.questionId }
        assertTrue(asked.isNotEmpty())
        assertTrue(probe.exercise.id !in asked)
    }

    @Test
    fun aWordWhoseTypedPromptsAreAllUsedGetsNoFurtherDelayedCheck() = runBlocking<Unit> {
        goal()
        val engine = engine()
        val senseId = senseIds().first()
        store.introduce(senseId, 1)
        content.exercisesFor(senseId).filter { it.channel == Channel.PRODUCTIVE }.forEachIndexed { index, exercise ->
            calendar.tick()
            store.recordAnswer(
                AnswerInput(
                    senseId = senseId, senseRevision = 1, questionId = exercise.id, questionRevision = exercise.revision,
                    exercise = exercise.type.code, channel = exercise.channel, skill = null, purpose = Purpose.PRACTICE,
                    result = AnswerResult.INCORRECT, hintUsed = false, attemptIndex = 1, independent = true,
                    activeMs = 5_000, stemId = exercise.family, responseMode = null, attemptToken = "seen-$index",
                ),
            )
        }
        calendar.at(10)
        val session = (engine.start(SessionRequest(collectionId = "starter-flood")) as StartResult.Started).sessionId
        val planned = db.dao().items(session).filter { it.senseId == senseId }
        assertTrue(planned.none { "DELAYED_RECALL" in it.payload })
    }
}
