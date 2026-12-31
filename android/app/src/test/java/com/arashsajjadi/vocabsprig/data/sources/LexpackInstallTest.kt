package com.arashsajjadi.vocabsprig.data.sources

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.data.AppClock
import com.arashsajjadi.vocabsprig.data.content.ContentRepository
import com.arashsajjadi.vocabsprig.data.learner.LearnerDatabase
import com.arashsajjadi.vocabsprig.data.learner.LearnerStore
import com.arashsajjadi.vocabsprig.exercises.Exercise
import com.arashsajjadi.vocabsprig.exercises.Interaction
import com.arashsajjadi.vocabsprig.exercises.Response
import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.StepKind
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.session.ItemView
import com.arashsajjadi.vocabsprig.session.SessionEngine
import com.arashsajjadi.vocabsprig.session.SessionRequest
import com.arashsajjadi.vocabsprig.session.StartResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import com.arashsajjadi.vocabsprig.ui.library.WordSource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

/** Installed packages in search, collections and lessons, against the packaged catalogue. */
@RunWith(RobolectricTestRunner::class)
class LexpackInstallTest {
    private val zone = ZoneId.of("America/Regina")
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val root = File("../../dataset-builder/tests/fixtures/lexpack")

    private class Calendar(private val zoneId: ZoneId) : AppClock {
        var now = LocalDateTime.of(2027, 3, 1, 9, 0).atZone(zoneId).toInstant().toEpochMilli()
        override fun nowMs(): Long = now
        override fun zone(): ZoneId = zoneId
    }

    private val calendar = Calendar(zone)
    private lateinit var db: LearnerDatabase
    private lateinit var store: LearnerStore
    private lateinit var content: ContentRepository
    private lateinit var installer: LexpackInstaller

    private val fixture = "c0a4c5e2-9d1f-4a37-8b21-6f0e2d9a7b15"
    private val garden = "7f3a9c2e-5b14-4d8e-9c1a-2e6b8d4f0a11"

    @Before
    fun open() {
        db = Room.inMemoryDatabaseBuilder(context, LearnerDatabase::class.java).allowMainThreadQueries().build()
        store = LearnerStore(db, calendar)
        content = ContentRepository(context, db.dao(), db.sources())
        installer = LexpackInstaller(db, calendar, freeBytes = { Long.MAX_VALUE })
    }

    @After
    fun close() = db.close()

    private suspend fun install(path: String, progress: (Float) -> Unit = {}): InstallResult {
        val catalogue = content.database().dao().let { dao ->
            listOf("vs.s.001341").mapNotNull { dao.sense(it) }.associate { it.id to CatalogueWord(it.lemma, it.pos) }
        }
        val file = File(root, path)
        val summary = LexpackValidator(catalogue = catalogue).validate(file)
        return installer.install(file, summary, progress)
    }

    private fun id(packageId: String, local: String) = SourceIds.packaged(packageId, local)

    @Test
    fun theSourceFilterTellsPackageWordsFromBuiltInOnes() = runBlocking {
        install("valid/garden.lexpack")
        val packaged = content.search("trell").first()
        val builtIn = content.search("mitigate").first()
        assertEquals(garden, WordSource.of(packaged))
        assertEquals(WordSource.BUILT_IN, WordSource.of(builtIn))
    }

    @Test
    fun installedWordsAppearInSearchAndCollectionsAndCanBeStudied() = runBlocking {
        assertEquals(InstallResult.Installed(words = 10, linked = 0, kept = 0), install("valid/garden.lexpack"))

        val found = content.search("trell").first()
        assertEquals("trellis", found.lemma)
        assertEquals("Personal pack · Community garden · Apache-2.0", found.sourceLabel)
        val detail = content.detail(found.id)!!
        assertEquals(2, detail.studyExamples.size)
        assertTrue("later-check sentences stay unseen", detail.studyExamples.none { "old ladders" in it })
        assertTrue(detail.topics.any { it.id == "nature" })

        val collectionId = id(garden, "community-garden")
        val collection = content.collections().single { it.id == collectionId }
        assertEquals("Community garden", collection.title)
        assertEquals("Words for planning and tending a shared garden.", collection.description)
        val words = content.collectionSenseIds(collectionId)
        assertEquals(10, words.size)
        assertEquals(id(garden, "trellis.noun.1"), words.first())

        val goal = GoalSpec(
            "g", 0, "celpip-general", GoalMetric.RETAINED, 100, 30, 127,
            startDay = StudyDay.of(calendar.now, zone), deadlineDay = StudyDay.of(calendar.now, zone) + 29,
        )
        store.setGoal(goal)
        assertEquals(words, content.candidates(goal, collectionId).map { it.senseId })

        val engine = SessionEngine(store, content, db.dao(), calendar)
        val session = (engine.start(SessionRequest(collectionId = collectionId)) as StartResult.Started).sessionId
        val studied = play(engine, session)
        assertEquals(listOf("trellis", "mulch", "mulch", "compost", "seedling"), studied)
        engine.finish(session)
        val state = store.senseState(words.first())
        assertTrue(Channel.PRODUCTIVE in state.memory && Channel.RECEPTIVE in state.memory)
    }

    /** Answers every probe "don't know" and everything else correctly; returns the study cards seen. */
    private suspend fun play(engine: SessionEngine, sessionId: String): List<String> {
        val studied = mutableListOf<String>()
        repeat(200) {
            calendar.now += 20_000
            when (val item = engine.view(sessionId)!!.item ?: return studied) {
                is ItemView.Study -> {
                    studied += item.detail.sense.lemma
                    engine.studied(sessionId)
                }
                is ItemView.Question -> if (item.feedback != null) {
                    engine.proceed(sessionId)
                } else {
                    val probe = item.state.step.kind == StepKind.PROBE
                    engine.answer(sessionId, if (probe) Response.DontKnow else correct(item.exercise), 5_000)
                }
                is ItemView.Production -> engine.productionDone(sessionId, spoken = false, activeMs = 30_000)
            }
        }
        error("session did not finish")
    }

    private fun correct(exercise: Exercise): Response {
        val payload = exercise.payload
        return when (exercise.type.interaction) {
            Interaction.CHOICE -> Response.Choice(payload.correct!!)
            Interaction.ORDER -> Response.Order(payload.orders.first())
            Interaction.MATCH -> Response.Matches(payload.parts.indices.associateWith { it })
            Interaction.CORRECTION -> if (payload.unchanged) Response.Unchanged else Response.Typed(payload.accepted.first())
            else -> Response.Typed(payload.accepted.first())
        }
    }

    @Test
    fun referenceOnlyWordsAreFoundBySearchButNotListed() = runBlocking {
        val result = install("valid/reference.lexpack") as InstallResult.Installed
        val words = content.allSenses().filter { it.overlay }
        val referenceIds = db.dao().allOverlaySenses().filter { it.status == "reference" }.map { it.id }
        assertTrue("the pack holds reference-only words", result.words > 0 && referenceIds.isNotEmpty())
        assertTrue(words.none { it.id in referenceIds })
        val lemma = db.dao().overlaySense(referenceIds.first())!!.lemma
        assertTrue(content.search(lemma).any { it.id == referenceIds.first() })
    }

    @Test
    fun catalogueWordsAreLinkedNotCopied() = runBlocking {
        assertEquals(InstallResult.Installed(words = 2, linked = 1, kept = 0), install("update/linked.lexpack"))
        assertNull(db.dao().overlaySense(id(fixture, "vs.s.001341")))
        assertEquals(listOf(id(fixture, "fx.mulch"), "vs.s.001341"), content.collectionSenseIds(id(fixture, "fixture")))
        assertEquals("compost", content.sense("vs.s.001341")!!.lemma)
    }

    @Test
    fun aNewRevisionReplacesContentButKeepsStudiedWords() = runBlocking {
        install("update/base.lexpack")
        assertEquals(InstallResult.AlreadyInstalled, install("update/base.lexpack"))
        store.introduce(id(fixture, "fx.mulch"), 1)

        assertEquals(InstallResult.Installed(words = 1, linked = 0, kept = 1), install("update/next_revision.lexpack"))
        assertEquals("an open wooden frame that holds up climbing plants", content.sense(id(fixture, "fx.trellis"))!!.definition)
        assertEquals(listOf(id(fixture, "fx.trellis")), content.collectionSenseIds(id(fixture, "fixture")))
        assertEquals("mulch", content.sense(id(fixture, "fx.mulch"))!!.lemma)
        assertEquals(listOf("mulch"), content.search("mulch").map { it.lemma }.filter { it == "mulch" })
        assertEquals("2", db.dao().packages().single().revision)
    }

    @Test
    fun aConflictOrCancellationLeavesThePreviousInstallUntouched() = runBlocking {
        install("update/base.lexpack")
        val before = content.sense(id(fixture, "fx.trellis"))!!.definition

        val conflict = assertThrows(PackRejected::class.java) {
            runBlocking { install("update/same_revision_other_content.lexpack") }
        }
        assertEquals(PackError.REVISION_CONFLICT, conflict.error)

        assertThrows(CancellationException::class.java) {
            runBlocking { install("update/next_revision.lexpack") { throw CancellationException("stop") } }
        }
        assertEquals(before, content.sense(id(fixture, "fx.trellis"))!!.definition)
        assertEquals("1", db.dao().packages().single().revision)
        assertEquals(2, content.collectionSenseIds(id(fixture, "fixture")).size)
        assertEquals(1, content.search("mulch").size)
    }

    @Test
    fun refusesWithoutEnoughSpaceAndStoresSqlLookingTextLiterally() = runBlocking {
        val full = LexpackInstaller(db, calendar, freeBytes = { 1024 })
        val file = File(root, "valid/minimal.lexpack")
        val rejected = assertThrows(PackRejected::class.java) {
            runBlocking { full.install(file, LexpackValidator().validate(file)) }
        }
        assertEquals(PackError.NO_SPACE, rejected.error)
        assertTrue(db.dao().packages().isEmpty())

        install("update/sql_text.lexpack")
        assertEquals("a frame'); DROP TABLE overlay_sense; -- for plants", content.sense(id(fixture, "fx.trellis"))!!.definition)
        assertEquals(2, db.dao().allOverlaySenses().size)
    }

    @Test
    fun removingAPackageTakesItsCollectionsAndWordsWithIt() = runBlocking {
        install("valid/garden.lexpack")
        assertEquals(0, installer.remove(garden))
        assertTrue(db.dao().packages().isEmpty())
        assertTrue(content.search("trellis").none { it.overlay })
        assertTrue(content.collections().none { it.id.startsWith(SourceIds.PACKAGE_PREFIX) })
        assertTrue(db.dao().allOverlaySenses().isEmpty())
    }
}
