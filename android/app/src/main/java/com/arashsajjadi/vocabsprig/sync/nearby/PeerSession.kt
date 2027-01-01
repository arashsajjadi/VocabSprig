package com.arashsajjadi.vocabsprig.sync.nearby

import com.arashsajjadi.vocabsprig.data.AppClock
import com.arashsajjadi.vocabsprig.data.IdSource
import com.arashsajjadi.vocabsprig.data.learner.LearnerDatabase
import com.arashsajjadi.vocabsprig.data.learner.PeerEntity
import com.arashsajjadi.vocabsprig.sync.ExportOptions
import com.arashsajjadi.vocabsprig.sync.ImportResult
import com.arashsajjadi.vocabsprig.sync.SyncEngine
import com.arashsajjadi.vocabsprig.sync.format.RecoveryKey
import com.arashsajjadi.vocabsprig.sync.format.TransferException
import com.arashsajjadi.vocabsprig.sync.keys.KeyRing
import com.arashsajjadi.vocabsprig.sync.merge.Holdings
import com.arashsajjadi.vocabsprig.sync.merge.SUPPORTED_EVENT_SCHEMA
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** A connected pair of streams, from Bluetooth in the app. Closing it ends any blocked read or write. */
class PeerConnection(
    val input: InputStream,
    val output: OutputStream,
    private val closer: () -> Unit,
) : Closeable {
    override fun close() {
        runCatching(closer)
    }
}

enum class Role { INITIATOR, LISTENER }

enum class PeerStep { SECURING, CONFIRMING, SENDING, RECEIVING, SAVING }

/** What a person checks on both screens before anything is exchanged. */
data class PairingRequest(
    val peerName: String,
    val thisName: String,
    val thisDigits: String,
    val peerDigits: String,
    /** The devices don't know each other yet, so the digits must be compared. */
    val newDevice: Boolean,
    /** Both have history that was started separately and would be combined. */
    val combinesHistories: Boolean,
    val peerWords: Int,
    val localWords: Int,
)

data class PeerResult(
    val peerName: String,
    val received: ImportResult,
    val sent: Int,
    /** The other device reported that it saved what was sent. */
    val delivered: Boolean,
    /** This device took over the other's recovery key, so a copy of its old one no longer opens new files. */
    val keyReplaced: Boolean = false,
)

class PeerDeclinedException(val byPeer: Boolean) : IOException(
    if (byPeer) "The other device declined" else "Declined on this device",
)

/**
 * One two-way exchange over an open connection: TLS with each side's own certificate, confirmation by the
 * people holding the devices, then the same encrypted packages and merge rules as files. Nothing is applied
 * before confirmation, and a receipt follows only after the data is saved.
 */
class PeerSession(
    private val engine: SyncEngine,
    private val database: LearnerDatabase,
    private val keys: KeyRing,
    private val identity: () -> PeerIdentity,
    private val clock: AppClock,
    private val workDirectory: File,
    private val ids: IdSource = IdSource.RANDOM,
    private val idleTimeoutMs: Long = 60_000,
    private val confirmTimeoutMs: Long = 5 * 60_000,
) {
    private val dao = database.dao()

    suspend fun run(
        connection: PeerConnection,
        role: Role,
        includeConversations: Boolean,
        confirm: suspend (PairingRequest) -> Boolean,
        onStep: (PeerStep) -> Unit = {},
    ): PeerResult = withContext(Dispatchers.IO) {
        val work = File(workDirectory, "nearby-${ids.next()}").apply { mkdirs() }
        val watchdog = Watchdog(this, connection)
        try {
            exchange(connection, role, includeConversations, confirm, onStep, watchdog, work)
        } catch (e: IOException) {
            // A cancelled session closes the connection, which surfaces as an I/O error.
            ensureActive()
            throw e
        } finally {
            watchdog.stop()
            connection.close()
            work.deleteRecursively()
        }
    }

    private suspend fun exchange(
        connection: PeerConnection,
        role: Role,
        includeConversations: Boolean,
        confirm: suspend (PairingRequest) -> Boolean,
        onStep: (PeerStep) -> Unit,
        watchdog: Watchdog,
        work: File,
    ): PeerResult {
        onStep(PeerStep.SECURING)
        watchdog.allow(idleTimeoutMs)
        val own = identity()
        val channel = TlsChannel.handshake(own.sslContext(), role == Role.INITIATOR, connection.input, connection.output)
        val frames = Frames(DataInputStream(channel.input), DataOutputStream(channel.output.buffered()))
        val fingerprint = PeerIdentity.fingerprintOf(channel.peerCertificate)
        val known = dao.peers().firstOrNull { it.certificateFingerprint == fingerprint && !it.revoked }

        val mine = hello(trusted = known != null)
        val theirs = if (role == Role.INITIATOR) {
            frames.send(Frame.HELLO, Hello.serializer(), mine)
            frames.receive(Frame.HELLO, Hello.serializer())
        } else {
            frames.receive(Frame.HELLO, Hello.serializer()).also { frames.send(Frame.HELLO, Hello.serializer(), mine) }
        }
        if (theirs.protocol != PROTOCOL || theirs.eventSchema > SUPPORTED_EVENT_SCHEMA) {
            throw TransferException.NewerVersion()
        }
        if (theirs.originId.isBlank() || theirs.originId.length > 128 || theirs.originId == mine.originId) {
            throw TransferException.Damaged()
        }
        val peerName = theirs.alias.take(MAX_NAME)

        // Either side not knowing the other means both people look at the digits again.
        val newDevice = known == null || !theirs.trusted
        val combines = mine.events > 0 && theirs.events > 0 && !mine.learnerIds.containsAll(theirs.learnerIds)
        onStep(PeerStep.CONFIRMING)
        watchdog.allow(confirmTimeoutMs)
        val accepted = !newDevice && !combines || confirm(
            PairingRequest(
                peerName = peerName,
                thisName = mine.alias,
                thisDigits = PeerIdentity.digits(own.fingerprint),
                peerDigits = PeerIdentity.digits(fingerprint),
                newDevice = newDevice,
                combinesHistories = combines,
                peerWords = theirs.words,
                localWords = mine.words,
            ),
        )
        frames.send(Frame.DECISION, Decision.serializer(), Decision(accepted))
        if (!accepted) throw PeerDeclinedException(byPeer = false)
        if (!frames.receive(Frame.DECISION, Decision.serializer()).accept) throw PeerDeclinedException(byPeer = true)
        watchdog.allow(idleTimeoutMs)
        trust(theirs.originId, peerName, fingerprint)
        val keyReplaced = agreeOnKey(frames, mine, theirs)

        val peerHas = runCatching { Holdings.fromWire(theirs.received) }.getOrElse { throw TransferException.Damaged(it) }
        val options = ExportOptions(theirs.originId, peerHas, includeConversations)
        val received: ImportResult
        val sent: Int
        val delivered: Boolean
        if (role == Role.INITIATOR) {
            sent = send(frames, work, options, onStep)
            delivered = receipt(frames, theirs.originId)
            received = receive(frames, work, theirs.originId, combines, onStep, watchdog)
        } else {
            received = receive(frames, work, theirs.originId, combines, onStep, watchdog)
            sent = send(frames, work, options, onStep)
            delivered = receipt(frames, theirs.originId)
        }
        channel.close()
        return PeerResult(peerName, received, sent, delivered, keyReplaced)
    }

    private suspend fun hello(trusted: Boolean): Hello {
        val overview = engine.overview()
        val identity = engine.identityForExchange()
        return Hello(
            protocol = PROTOCOL,
            originId = overview.originId,
            alias = overview.deviceName,
            learnerIds = identity.learnerIds.toList(),
            events = identity.events,
            words = dao.senseStates().size,
            eventSchema = SUPPORTED_EVENT_SCHEMA,
            keyId = keys.primaryOrCreate().id,
            keyGeneration = keys.generation(),
            trusted = trusted,
            received = engine.holdings().toWire(),
        )
    }

    private suspend fun trust(originId: String, name: String, fingerprint: String) {
        // A device that was restored keeps its certificate but writes under a new origin.
        dao.peers().filter { it.certificateFingerprint == fingerprint && it.originId != originId }
            .forEach { dao.deletePeer(it.originId) }
        val previous = dao.peer(originId)
        dao.savePeer(
            PeerEntity(
                originId = originId,
                alias = name,
                certificateFingerprint = fingerprint,
                pairedAt = previous?.pairedAt ?: clock.nowMs(),
                lastExchangeAt = previous?.lastExchangeAt,
                revoked = false,
            ),
        )
    }

    /**
     * Both devices end up with one primary key: a replacement over the key it replaced, otherwise the one
     * belonging to the history being joined.
     */
    private fun agreeOnKey(frames: Frames, mine: Hello, theirs: Hello): Boolean {
        if (mine.keyId == theirs.keyId) return false
        val mineWins = when {
            mine.keyGeneration != theirs.keyGeneration -> mine.keyGeneration > theirs.keyGeneration
            (mine.events > 0) == (theirs.events > 0) -> mine.keyId < theirs.keyId
            else -> mine.events > 0
        }
        if (mineWins) {
            frames.send(Frame.KEY, checkNotNull(keys.find(mine.keyId)).bytes())
        } else {
            val bytes = frames.receive(Frame.KEY)
            if (bytes.size != RecoveryKey.SIZE) throw TransferException.Damaged()
            keys.add(RecoveryKey.fromBytes(bytes), makePrimary = true, generation = theirs.keyGeneration)
        }
        return !mineWins
    }

    private suspend fun send(frames: Frames, work: File, options: ExportOptions, onStep: (PeerStep) -> Unit): Int {
        onStep(PeerStep.SENDING)
        val file = File(work, "outgoing")
        val result = file.outputStream().use { engine.export(it, keys.primaryOrCreate(), options) }
        frames.send(Frame.PACKAGE, file)
        return result.events
    }

    private suspend fun receipt(frames: Frames, peerId: String): Boolean {
        val receipt = frames.receive(Frame.RECEIPT, Receipt.serializer())
        if (!receipt.applied) return false
        val holds = runCatching { Holdings.fromWire(receipt.received) }.getOrElse { throw TransferException.Damaged(it) }
        engine.acknowledge(peerId, holds)
        return true
    }

    private suspend fun receive(
        frames: Frames,
        work: File,
        peerId: String,
        mergeSeparate: Boolean,
        onStep: (PeerStep) -> Unit,
        watchdog: Watchdog,
    ): ImportResult {
        onStep(PeerStep.RECEIVING)
        val file = File(work, "incoming")
        watchdog.allow(TRANSFER_TIMEOUT_MS)
        frames.receive(Frame.PACKAGE, file)
        onStep(PeerStep.SAVING)
        val result = try {
            val staged = file.inputStream().use { input -> engine.read(input, keys::find) }
            if (staged.manifest.originId != peerId) throw TransferException.Damaged()
            engine.apply(staged, mergeSeparate)
        } catch (e: Exception) {
            runCatching { frames.send(Frame.RECEIPT, Receipt.serializer(), Receipt(applied = false)) }
            throw e
        }
        // Only now, with the data committed, does the other side hear that it arrived.
        frames.send(Frame.RECEIPT, Receipt.serializer(), Receipt(applied = true, engine.holdings().toWire()))
        watchdog.allow(idleTimeoutMs)
        return result
    }

    /** Closes a connection that stays silent too long, or at once when the session is cancelled. */
    private class Watchdog(scope: CoroutineScope, private val connection: PeerConnection) {
        @Volatile
        private var deadline = Long.MAX_VALUE

        private val job: Job = scope.launch(Dispatchers.Default) {
            try {
                while (System.nanoTime() < deadline) delay(TICK_MS)
            } finally {
                connection.close()
            }
        }

        fun allow(millis: Long) {
            deadline = System.nanoTime() + millis * 1_000_000
        }

        fun stop() = job.cancel()
    }

    private companion object {
        const val PROTOCOL = 1
        const val MAX_NAME = 60
        const val TICK_MS = 200L
        const val TRANSFER_TIMEOUT_MS = 5 * 60_000L
    }
}
