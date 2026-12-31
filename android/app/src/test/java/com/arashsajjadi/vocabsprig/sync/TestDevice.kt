package com.arashsajjadi.vocabsprig.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.data.AppClock
import com.arashsajjadi.vocabsprig.data.IdSource
import com.arashsajjadi.vocabsprig.data.Settings
import com.arashsajjadi.vocabsprig.data.learner.AnswerInput
import com.arashsajjadi.vocabsprig.data.learner.LearnerDatabase
import com.arashsajjadi.vocabsprig.data.learner.LearnerStore
import com.arashsajjadi.vocabsprig.learning.AnswerResult
import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.EventCodec
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.Purpose
import com.arashsajjadi.vocabsprig.sync.backup.BackupService
import com.arashsajjadi.vocabsprig.sync.backup.StagedBackup
import com.arashsajjadi.vocabsprig.sync.format.RecoveryKey
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDateTime
import java.time.ZoneId

/** A clock the test moves, standing in for one device's date and time setting. */
class TestClock(private val zoneId: ZoneId) : AppClock {
    var now = 0L

    fun at(day: Int, hour: Int = 10, minute: Int = 0) {
        now = LocalDateTime.of(2027, 3, 1, hour, minute).plusDays((day - 1).toLong())
            .atZone(zoneId).toInstant().toEpochMilli()
    }

    override fun nowMs(): Long = now
    override fun zone(): ZoneId = zoneId
}

/** One installation: its own database, clock and random ids, wired the way the app wires them. */
class TestDevice(val name: String, zone: String = "America/Regina", onDisk: Boolean = false) : AutoCloseable {
    val context: Context = ApplicationProvider.getApplicationContext()
    val clock = TestClock(ZoneId.of(zone)).apply { at(1) }
    val db: LearnerDatabase = if (onDisk) {
        LearnerDatabase.open(context, "$name.db")
    } else {
        Room.inMemoryDatabaseBuilder(context, LearnerDatabase::class.java).allowMainThreadQueries().build()
    }
    private var counter = 0
    private val ids = IdSource { "$name-%04d".format(++counter) }
    val store = LearnerStore(db, clock, ids)
    var settings = Settings()

    /** Sense ids this device has no words for. */
    var missingWords = emptySet<String>()
    private val environment =
        ExchangeEnvironment("1.0", { "content-1" }, { "Phone $name" }, { asked -> asked.toSet() - missingWords })
    val engine = SyncEngine(db, store, clock, environment, ids) { backups.discardSafetyCopy() }
    val backups = BackupService(
        context, db, store, clock, environment, { settings }, { change -> settings = change(settings) }, ids,
    )

    suspend fun backup(includeConversations: Boolean = true, key: RecoveryKey = KEY): ByteArray =
        ByteArrayOutputStream().also { backups.create(it, key, includeConversations) }.toByteArray()

    suspend fun inspect(bytes: ByteArray): StagedBackup {
        val staged = backups.inspect(ByteArrayInputStream(bytes)) { id -> KEY.takeIf { it.id == id } }
        clock.now = maxOf(clock.now, staged.preview.createdAt)
        return staged
    }

    suspend fun file(options: ExportOptions = ExportOptions()): ByteArray =
        ByteArrayOutputStream().also { engine.export(it, KEY, options) }.toByteArray()

    suspend fun open(bytes: ByteArray): StagedSync =
        engine.read(ByteArrayInputStream(bytes)) { id -> KEY.takeIf { it.id == id } }

    /** Imports a file at a time no earlier than it was made, as with devices whose dates are right. */
    suspend fun receive(bytes: ByteArray, mergeSeparate: Boolean = false): ImportResult {
        val staged = open(bytes)
        clock.now = maxOf(clock.now, staged.manifest.createdAt)
        return engine.apply(staged, mergeSeparate)
    }

    suspend fun answer(
        sense: String,
        result: AnswerResult = AnswerResult.CORRECT,
        token: String = "$name-$sense-${clock.now}",
        channel: Channel = Channel.PRODUCTIVE,
    ) = store.recordAnswer(
        AnswerInput(
            senseId = sense, senseRevision = 1, questionId = "q-$sense", questionRevision = 1, exercise = "E03",
            channel = channel, skill = null, purpose = Purpose.SCHEDULED_REVIEW, result = result,
            hintUsed = false, attemptIndex = 1, independent = true, activeMs = 4000, stemId = token,
            responseMode = "typed", attemptToken = token,
        ),
    )

    suspend fun goal(target: Int, goalId: String = "goal-$name") = store.setGoal(
        GoalSpec(goalId, 0, "celpip-general", GoalMetric.RETAINED, target, 30, 127, 20_000),
    )

    /** Everything that must match between devices once they have exchanged. */
    suspend fun canonical(): Map<String, Any?> {
        store.rebuild()
        val dao = db.dao()
        return mapOf(
            "events" to dao.allEventJson().map { EventCodec.decode(it).eventId to it }.sortedBy { it.first },
            "senses" to store.allSenseStates().toSortedMap(),
            "due" to dao.allMemory().sortedBy { it.senseId + it.channel },
            "goals" to dao.goals().sortedBy { it.goalId },
            "milestones" to dao.milestones().map { it.key to it.achievedAt }.sortedBy { it.first },
            "memberships" to dao.memberships().sortedBy { it.additionId },
            // Tokens only guard against double submits on the device that made them.
            "attempts" to dao.allAttempts().map { it.copy(attemptToken = "") }.sortedBy { it.eventId },
            "newlyRetained" to dao.everNewlyRetained(),
            "zone" to dao.learner()?.zone,
            "learner" to dao.learner()?.id,
        )
    }

    override fun close() = db.close()

    companion object {
        val KEY = RecoveryKey.fromBytes(ByteArray(RecoveryKey.SIZE) { it.toByte() })
    }
}
