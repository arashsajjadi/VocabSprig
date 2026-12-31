package com.arashsajjadi.vocabsprig.data.learner

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import com.arashsajjadi.vocabsprig.sync.merge.StoredEvent
import kotlinx.coroutines.flow.Flow

@Dao
interface LearnerDao {
    @Query("SELECT * FROM learner LIMIT 1")
    suspend fun learner(): LearnerEntity?

    @Query("SELECT * FROM learner LIMIT 1")
    fun learnerFlow(): Flow<LearnerEntity?>

    @Insert
    suspend fun insertLearner(learner: LearnerEntity)

    @Upsert
    suspend fun saveLearner(learner: LearnerEntity)

    @Query("SELECT * FROM device WHERE isCurrent = 1 LIMIT 1")
    suspend fun currentDevice(): DeviceEntity?

    @Query("SELECT * FROM device")
    suspend fun devices(): List<DeviceEntity>

    @Query("SELECT * FROM device WHERE originId = :originId")
    suspend fun device(originId: String): DeviceEntity?

    @Query("DELETE FROM learner")
    suspend fun clearLearner()

    @Upsert
    suspend fun saveDevice(device: DeviceEntity)

    @Query("UPDATE device SET isCurrent = 0")
    suspend fun clearCurrentDevice()

    // Events

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertEvent(event: EventEntity)

    @Query("SELECT * FROM event WHERE eventId = :eventId")
    suspend fun event(eventId: String): EventEntity?

    @Query("SELECT * FROM event WHERE originId = :originId AND originSeq = :seq")
    suspend fun eventAt(originId: String, seq: Long): EventEntity?

    @Query("SELECT json FROM event ORDER BY occurredAt, originId, originSeq")
    suspend fun allEventJson(): List<String>

    @Query("SELECT eventId, originId, originSeq, digest FROM event")
    suspend fun eventIndex(): List<StoredEvent>

    @Query("SELECT originId, originSeq, type, json FROM event ORDER BY originId, originSeq")
    suspend fun eventRows(): List<EventRow>

    /** Only for scrubbing deleted personal data; history is otherwise never rewritten. */
    @Query("UPDATE event SET json = :json, digest = :digest WHERE eventId = :eventId")
    suspend fun rewriteEvent(eventId: String, json: String, digest: String)

    @Query("SELECT DISTINCT senseId FROM event WHERE senseId IS NOT NULL")
    suspend fun eventSenseIds(): List<String>

    @Query("SELECT json FROM event WHERE senseId = :senseId")
    suspend fun eventJsonForSense(senseId: String): List<String>

    @Query("SELECT json FROM event WHERE type IN (:types)")
    suspend fun eventJsonOfTypes(types: List<String>): List<String>

    @Query("SELECT MAX(occurredAt) FROM event WHERE senseId = :senseId")
    suspend fun latestEventAt(senseId: String): Long?

    @Query("SELECT originId, originSeq FROM event ORDER BY originId, originSeq")
    suspend fun sequences(): List<OriginSeq>

    @Query("SELECT COUNT(*) FROM event")
    suspend fun eventCount(): Int

    @Query("SELECT MAX(occurredAt) FROM event WHERE originId = :originId AND occurredAt <= :upTo")
    suspend fun latestEventAtFrom(originId: String, upTo: Long): Long?

    /** Senses that have ever met retention after a documented gap; milestones count these once. */
    @Query("SELECT COUNT(*) FROM sense_state WHERE origin = 'NEW' AND firstRetainedAt IS NOT NULL")
    suspend fun everNewlyRetained(): Int

    @Query("SELECT COUNT(*) FROM sense_state WHERE recoveredAt IS NOT NULL")
    suspend fun everRecovered(): Int

    // Attempts

    @Insert
    suspend fun insertAttempt(attempt: AttemptEntity)

    /** Misses since [since] that showed the learner the answer; checks before teaching don't count. */
    @Query(
        "SELECT COUNT(*) FROM attempt WHERE senseId = :senseId AND occurredAt >= :since " +
            "AND result IN ('INCORRECT', 'DONT_KNOW') AND purpose NOT IN ('DIAGNOSTIC', 'AUDIT')",
    )
    suspend fun missesSince(senseId: String, since: Long): Int

    @Query("SELECT * FROM attempt WHERE attemptToken = :token")
    suspend fun attemptByToken(token: String): AttemptEntity?

    @Query("SELECT * FROM attempt WHERE occurredAt >= :from AND occurredAt < :to ORDER BY occurredAt")
    suspend fun attemptsBetween(from: Long, to: Long): List<AttemptEntity>

    @Query("SELECT * FROM attempt ORDER BY occurredAt")
    suspend fun allAttempts(): List<AttemptEntity>

    @Query("SELECT * FROM attempt WHERE senseId = :senseId ORDER BY occurredAt DESC LIMIT :limit")
    suspend fun recentAttempts(senseId: String, limit: Int): List<AttemptEntity>

    @Query("SELECT questionId FROM attempt WHERE senseId = :senseId")
    suspend fun seenQuestions(senseId: String): List<String>

    /** Recent unhinted answer times on this device; another device may be faster or slower. */
    @Query(
        "SELECT attempt.exercise, attempt.activeMs FROM attempt " +
            "JOIN event ON event.eventId = attempt.eventId " +
            "JOIN device ON device.originId = event.originId AND device.isCurrent = 1 " +
            "WHERE attempt.activeMs > 0 AND attempt.hintUsed = 0 ORDER BY attempt.occurredAt DESC LIMIT :limit",
    )
    suspend fun recentDurations(limit: Int): List<ExerciseDuration>

    // Projections

    @Upsert
    suspend fun saveSenseState(state: SenseStateEntity)

    @Query("SELECT * FROM sense_state WHERE senseId = :senseId")
    suspend fun senseState(senseId: String): SenseStateEntity?

    @Query("SELECT * FROM sense_state")
    suspend fun senseStates(): List<SenseStateEntity>

    @Query("SELECT COUNT(*) FROM sense_state WHERE lifecycle = 'RETAINED' AND origin = 'NEW'")
    fun newlyRetainedCount(): Flow<Int>

    @Query("DELETE FROM sense_state")
    suspend fun clearSenseStates()

    @Query("DELETE FROM memory WHERE senseId = :senseId")
    suspend fun clearMemory(senseId: String)

    @Query("DELETE FROM memory")
    suspend fun clearAllMemory()

    @Upsert
    suspend fun saveMemory(memory: List<MemoryEntity>)

    @Query("SELECT * FROM memory WHERE dueDay <= :day ORDER BY dueDay, senseId")
    suspend fun dueMemory(day: Long): List<MemoryEntity>

    @Query("SELECT * FROM memory")
    suspend fun allMemory(): List<MemoryEntity>

    /** Words with at least one channel due; a word due in both counts once. */
    @Query("SELECT COUNT(DISTINCT senseId) FROM memory WHERE dueDay <= :day")
    suspend fun dueCount(day: Long): Int

    // Goals

    @Upsert
    suspend fun saveGoal(goal: GoalEntity)

    @Query("UPDATE goal SET active = 0")
    suspend fun deactivateGoals()

    @Query("SELECT * FROM goal WHERE active = 1 LIMIT 1")
    suspend fun activeGoal(): GoalEntity?

    @Query("SELECT * FROM goal WHERE active = 1 LIMIT 1")
    fun activeGoalFlow(): Flow<GoalEntity?>

    @Query("SELECT * FROM goal")
    suspend fun goals(): List<GoalEntity>

    @Query("DELETE FROM goal")
    suspend fun clearGoals()

    // Sessions

    @Upsert
    suspend fun saveSession(session: SessionEntity)

    @Query("SELECT * FROM session WHERE id = :id")
    suspend fun session(id: String): SessionEntity?

    @Query("SELECT * FROM session WHERE status IN ('active', 'interrupted') ORDER BY startedAt DESC LIMIT 1")
    suspend fun openSession(): SessionEntity?

    @Query("SELECT * FROM session WHERE status IN ('active', 'interrupted') ORDER BY startedAt DESC LIMIT 1")
    fun openSessionFlow(): Flow<SessionEntity?>

    @Query("SELECT * FROM session WHERE studyDay = :day")
    suspend fun sessionsOn(day: Long): List<SessionEntity>

    @Query("SELECT * FROM session ORDER BY startedAt DESC LIMIT :limit")
    suspend fun recentSessions(limit: Int): List<SessionEntity>

    @Upsert
    suspend fun saveItems(items: List<SessionItemEntity>)

    @Query("SELECT * FROM session_item WHERE sessionId = :sessionId ORDER BY position")
    suspend fun items(sessionId: String): List<SessionItemEntity>

    @Query("DELETE FROM session_item WHERE sessionId = :sessionId AND position >= :from")
    suspend fun deleteItemsFrom(sessionId: String, from: Int)

    @Upsert
    suspend fun saveDraft(draft: DraftEntity)

    @Query("SELECT text FROM draft WHERE `key` = :key")
    suspend fun draft(key: String): String?

    @Query("DELETE FROM draft WHERE `key` = :key")
    suspend fun deleteDraft(key: String)

    @Query("DELETE FROM draft WHERE `key` LIKE :prefix || '%'")
    suspend fun deleteDrafts(prefix: String)

    // Milestones and memberships

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addMilestones(milestones: List<MilestoneEntity>)

    @Query("SELECT * FROM milestone ORDER BY achievedAt")
    suspend fun milestones(): List<MilestoneEntity>

    @Query("UPDATE milestone SET seen = 1")
    suspend fun markMilestonesSeen()

    @Query("UPDATE milestone SET achievedAt = :at WHERE `key` = :key AND achievedAt > :at")
    suspend fun moveMilestoneEarlier(key: String, at: Long)

    @Query("DELETE FROM membership")
    suspend fun clearMemberships()

    @Upsert
    suspend fun saveMemberships(memberships: List<MembershipEntity>)

    @Query("SELECT * FROM membership ORDER BY collectionId, position")
    suspend fun memberships(): List<MembershipEntity>

    // Overlay content

    @Upsert
    suspend fun saveOverlaySenses(senses: List<OverlaySenseEntity>)

    @Query("SELECT * FROM overlay_sense WHERE id = :id")
    suspend fun overlaySense(id: String): OverlaySenseEntity?

    @Query("SELECT * FROM overlay_sense WHERE id IN (:ids)")
    suspend fun overlaySenses(ids: List<String>): List<OverlaySenseEntity>

    @Query("SELECT * FROM overlay_sense WHERE lookup = :lookup")
    suspend fun overlayByLookup(lookup: String): List<OverlaySenseEntity>

    @Query("SELECT * FROM overlay_sense ORDER BY lookup")
    suspend fun allOverlaySenses(): List<OverlaySenseEntity>

    /** Personal and package words that can be studied; reference-only ones are reached by search. */
    @Query("SELECT * FROM overlay_sense WHERE status != 'reference' ORDER BY lookup")
    suspend fun browsableOverlaySenses(): List<OverlaySenseEntity>

    @Query("DELETE FROM overlay_sense WHERE packageId = :packageId")
    suspend fun deleteOverlayPackage(packageId: String)

    @Upsert
    suspend fun saveOverlayExercises(exercises: List<OverlayExerciseEntity>)

    @Query("SELECT * FROM overlay_exercise WHERE senseId = :senseId")
    suspend fun overlayExercises(senseId: String): List<OverlayExerciseEntity>

    @Query("SELECT * FROM overlay_exercise WHERE id = :id")
    suspend fun overlayExercise(id: String): OverlayExerciseEntity?

    @Query("DELETE FROM overlay_exercise WHERE packageId = :packageId")
    suspend fun deleteOverlayExercises(packageId: String)

    @Upsert
    suspend fun savePackage(entity: InstalledPackageEntity)

    @Query("SELECT * FROM installed_package ORDER BY title")
    suspend fun packages(): List<InstalledPackageEntity>

    @Query("DELETE FROM installed_package WHERE packageId = :packageId")
    suspend fun deletePackage(packageId: String)

    // Tutor

    @Upsert
    suspend fun saveConversation(conversation: ConversationEntity)

    @Query("SELECT * FROM conversation WHERE senseId IS :senseId ORDER BY updatedAt DESC LIMIT 1")
    suspend fun conversationFor(senseId: String?): ConversationEntity?

    @Query("SELECT * FROM conversation ORDER BY updatedAt DESC")
    suspend fun conversations(): List<ConversationEntity>

    @Query("DELETE FROM conversation WHERE id = :id")
    suspend fun deleteConversation(id: String)

    @Upsert
    suspend fun saveMessage(message: MessageEntity)

    @Query("SELECT * FROM message WHERE conversationId = :conversationId AND hidden = 0 ORDER BY createdAt")
    suspend fun messages(conversationId: String): List<MessageEntity>

    @Query("DELETE FROM message WHERE conversationId = :conversationId")
    suspend fun deleteMessages(conversationId: String)

    @Query("DELETE FROM message")
    suspend fun deleteAllMessages()

    @Query("DELETE FROM conversation")
    suspend fun deleteAllConversations()

    @Query("UPDATE message SET flagged = 1, hidden = :hide WHERE id = :id")
    suspend fun flagMessage(id: String, hide: Boolean)

    @Insert
    suspend fun insertFlag(flag: FlagEntity)

    @Query("SELECT * FROM flag ORDER BY createdAt DESC")
    suspend fun flags(): List<FlagEntity>

    // Sync

    @Upsert
    suspend fun savePeer(peer: PeerEntity)

    @Query("SELECT * FROM peer")
    suspend fun peers(): List<PeerEntity>

    @Query("SELECT * FROM peer WHERE originId = :originId")
    suspend fun peer(originId: String): PeerEntity?

    @Upsert
    suspend fun saveReceipt(receipt: SyncReceiptEntity)

    @Query("SELECT * FROM sync_receipt WHERE peerId = :peerId ORDER BY createdAt DESC")
    suspend fun receipts(peerId: String): List<SyncReceiptEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun quarantine(entry: QuarantineEntity)

    @Query("SELECT * FROM quarantine ORDER BY receivedAt DESC")
    suspend fun quarantined(): List<QuarantineEntity>

    @Query("DELETE FROM quarantine")
    suspend fun clearQuarantine()

    @Query("DELETE FROM peer WHERE originId = :originId")
    suspend fun deletePeer(originId: String)

    @Query("SELECT * FROM sync_receipt ORDER BY createdAt DESC")
    suspend fun allReceipts(): List<SyncReceiptEntity>

    // Overlay rows and tutor history of one learner, for exchange and deletion

    @Query("DELETE FROM overlay_sense WHERE id IN (:ids)")
    suspend fun deleteOverlaySenses(ids: List<String>)

    @Query("SELECT * FROM conversation WHERE id = :id")
    suspend fun conversation(id: String): ConversationEntity?

    @Query("SELECT * FROM message ORDER BY conversationId, createdAt")
    suspend fun allMessages(): List<MessageEntity>

    @Query("SELECT * FROM message WHERE id = :id")
    suspend fun message(id: String): MessageEntity?

    @Query("DELETE FROM flag WHERE targetId IN (SELECT id FROM message WHERE conversationId = :conversationId)")
    suspend fun deleteMessageFlags(conversationId: String)

    // Device configuration

    @Upsert
    suspend fun saveConfig(entity: DeviceConfigEntity)

    @Query("SELECT value FROM device_config WHERE `key` = :key")
    suspend fun config(key: String): String?

    @Query("DELETE FROM device_config WHERE `key` LIKE :prefix || '%'")
    suspend fun deleteConfig(prefix: String)
}

data class OriginSeq(val originId: String, val originSeq: Long)

data class EventRow(val originId: String, val originSeq: Long, val type: String, val json: String)

data class ExerciseDuration(val exercise: String, val activeMs: Long)

@Database(
    entities = [
        LearnerEntity::class, DeviceEntity::class, EventEntity::class, AttemptEntity::class,
        SenseStateEntity::class, MemoryEntity::class, GoalEntity::class, SessionEntity::class,
        SessionItemEntity::class, DraftEntity::class, MilestoneEntity::class, MembershipEntity::class,
        OverlaySenseEntity::class, OverlayExerciseEntity::class, InstalledPackageEntity::class,
        ConversationEntity::class, MessageEntity::class, FlagEntity::class, PeerEntity::class,
        SyncReceiptEntity::class, QuarantineEntity::class, DeviceConfigEntity::class,
        LearningSourceEntity::class, PackageItemEntity::class, DeferredRowEntity::class, OverlaySearchEntity::class,
    ],
    version = LearnerDatabase.SCHEMA_VERSION,
    exportSchema = true,
)
abstract class LearnerDatabase : RoomDatabase() {
    abstract fun dao(): LearnerDao

    abstract fun sources(): SourceDao

    companion object {
        const val SCHEMA_VERSION = 1
        const val FILE_NAME = "learner.db"

        /** Explicit migrations only: losing learner history is never an acceptable upgrade path. */
        fun open(context: Context, name: String = FILE_NAME): LearnerDatabase =
            Room.databaseBuilder(context, LearnerDatabase::class.java, name).build()
    }
}
