package com.arashsajjadi.vocabsprig.sync.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.arashsajjadi.vocabsprig.data.AppClock
import com.arashsajjadi.vocabsprig.data.IdSource
import com.arashsajjadi.vocabsprig.data.Settings
import com.arashsajjadi.vocabsprig.data.learner.DEFAULT_DEVICE_ALIAS
import com.arashsajjadi.vocabsprig.data.learner.HistoryIdentity
import com.arashsajjadi.vocabsprig.data.learner.LearnerDatabase
import com.arashsajjadi.vocabsprig.data.learner.LearnerStore
import com.arashsajjadi.vocabsprig.data.learner.identity
import com.arashsajjadi.vocabsprig.data.learner.reapply
import com.arashsajjadi.vocabsprig.data.learner.replaceHistory
import com.arashsajjadi.vocabsprig.learning.DataErased
import com.arashsajjadi.vocabsprig.learning.EventCodec
import com.arashsajjadi.vocabsprig.learning.SchedulerConfig
import com.arashsajjadi.vocabsprig.sync.ExchangeEnvironment
import com.arashsajjadi.vocabsprig.sync.format.ArchiveReader
import com.arashsajjadi.vocabsprig.sync.format.ArchiveWriter
import com.arashsajjadi.vocabsprig.sync.format.Manifest
import com.arashsajjadi.vocabsprig.sync.format.PackageRef
import com.arashsajjadi.vocabsprig.sync.format.RecoveryKey
import com.arashsajjadi.vocabsprig.sync.format.SectionNames
import com.arashsajjadi.vocabsprig.sync.format.TransferCrypto
import com.arashsajjadi.vocabsprig.sync.format.TransferException
import com.arashsajjadi.vocabsprig.sync.format.TransferHeader
import com.arashsajjadi.vocabsprig.sync.format.TransferKind
import com.arashsajjadi.vocabsprig.sync.merge.Erasures
import com.arashsajjadi.vocabsprig.sync.merge.SUPPORTED_EVENT_SCHEMA
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.io.OutputStream

data class BackupSummary(val words: Int, val events: Int, val conversations: Int)

/** A decrypted, verified and migrated backup waiting for confirmation. Delete it with [BackupService.discard]. */
class StagedBackup internal constructor(
    val preview: BackupPreview,
    internal val directory: File,
    internal val manifest: Manifest,
    internal val preferences: BackupPreferences?,
)

data class BackupPreview(
    val alias: String,
    val createdAt: Long,
    val words: Int,
    val events: Int,
    val firstEventAt: Long?,
    val lastEventAt: Long?,
    /** Null when the backup was made without tutor conversations; restoring then keeps this device's. */
    val conversations: Int?,
    val packages: List<PackageRef>,
    /** Words the bundled content and installed packs here can't show. */
    val unknownWords: Int,
    /** Word packs installed here that the backup doesn't have, which restoring would remove. */
    val removedPackages: List<String>,
    val remindersWereOn: Boolean,
    val localEvents: Int,
    /** Records made here that the backup doesn't contain and restoring would remove. */
    val onlyHere: Int,
    /** Things deleted here since the backup was made. */
    val deletedSince: Int,
    /** The backup belongs to a history this device has never been part of. */
    val differentHistory: Boolean,
)

data class RestoreResult(val words: Int, val events: Int, val askAboutReminders: Boolean)

/**
 * Backups are a consistent copy of the learner database and the portable preferences, encrypted like every
 * transfer file. A restore is checked in a separate staging database, keeps a safety copy of what it
 * replaces, happens in one transaction and always continues under a new origin.
 */
class BackupService(
    private val context: Context,
    private val database: LearnerDatabase,
    private val store: LearnerStore,
    private val clock: AppClock,
    private val environment: ExchangeEnvironment,
    private val readSettings: suspend () -> Settings,
    private val updateSettings: suspend ((Settings) -> Settings) -> Unit,
    private val ids: IdSource = IdSource.RANDOM,
) {
    private val dao = database.dao()
    private val root = File(context.noBackupFilesDir, "sync")
    private val staging = File(root, "staging")
    private val safety = File(root, "safety")
    private val preferencesJson = Json { ignoreUnknownKeys = true }

    /** Writes an encrypted backup and closes [output]. */
    suspend fun create(output: OutputStream, key: RecoveryKey, includeConversations: Boolean): BackupSummary =
        withContext(Dispatchers.IO) {
            val work = File(staging, "create-${ids.next()}").apply { mkdirs() }
            try {
                val omitted = if (includeConversations) emptyList() else CONVERSATION_TABLES
                val identity = store.identity()
                val summary = snapshot(File(work, SectionNames.DATABASE), omitted)
                val preferences = BackupPreferences.of(readSettings())
                val manifest = manifest(identity, omitted)
                val header = TransferHeader(TransferKind.BACKUP, key.id).bytes()
                output.write(header)
                TransferCrypto.encrypt(output, key, header).use { encrypted ->
                    val writer = ArchiveWriter(encrypted)
                    File(work, SectionNames.DATABASE).inputStream().use { writer.binary(SectionNames.DATABASE, it) }
                    val json = preferencesJson.encodeToString(BackupPreferences.serializer(), preferences)
                    writer.binary(SectionNames.PREFERENCES, json.byteInputStream())
                    writer.finish(manifest)
                }
                summary
            } finally {
                work.deleteRecursively()
            }
        }

    /** Decrypts into staging, verifies and migrates. Stored data is not touched. */
    suspend fun inspect(input: InputStream, findKey: (keyId: String) -> RecoveryKey?): StagedBackup =
        withContext(Dispatchers.IO) {
            val (header, headerBytes) = TransferHeader.read(input)
            if (header.kind != TransferKind.BACKUP) throw TransferException.NotATransferFile()
            val key = findKey(header.keyId) ?: throw TransferException.MissingKey(header.keyId)
            val work = File(staging, "restore-${ids.next()}").apply { mkdirs() }
            try {
                stage(TransferCrypto.decrypt(input, key, headerBytes), work)
            } catch (e: Throwable) {
                work.deleteRecursively()
                throw e
            }
        }

    /**
     * Replaces this device's learner data with the backup's after taking a safety copy. With
     * [keepDeletions], things deleted here since the backup stay deleted.
     */
    suspend fun restore(staged: StagedBackup, keepDeletions: Boolean = true): RestoreResult =
        withContext(Dispatchers.IO) {
            saveSafetyCopy()
            val deletions = if (keepDeletions) {
                dao.eventJsonOfTypes(listOf(ERASE_TYPE)).map(EventCodec::decode)
            } else {
                emptyList()
            }
            val result = replaceWith(staged.directory, staged.manifest.omitted) {
                store.reapply(deletions)
            }
            // What the restore put in place, so undoing it can keep everything added afterwards.
            File(safety, RESTORED).writeText(storedIds().joinToString("\n"))
            staged.preferences?.let { saved -> updateSettings { saved.applyTo(it) } }
            discard(staged)
            result.copy(askAboutReminders = staged.preferences?.remindersEnabled == true)
        }

    fun discard(staged: StagedBackup) {
        staged.directory.deleteRecursively()
    }

    /** When the safety copy of the last restore was taken, or null without one. */
    fun safetyCopyAt(): Long? = File(safety, TAKEN_AT).takeIf { it.isFile }?.readText()?.toLongOrNull()

    /** Removes the copy kept for undoing a restore, which may hold data the learner has since deleted. */
    fun discardSafetyCopy() {
        safety.deleteRecursively()
    }

    /**
     * Puts back what the last restore replaced. What was studied, chatted about, reported or deleted since
     * the restore is kept.
     */
    suspend fun undoRestore(): RestoreResult = withContext(Dispatchers.IO) {
        check(safetyCopyAt() != null) { "There is no safety copy to return to" }
        val restored = File(safety, RESTORED).readText().lineSequence().toHashSet()
        val events = dao.allEventJson().map(EventCodec::decode).filter { it.eventId !in restored }
        val messages = dao.allMessages().filter { it.id !in restored }
        val withMessages = messages.mapTo(HashSet()) { it.conversationId }
        val conversations = dao.conversations().filter { it.id !in restored || it.id in withMessages }
        val flags = dao.flags().filter { it.id !in restored }
        val preferences = readPreferences(File(safety, SectionNames.PREFERENCES))
        val result = replaceWith(safety, emptyList()) {
            conversations.forEach { dao.saveConversation(it) }
            messages.forEach { dao.saveMessage(it) }
            val present = dao.flags().mapTo(HashSet()) { it.id }
            flags.filter { it.id !in present }.forEach { dao.insertFlag(it) }
            store.reapply(events)
        }
        // The settings return exactly as they were; this is the same device.
        preferences?.let { saved ->
            updateSettings { saved.applyTo(it).copy(remindersEnabled = saved.remindersEnabled) }
        }
        safety.deleteRecursively()
        result
    }

    /** Removes leftovers of interrupted work and safety copies past their week. */
    fun cleanUp() {
        staging.deleteRecursively()
        val takenAt = safetyCopyAt()
        if (takenAt == null || clock.nowMs() - takenAt > SAFETY_KEPT_MS) safety.deleteRecursively()
    }

    private suspend fun stage(decrypted: InputStream, work: File): StagedBackup {
        val databaseFile = File(work, SectionNames.DATABASE)
        val preferencesFile = File(work, SectionNames.PREFERENCES)
        val manifest = ArchiveReader.read(
            decrypted,
            SectionNames.BACKUP,
            onBinary = { section, content ->
                val target = if (section == SectionNames.DATABASE) databaseFile else preferencesFile
                target.outputStream().use { content.copyTo(it) }
            },
        )
        if (manifest.formatVersion > TransferHeader.VERSION || manifest.eventSchema > SUPPORTED_EVENT_SCHEMA ||
            manifest.databaseSchema > LearnerDatabase.SCHEMA_VERSION
        ) {
            throw TransferException.NewerVersion()
        }
        if (manifest.format != TransferKind.BACKUP.format || !databaseFile.isFile) throw TransferException.Damaged()
        check(databaseFile)
        val preferences = readPreferences(preferencesFile)
        return StagedBackup(preview(work, manifest, preferences), work, manifest, preferences)
    }

    /** Opens the copy on its own, which also migrates an older one, and checks it before anything is replaced. */
    private fun check(file: File) {
        val version = runCatching {
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { it.version }
        }.getOrElse { throw TransferException.Damaged(it) }
        if (version > LearnerDatabase.SCHEMA_VERSION) throw TransferException.NewerVersion()
        if (version < 1) throw TransferException.Damaged()
        try {
            withStaged(file) { staged ->
                val intact = staged.openHelper.writableDatabase.query("PRAGMA integrity_check").use {
                    it.moveToFirst() && it.getString(0) == "ok"
                }
                if (!intact) throw TransferException.Damaged()
            }
        } catch (e: TransferException) {
            throw e
        } catch (e: RuntimeException) {
            // Room refuses a database whose tables don't match its schema.
            throw TransferException.Damaged(e)
        }
    }

    private fun <T> withStaged(file: File, use: (LearnerDatabase) -> T): T {
        val staged = LearnerDatabase.open(context, file.absolutePath)
        try {
            return use(staged)
        } finally {
            staged.close()
        }
    }

    private suspend fun preview(work: File, manifest: Manifest, preferences: BackupPreferences?): BackupPreview {
        val identity = store.identity()
        val localIds = dao.eventIndex().mapTo(HashSet()) { it.eventId }
        val localPackages = dao.packages()
        val deletions = dao.eventJsonOfTypes(listOf(ERASE_TYPE)).map(EventCodec::decode)
        val staged = LearnerDatabase.open(context, File(work, SectionNames.DATABASE).absolutePath)
        return try {
            val source = staged.dao()
            val events = runCatching { source.allEventJson().map(EventCodec::decode) }
                .getOrElse { throw TransferException.Damaged(it) }
            val eventIds = events.mapTo(HashSet()) { it.eventId }
            val senses = events.mapNotNullTo(HashSet()) { it.senseKey }
            // The backup brings its own entries and packs; deleted words are not missing content either.
            val elsewhere = senses - source.allOverlaySenses().mapTo(HashSet()) { it.id } -
                Erasures.of(events + deletions).personalEntries
            val omitsConversations = "conversation" in manifest.omitted
            BackupPreview(
                alias = manifest.alias,
                createdAt = manifest.createdAt,
                words = senses.size,
                events = events.size,
                firstEventAt = events.minOfOrNull { it.occurredAtUtcMs },
                lastEventAt = events.maxOfOrNull { it.occurredAtUtcMs },
                conversations = if (omitsConversations) null else source.conversations().size,
                packages = manifest.packages,
                unknownWords = if (elsewhere.isEmpty()) 0 else (elsewhere - environment.knownSenses(elsewhere)).size,
                removedPackages = localPackages.filter { local -> manifest.packages.none { it.id == local.packageId } }
                    .map { it.title },
                remindersWereOn = preferences?.remindersEnabled == true,
                localEvents = localIds.size,
                onlyHere = localIds.count { it !in eventIds },
                deletedSince = deletions.filter { it.eventId !in eventIds }.sumOf { (it as DataErased).ids.size },
                differentHistory = identity.events > 0 && manifest.learnerIds.none { it in identity.learnerIds },
            )
        } finally {
            staged.close()
        }
    }

    private fun readPreferences(file: File): BackupPreferences? = file.takeIf { it.isFile }?.let {
        runCatching { preferencesJson.decodeFromString(BackupPreferences.serializer(), it.readText()) }.getOrNull()
    }

    private suspend fun storedIds(): List<String> = dao.eventIndex().map { it.eventId } +
        dao.conversations().map { it.id } + dao.allMessages().map { it.id } + dao.flags().map { it.id }

    /** Replaces the learner tables with those in [directory], then runs [reapply] in the same transaction. */
    private suspend fun replaceWith(
        directory: File,
        omitted: List<String>,
        reapply: suspend () -> Unit,
    ): RestoreResult {
        val source = LearnerDatabase.open(context, File(directory, SectionNames.DATABASE).absolutePath)
        try {
            val from = source.openHelper.writableDatabase
            val available = TableCopy.tables(from).toSet()
            store.replaceHistory {
                val to = database.openHelper.writableDatabase
                TableCopy.tables(to).filter { it !in omitted }.forEach { table ->
                    TableCopy.clear(to, table)
                    // Trust in other devices and exchange bookkeeping start over after a restore.
                    if (table in available && table !in NEVER_RESTORED) TableCopy.copy(from, to, table)
                }
                // A backup without chats still carries the reported questions, which add to the ones here.
                if ("flag" in omitted && "flag" in available) TableCopy.copy(from, to, "flag", QUESTION_FLAGS)
                closeSessions(to)
                reapply()
            }
        } finally {
            source.close()
        }
        return RestoreResult(dao.senseStates().size, dao.eventCount(), askAboutReminders = false)
    }

    /** A session left open in the copy belongs to a screen that no longer exists. */
    private fun closeSessions(db: SupportSQLiteDatabase) {
        db.execSQL("UPDATE session SET status = 'abandoned' WHERE status IN ('active', 'interrupted')")
    }

    private suspend fun snapshot(file: File, omitted: List<String>): BackupSummary {
        val copy = LearnerDatabase.open(context, file.absolutePath)
        try {
            val target = copy.openHelper.writableDatabase
            val summary = database.withTransaction {
                val source = database.openHelper.writableDatabase
                target.beginTransaction()
                try {
                    TableCopy.tables(source)
                        .filter { it !in NEVER_RESTORED && it !in omitted }
                        .forEach { TableCopy.copy(source, target, it) }
                    // Question reports have nothing to do with chats, and keep bad questions from returning.
                    if ("flag" in omitted) TableCopy.copy(source, target, "flag", QUESTION_FLAGS)
                    target.setTransactionSuccessful()
                } finally {
                    target.endTransaction()
                }
                BackupSummary(
                    words = dao.senseStates().size,
                    events = dao.eventCount(),
                    conversations = if (omitted.isEmpty()) dao.conversations().size else 0,
                )
            }
            // Fold the write-ahead log into the main file, which is the only one that gets packed.
            target.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
            return summary
        } finally {
            copy.close()
        }
    }

    private suspend fun saveSafetyCopy() {
        safety.deleteRecursively()
        safety.mkdirs()
        snapshot(File(safety, SectionNames.DATABASE), emptyList())
        val preferences = BackupPreferences.of(readSettings())
        File(safety, SectionNames.PREFERENCES)
            .writeText(preferencesJson.encodeToString(BackupPreferences.serializer(), preferences))
        File(safety, TAKEN_AT).writeText(clock.nowMs().toString())
    }

    private suspend fun manifest(identity: HistoryIdentity, omitted: List<String>): Manifest {
        val device = dao.currentDevice()
        val alias = device?.alias?.takeIf { it != DEFAULT_DEVICE_ALIAS } ?: environment.deviceName()
        return Manifest(
            format = TransferKind.BACKUP.format,
            formatVersion = TransferHeader.VERSION,
            exportId = ids.next(),
            createdAt = clock.nowMs(),
            appVersion = environment.appVersion,
            contentVersion = environment.contentVersion(),
            eventSchema = SUPPORTED_EVENT_SCHEMA,
            databaseSchema = LearnerDatabase.SCHEMA_VERSION,
            learnerIds = listOf(identity.learnerId) + (identity.learnerIds - identity.learnerId),
            studyZone = identity.zone,
            originId = device?.originId.orEmpty(),
            alias = alias,
            schedulers = listOf(SchedulerConfig.BASE),
            packages = dao.packages().map { PackageRef(it.packageId, it.revision, it.title) },
            omitted = omitted,
        )
    }

    private companion object {
        const val TAKEN_AT = "taken-at"
        const val RESTORED = "restored-ids"
        const val ERASE_TYPE = "data_erased"
        const val SAFETY_KEPT_MS = 7L * 24 * 60 * 60 * 1000
        val CONVERSATION_TABLES = listOf("conversation", "message", "flag")
        const val QUESTION_FLAGS = "kind = 'question'"

        /** Device-bound: trust in peers, exchange receipts and measured device settings. */
        val NEVER_RESTORED = setOf("peer", "sync_receipt", "device_config")
    }
}
