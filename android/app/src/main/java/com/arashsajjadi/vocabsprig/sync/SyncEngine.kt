package com.arashsajjadi.vocabsprig.sync

import androidx.room.withTransaction
import com.arashsajjadi.vocabsprig.data.AppClock
import com.arashsajjadi.vocabsprig.data.IdSource
import com.arashsajjadi.vocabsprig.data.learner.DEFAULT_DEVICE_ALIAS
import com.arashsajjadi.vocabsprig.data.learner.DeviceConfigEntity
import com.arashsajjadi.vocabsprig.data.learner.DeviceEntity
import com.arashsajjadi.vocabsprig.data.learner.EventRow
import com.arashsajjadi.vocabsprig.data.learner.HistoryIdentity
import com.arashsajjadi.vocabsprig.data.learner.Join
import com.arashsajjadi.vocabsprig.data.learner.LearnerDatabase
import com.arashsajjadi.vocabsprig.data.learner.LearnerStore
import com.arashsajjadi.vocabsprig.data.learner.MilestoneEntity
import com.arashsajjadi.vocabsprig.data.learner.PeerEntity
import com.arashsajjadi.vocabsprig.data.learner.QuarantineEntity
import com.arashsajjadi.vocabsprig.data.learner.SyncReceiptEntity
import com.arashsajjadi.vocabsprig.data.learner.deleteErasedCopies
import com.arashsajjadi.vocabsprig.data.learner.identity
import com.arashsajjadi.vocabsprig.data.learner.merge
import com.arashsajjadi.vocabsprig.learning.EventCodec
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.DataErased
import com.arashsajjadi.vocabsprig.learning.LearnerLinked
import com.arashsajjadi.vocabsprig.learning.LearningEvent
import com.arashsajjadi.vocabsprig.learning.PersonalEntrySaved
import com.arashsajjadi.vocabsprig.learning.Projector
import com.arashsajjadi.vocabsprig.learning.SchedulerConfig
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
import com.arashsajjadi.vocabsprig.sync.format.WireRanges
import com.arashsajjadi.vocabsprig.sync.merge.Erasures
import com.arashsajjadi.vocabsprig.sync.merge.Holdings
import com.arashsajjadi.vocabsprig.sync.merge.MergeRules
import com.arashsajjadi.vocabsprig.sync.merge.Rejected
import com.arashsajjadi.vocabsprig.sync.merge.SUPPORTED_EVENT_SCHEMA
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.InputStream
import java.io.OutputStream

/** Facts about this installation that go into a file or help to read one. */
class ExchangeEnvironment(
    val appVersion: String,
    val contentVersion: suspend () -> String,
    /** Shown to other devices until the learner names this one. */
    val deviceName: () -> String,
    /** Which of these sense ids this device has words for. */
    val knownSenses: suspend (Collection<String>) -> Set<String>,
)

data class ExportOptions(
    /** The receiving device, when it is known. */
    val peerId: String? = null,
    /** What the receiver already holds, so only the rest is sent. Null sends everything. */
    val peerHas: Holdings? = null,
    val includeConversations: Boolean = false,
)

data class ExportResult(val exportId: String, val events: Int, val conversations: Int)

enum class Relation {
    /** This device has no history yet and takes the file's. */
    JOIN,
    SAME_LEARNER,
    /** Two histories started apart; the learner must say both are theirs. */
    SEPARATE,
}

/** A verified, decoded progress file that has not touched stored data. */
class StagedSync(
    val manifest: Manifest,
    val events: List<LearningEvent>,
    val unreadable: List<Rejected>,
    val milestones: List<MilestoneRecord>,
    val conversations: List<ConversationRecord>,
    val messages: List<MessageRecord>,
)

data class ImportPreview(
    val relation: Relation,
    val alias: String,
    val createdAt: Long,
    /** True when this device made the file itself. */
    val ownFile: Boolean,
    val events: Int,
    val newEvents: Int,
    val conflicts: Int,
    val words: Int,
    val newWords: Int,
    val localWords: Int,
    val localEvents: Int,
    val firstEventAt: Long?,
    val lastEventAt: Long?,
    /** How far the sending device's clock is ahead of this one. */
    val clockAheadMs: Long,
    val unknownWords: Int,
    val contentVersion: String,
    /** Word packs the sending device has that this one lacks or has in another version. */
    val missingPackages: List<PackageRef>,
    val conversations: Int,
    /** The sender was removed from this device's trusted list. */
    val fromRemovedDevice: Boolean,
)

data class ImportResult(
    val alias: String,
    /** Null when the file came from this device. */
    val peerId: String?,
    val added: Int,
    val duplicates: Int,
    val conflicts: Int,
    val newWords: Int,
    val unknownWords: Int,
    /** More than one means the devices disagree about the goal and the learner should choose. */
    val goalChoices: Int,
    /** This device had no history of its own and took over the sender's. */
    val joined: Boolean = false,
    /** Everything the sending device had when it made the file. */
    val senderHolds: Holdings,
)

data class PeerOverview(
    val originId: String,
    val alias: String,
    /** Paired over Bluetooth with a confirmed code. */
    val paired: Boolean,
    val revoked: Boolean,
    val lastExchangeAt: Long?,
    /** Records here that this device hasn't been shown to hold. */
    val unconfirmed: Long,
)

data class SyncOverview(
    val deviceName: String,
    val originId: String,
    val events: Int,
    val peers: List<PeerOverview>,
    val goalChoices: List<GoalSpec>,
    val conflicts: Int,
    val unknownWords: Int,
    /** Records whose time can't be trusted; kept, but not used for scheduling. */
    val doubtfulTimes: Int,
)

class SeparateHistoriesException : IllegalStateException("These histories were started separately")

/**
 * The single path for moving learning history between devices. Files, the share sheet and Bluetooth all carry
 * the same encrypted package through the same checks and merge rules.
 */
class SyncEngine(
    private val database: LearnerDatabase,
    private val store: LearnerStore,
    private val clock: AppClock,
    private val environment: ExchangeEnvironment,
    private val ids: IdSource = IdSource.RANDOM,
    /** Called when this device joins another's history, which already sends the reminders. */
    private val onJoined: suspend () -> Unit = {},
    /** Called when an exchange brought deletions, so copies outside the database go too. */
    private val onErasure: () -> Unit = {},
) {
    private val dao = database.dao()

    /** Writes an encrypted progress file and closes [output]. */
    suspend fun export(
        output: OutputStream,
        key: RecoveryKey,
        options: ExportOptions = ExportOptions(),
    ): ExportResult = withContext(Dispatchers.IO) {
        store.learner() // Creates the identity on first use.
        val data = database.withTransaction { collect(options) }
        val exportId = ids.next()
        val manifest = manifest(exportId, data)
        val header = TransferHeader(TransferKind.SYNC, key.id).bytes()
        output.write(header)
        TransferCrypto.encrypt(output, key, header).use { encrypted ->
            val writer = ArchiveWriter(encrypted)
            val (goals, rest) = data.selected.partition { it.type == GOAL_TYPE }
            val (collections, events) = rest.partition { it.type in COLLECTION_TYPES }
            writer.lines(SectionNames.EVENTS, events.map { it.json })
            writer.lines(SectionNames.COLLECTIONS, collections.map { it.json })
            writer.lines(SectionNames.GOALS, goals.map { it.json })
            writer.lines(SectionNames.MILESTONES, data.milestones.map { encode(MilestoneRecord.serializer(), it) })
            writer.lines(SectionNames.CONVERSATIONS, data.conversations.map { encode(ConversationRecord.serializer(), it) })
            writer.lines(SectionNames.MESSAGES, data.messages.map { encode(MessageRecord.serializer(), it) })
            writer.finish(manifest)
        }
        dao.saveReceipt(
            SyncReceiptEntity(
                exportId, options.peerId.orEmpty(), encodeRanges(manifest.included), clock.nowMs(), acknowledgedAt = null,
            ),
        )
        ExportResult(exportId, data.selected.size, data.conversations.size)
    }

    /** Decrypts and verifies a progress file. Nothing is stored. */
    suspend fun read(input: InputStream, findKey: (keyId: String) -> RecoveryKey?): StagedSync =
        withContext(Dispatchers.IO) { readNow(input, findKey) }

    private fun readNow(input: InputStream, findKey: (keyId: String) -> RecoveryKey?): StagedSync {
        val (header, headerBytes) = TransferHeader.read(input)
        if (header.kind != TransferKind.SYNC) throw TransferException.NotATransferFile()
        val key = findKey(header.keyId) ?: throw TransferException.MissingKey(header.keyId)
        val lines = HashMap<String, MutableList<String>>()
        val manifest = ArchiveReader.read(
            TransferCrypto.decrypt(input, key, headerBytes),
            SectionNames.SYNC,
            onLine = { section, line -> lines.getOrPut(section) { mutableListOf() } += line },
        )
        check(manifest)
        val events = mutableListOf<LearningEvent>()
        val unreadable = mutableListOf<Rejected>()
        for (section in listOf(SectionNames.EVENTS, SectionNames.COLLECTIONS, SectionNames.GOALS)) {
            for (line in lines[section].orEmpty()) decodeEvent(line, manifest, events, unreadable)
        }
        fun <T> records(section: String, serializer: KSerializer<T>): List<T> = lines[section].orEmpty().map {
            runCatching { recordJson.decodeFromString(serializer, it) }.getOrElse { throw TransferException.Damaged() }
        }
        return StagedSync(
            manifest = manifest,
            events = events,
            unreadable = unreadable,
            milestones = records(SectionNames.MILESTONES, MilestoneRecord.serializer()),
            conversations = records(SectionNames.CONVERSATIONS, ConversationRecord.serializer()),
            messages = records(SectionNames.MESSAGES, MessageRecord.serializer()),
        )
    }

    suspend fun preview(staged: StagedSync): ImportPreview {
        val manifest = staged.manifest
        val identity = store.identity()
        val erasures = Erasures.of(storedEvents(ERASE_TYPE) + staged.events)
        val dry = MergeRules.classify(staged.events, dao.eventIndex(), erasures) { id ->
            dao.event(id)?.let { EventCodec.digest(erasures.scrub(EventCodec.decode(it.json))) }
        }
        val words = staged.events.mapNotNullTo(HashSet()) { it.senseKey }
        val localWords = dao.senseStates().mapTo(HashSet()) { it.senseId }
        val installed = dao.packages().associate { it.packageId to it.revision }
        return ImportPreview(
            relation = relation(identity, manifest),
            alias = manifest.alias,
            createdAt = manifest.createdAt,
            ownFile = manifest.originId == dao.currentDevice()?.originId,
            events = staged.events.size,
            newEvents = dry.fresh.size,
            conflicts = dry.rejected.size + staged.unreadable.size,
            words = words.size,
            newWords = words.count { it !in localWords },
            localWords = localWords.size,
            localEvents = identity.events,
            firstEventAt = staged.events.minOfOrNull { it.occurredAtUtcMs },
            lastEventAt = staged.events.maxOfOrNull { it.occurredAtUtcMs },
            clockAheadMs = manifest.createdAt - clock.nowMs(),
            // Words the file defines itself, and deleted ones, are not missing content.
            unknownWords = unknown(words - erasures.personalEntries - definedBy(staged.events)).size,
            contentVersion = manifest.contentVersion,
            missingPackages = manifest.packages.filter { installed[it.id] != it.revision },
            conversations = staged.conversations.size,
            fromRemovedDevice = dao.peer(manifest.originId)?.revoked == true,
        )
    }

    /**
     * Adds everything new from a verified file. Histories started apart are only combined when
     * [mergeSeparate] says the learner confirmed both are theirs.
     */
    suspend fun apply(staged: StagedSync, mergeSeparate: Boolean = false): ImportResult {
        val manifest = staged.manifest
        val holds = Holdings.fromWire(manifest.received)
        val wordsBefore = dao.senseStates().mapTo(HashSet()) { it.senseId }
        var joined = false
        val outcome = store.merge(
            incoming = staged.events,
            join = { identity ->
                when (relation(identity, manifest)) {
                    Relation.JOIN -> {
                        joined = true
                        Join.Adopt(manifest.learnerIds.first(), manifest.studyZone)
                    }
                    Relation.SAME_LEARNER -> Join.Same
                    Relation.SEPARATE -> {
                        if (!mergeSeparate) throw SeparateHistoriesException()
                        val union = identity.learnerIds + manifest.learnerIds
                        // The other device may already have recorded that both are one learner.
                        val recorded = staged.events.any { it is LearnerLinked && it.learnerIds.containsAll(union) }
                        if (recorded) Join.Same else Join.Link(union)
                    }
                }
            },
            alongside = { erasures ->
                staged.unreadable.forEach { quarantine(it) }
                mergeMilestones(staged.milestones)
                mergeConversations(staged.conversations, staged.messages, erasures)
                database.deleteErasedCopies(erasures)
                rememberSender(manifest, holds)
            },
        )
        if (outcome.added.any { it is DataErased }) onErasure()
        if (joined) onJoined()
        val wordsAfter = dao.senseStates().mapTo(HashSet()) { it.senseId }
        return ImportResult(
            alias = manifest.alias,
            peerId = manifest.originId.takeIf { it != dao.currentDevice()?.originId },
            added = outcome.added.size,
            duplicates = outcome.duplicates,
            conflicts = outcome.rejected.size + staged.unreadable.size,
            newWords = (wordsAfter - wordsBefore).size,
            unknownWords = unknown(outcome.added.mapNotNullTo(HashSet()) { it.senseKey }).size,
            goalChoices = goalChoices().size,
            joined = joined,
            senderHolds = holds,
        )
    }

    suspend fun overview(): SyncOverview {
        store.learner() // Creates the identity on first use.
        val device = checkNotNull(dao.currentDevice())
        val all = holdings()
        val events = dao.allEventJson().map(EventCodec::decode)
        val peers = dao.peers().filter { it.originId != device.originId }.map {
            PeerOverview(
                originId = it.originId,
                alias = it.alias,
                paired = it.certificateFingerprint != null,
                revoked = it.revoked,
                lastExchangeAt = it.lastExchangeAt,
                unconfirmed = (all - peerHolds(it.originId)).count(),
            )
        }
        return SyncOverview(
            deviceName = aliasOf(device),
            originId = device.originId,
            events = all.count().toInt(),
            peers = peers.sortedByDescending { it.lastExchangeAt ?: 0 },
            goalChoices = goalChoices(),
            conflicts = dao.quarantined().size,
            unknownWords = unknown(dao.eventSenseIds()).size,
            doubtfulTimes = Projector.clockSuspects(events, clock.nowMs()).size,
        )
    }

    suspend fun holdings(): Holdings = Holdings.of(dao.sequences().map { it.originId to it.originSeq })

    /** What [peerId] has reported holding, across every exchange with it. */
    suspend fun peerHolds(peerId: String): Holdings = dao.config(holdsKey(peerId))
        ?.let { runCatching { Holdings.fromWire(decodeRanges(it)) }.getOrNull() } ?: Holdings.EMPTY

    suspend fun rememberPeerHolds(peerId: String, holds: Holdings) {
        val total = peerHolds(peerId) + holds
        dao.saveConfig(DeviceConfigEntity(holdsKey(peerId), encodeRanges(total.toWire()), clock.nowMs()))
    }

    /** More than one entry means the learner should choose; the last is in force meanwhile. */
    suspend fun goalChoices(): List<GoalSpec> = Projector.goalChoices(storedEvents(GOAL_TYPE))

    /** The identity a connection announces, including every id already linked to it. */
    suspend fun identityForExchange(): HistoryIdentity = store.identity()

    suspend fun deviceName(): String {
        store.learner()
        return aliasOf(checkNotNull(dao.currentDevice()))
    }

    suspend fun rename(name: String) {
        store.learner()
        val device = checkNotNull(dao.currentDevice())
        dao.saveDevice(device.copy(alias = name.trim().take(MAX_ALIAS).ifEmpty { DEFAULT_DEVICE_ALIAS }))
    }

    /** Stops trusting a paired device. It must be confirmed again before any further Bluetooth exchange. */
    suspend fun revoke(peerId: String) {
        dao.peer(peerId)?.let { dao.savePeer(it.copy(revoked = true)) }
    }

    /** Removes a device that was revoked or only exchanged files. */
    suspend fun forget(peerId: String) {
        dao.deletePeer(peerId)
        dao.deleteConfig(holdsKey(peerId))
    }

    /** Set-aside records are never applied; discarding them only removes the copies kept for review. */
    suspend fun discardConflicts() = dao.clearQuarantine()

    private class Collected(
        val identity: HistoryIdentity,
        val rows: List<EventRow>,
        val selected: List<EventRow>,
        val milestones: List<MilestoneRecord>,
        val conversations: List<ConversationRecord>,
        val messages: List<MessageRecord>,
        val packages: List<PackageRef>,
        val device: DeviceEntity,
        val devices: List<DeviceEntity>,
    )

    private suspend fun collect(options: ExportOptions): Collected {
        val rows = dao.eventRows()
        val selected = options.peerHas?.let { has -> rows.filterNot { has.contains(it.originId, it.originSeq) } } ?: rows
        val conversations = if (options.includeConversations) dao.conversations() else emptyList()
        // Read in the same transaction as the events, so the file describes exactly what it carries.
        val learner = checkNotNull(dao.learner())
        val linked = rows.filter { it.type == LINK_TYPE }.map { EventCodec.decode(it.json) }
            .filterIsInstance<LearnerLinked>().flatMapTo(mutableSetOf()) { it.learnerIds }
        return Collected(
            identity = HistoryIdentity(learner.id, learner.zone, linked + learner.id, rows.size),
            rows = rows,
            selected = selected,
            milestones = dao.milestones().map { MilestoneRecord(it.key, it.achievedAt) },
            conversations = conversations.map(ConversationRecord::of),
            messages = if (conversations.isEmpty()) emptyList() else dao.allMessages().map(MessageRecord::of),
            packages = dao.packages().map { PackageRef(it.packageId, it.revision, it.title) },
            device = checkNotNull(dao.currentDevice()),
            devices = dao.devices(),
        )
    }

    private suspend fun manifest(exportId: String, data: Collected): Manifest {
        val identity = data.identity
        val held = Holdings.of(data.rows.map { it.originId to it.originSeq })
        val sent = Holdings.of(data.selected.map { it.originId to it.originSeq })
        val named = data.devices.filter { !it.isCurrent && it.alias != DEFAULT_DEVICE_ALIAS }
        return Manifest(
            format = TransferKind.SYNC.format,
            formatVersion = TransferHeader.VERSION,
            exportId = exportId,
            createdAt = clock.nowMs(),
            appVersion = environment.appVersion,
            contentVersion = environment.contentVersion(),
            eventSchema = SUPPORTED_EVENT_SCHEMA,
            databaseSchema = LearnerDatabase.SCHEMA_VERSION,
            // The sender's own id first: a device without history adopts it.
            learnerIds = listOf(identity.learnerId) + (identity.learnerIds - identity.learnerId).sorted(),
            studyZone = identity.zone,
            originId = data.device.originId,
            alias = aliasOf(data.device),
            schedulers = listOf(SchedulerConfig.BASE),
            aliases = named.associate { it.originId to it.alias } + (data.device.originId to aliasOf(data.device)),
            received = held.toWire(),
            requested = held.gaps().toWire(),
            included = sent.toWire(),
            packages = data.packages,
        )
    }

    private fun check(manifest: Manifest) {
        if (manifest.formatVersion > TransferHeader.VERSION || manifest.eventSchema > SUPPORTED_EVENT_SCHEMA) {
            throw TransferException.NewerVersion()
        }
        val sound = manifest.format == TransferKind.SYNC.format && manifest.learnerIds.isNotEmpty() &&
            manifest.originId.isNotBlank() && manifest.originId.length <= 128 &&
            runCatching { Holdings.fromWire(manifest.received) }.isSuccess
        if (!sound) throw TransferException.Damaged()
    }

    private fun decodeEvent(
        line: String,
        manifest: Manifest,
        events: MutableList<LearningEvent>,
        unreadable: MutableList<Rejected>,
    ) {
        if (runCatching { Json.parseToJsonElement(line) as JsonObject }.isFailure) {
            unreadable += Rejected(EventCodec.sha256(line).take(32), "invalid_json", line.take(MAX_KEPT))
            return
        }
        // Readable JSON that doesn't decode carries something this version doesn't know.
        val event = runCatching { EventCodec.decode(line) }.getOrElse { throw TransferException.NewerVersion() }
        if (event.schema > SUPPORTED_EVENT_SCHEMA) throw TransferException.NewerVersion()
        if (event.learnerId in manifest.learnerIds) {
            events += event
        } else {
            unreadable += Rejected(event.eventId.take(128), "invalid_learner", line.take(MAX_KEPT))
        }
    }

    /** A file that brings an identity this device hasn't confirmed needs the learner's say, even if it shares one. */
    private fun relation(identity: HistoryIdentity, manifest: Manifest): Relation = when {
        identity.events == 0 -> Relation.JOIN
        // Nothing to combine when the sender has no history yet.
        manifest.received.isEmpty() || identity.learnerIds.containsAll(manifest.learnerIds) -> Relation.SAME_LEARNER
        else -> Relation.SEPARATE
    }

    private suspend fun quarantine(entry: Rejected) = dao.quarantine(
        QuarantineEntity(EventCodec.sha256(entry.json), entry.eventId, entry.reason, entry.json, clock.nowMs()),
    )

    /** Milestones are earned once: kept by key with the earliest time, and not announced again. */
    private suspend fun mergeMilestones(records: List<MilestoneRecord>) {
        val valid = records.filter { it.key.length <= 100 }
        dao.addMilestones(valid.map { MilestoneEntity(it.key, it.achievedAt, seen = true) })
        valid.forEach { dao.moveMilestoneEarlier(it.key, it.achievedAt) }
    }

    private suspend fun mergeConversations(
        conversations: List<ConversationRecord>,
        messages: List<MessageRecord>,
        erasures: Erasures,
    ) {
        for (record in conversations) {
            if (record.id in erasures.conversations) continue
            val local = dao.conversation(record.id)
            if (local == null || record.updatedAt > local.updatedAt) dao.saveConversation(record.toEntity())
        }
        for (record in messages) {
            if (record.conversationId in erasures.conversations || dao.conversation(record.conversationId) == null) continue
            val local = dao.message(record.id)
            if (local == null) {
                dao.saveMessage(record.toEntity())
            } else if (record.flagged && !local.flagged) {
                // A response flagged anywhere stays flagged.
                dao.flagMessage(record.id, record.hidden)
            }
        }
    }

    private suspend fun rememberSender(manifest: Manifest, holds: Holdings) {
        val own = dao.currentDevice()?.originId
        val now = clock.nowMs()
        for ((origin, alias) in manifest.aliases + (manifest.originId to manifest.alias)) {
            if (origin == own || origin.length > 128) continue
            val name = alias.take(MAX_ALIAS)
            val device = dao.device(origin)?.copy(alias = name) ?: DeviceEntity(origin, name, now, isCurrent = false, nextSeq = 0)
            dao.saveDevice(device)
        }
        val sender = manifest.originId
        if (sender == own) return
        val name = manifest.alias.take(MAX_ALIAS)
        val peer = dao.peer(sender)?.copy(alias = name, lastExchangeAt = now)
            ?: PeerEntity(sender, name, certificateFingerprint = null, pairedAt = now, lastExchangeAt = now, revoked = false)
        dao.savePeer(peer)
        acknowledge(sender, holds)
    }

    /**
     * Records what [peerId] reports holding. A file sent earlier counts as delivered only once the other side
     * holds everything it carried.
     */
    suspend fun acknowledge(peerId: String, holds: Holdings) {
        rememberPeerHolds(peerId, holds)
        val known = peerHolds(peerId)
        dao.allReceipts()
            .filter { it.acknowledgedAt == null && (it.peerId.isEmpty() || it.peerId == peerId) }
            .filter { receipt -> runCatching { known.covers(Holdings.fromWire(decodeRanges(receipt.sent))) }.getOrDefault(false) }
            .forEach { dao.saveReceipt(it.copy(peerId = peerId, acknowledgedAt = clock.nowMs())) }
    }

    private suspend fun unknown(senses: Collection<String>): Set<String> {
        val wanted = senses.toSet() - Erasures.of(storedEvents(ERASE_TYPE)).personalEntries
        if (wanted.isEmpty()) return emptySet()
        return wanted - environment.knownSenses(wanted)
    }

    private fun definedBy(events: List<LearningEvent>): Set<String> =
        events.filterIsInstance<PersonalEntrySaved>().mapTo(HashSet()) { it.entryId }

    private suspend fun storedEvents(type: String): List<LearningEvent> =
        dao.eventJsonOfTypes(listOf(type)).map(EventCodec::decode)

    private fun aliasOf(device: DeviceEntity): String =
        if (device.alias == DEFAULT_DEVICE_ALIAS) environment.deviceName() else device.alias

    private fun holdsKey(peerId: String) = "sync.has.$peerId"

    private fun <T> encode(serializer: KSerializer<T>, value: T): String = recordJson.encodeToString(serializer, value)

    private fun encodeRanges(ranges: WireRanges): String = Json.encodeToString(rangesSerializer, ranges)

    private fun decodeRanges(text: String): WireRanges = Json.decodeFromString(rangesSerializer, text)

    private companion object {
        const val GOAL_TYPE = "goal_set"
        const val ERASE_TYPE = "data_erased"
        const val LINK_TYPE = "learner_linked"
        const val MAX_ALIAS = 60
        const val MAX_KEPT = 4000
        val COLLECTION_TYPES = setOf("membership_added", "membership_removed", "personal_entry_saved", ERASE_TYPE)
        val rangesSerializer = MapSerializer(String.serializer(), ListSerializer(ListSerializer(Long.serializer())))
    }
}
