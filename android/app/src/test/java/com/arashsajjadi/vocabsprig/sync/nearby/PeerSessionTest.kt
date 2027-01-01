package com.arashsajjadi.vocabsprig.sync.nearby

import com.arashsajjadi.vocabsprig.sync.TestDevice
import com.arashsajjadi.vocabsprig.sync.format.RecoveryKey
import com.arashsajjadi.vocabsprig.sync.keys.KeyRing
import com.arashsajjadi.vocabsprig.sync.keys.MemorySecretBox
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.net.ServerSocket
import java.net.Socket

/** Two devices talking over a real socket pair, with the same TLS, frames and merge code as Bluetooth. */
@RunWith(RobolectricTestRunner::class)
class PeerSessionTest {
    private class Endpoint(val device: TestDevice, directory: File) {
        val keys = KeyRing(File(directory, "${device.name}/keys.json"), MemorySecretBox())
        var identity = testIdentity()
        val session = PeerSession(
            device.engine, device.db, keys, { identity }, device.clock, File(directory, "${device.name}/work"),
            // Generous, so a busy build machine can't fail a test; no test here waits for one to expire.
            idleTimeoutMs = 30_000, confirmTimeoutMs = 30_000,
        )
        val asked = mutableListOf<PairingRequest>()
        var accepts = true
    }

    private val directory = kotlin.io.path.createTempDirectory("peers").toFile()
    private val endpoints = mutableListOf<Endpoint>()

    private fun endpoint(name: String) = Endpoint(TestDevice(name), directory).also { endpoints += it }

    @After
    fun close() {
        endpoints.forEach { it.device.close() }
        directory.deleteRecursively()
    }

    private fun connection(socket: Socket) = PeerConnection(socket.getInputStream(), socket.getOutputStream(), socket::close)

    private fun sockets(): Pair<Socket, Socket> = ServerSocket(0).use { server ->
        val client = Socket("127.0.0.1", server.localPort)
        client to server.accept()
    }

    /** Runs both ends; each result is the outcome or the failure of that side. */
    private suspend fun meet(
        initiator: Endpoint,
        listener: Endpoint,
        onListenerStep: (PeerStep, Socket) -> Unit = { _, _ -> },
    ): Pair<Result<PeerResult>, Result<PeerResult>> = coroutineScope {
        val (client, server) = sockets()
        fun side(endpoint: Endpoint, socket: Socket, role: Role, onStep: (PeerStep) -> Unit): Deferred<Result<PeerResult>> =
            async(Dispatchers.IO) {
                // Both devices show the same moment, so evaluation matches.
                runCatching {
                    endpoint.session.run(
                        connection(socket), role, includeConversations = false,
                        confirm = { request -> endpoint.asked += request; endpoint.accepts },
                        onStep = onStep,
                    )
                }
            }
        val first = side(initiator, client, Role.INITIATOR) {}
        val second = side(listener, server, Role.LISTENER) { onListenerStep(it, server) }
        withTimeout(90_000) { first.await() to second.await() }
    }

    private suspend fun TestDevice.studied(day: Int, vararg senses: String) {
        senses.forEach {
            clock.at(day)
            store.introduce(it, 1)
            clock.at(day, 11)
            answer(it)
        }
        clock.at(10)
    }

    @Test
    fun firstMeetingShowsMatchingCodesAndSyncsBothWays() = runBlocking {
        val phone = endpoint("phone")
        val tablet = endpoint("tablet")
        phone.device.studied(2, "a", "b")
        tablet.device.clock.at(10)

        val (from, to) = meet(phone, tablet)

        val asked = phone.asked.single()
        val answered = tablet.asked.single()
        assertTrue(asked.newDevice && answered.newDevice)
        assertFalse(asked.combinesHistories)
        assertEquals("each screen shows the other's number", asked.thisDigits, answered.peerDigits)
        assertEquals(asked.peerDigits, answered.thisDigits)
        assertNotEquals(asked.thisDigits, asked.peerDigits)
        assertEquals("Phone tablet", asked.peerName)

        assertEquals(4, from.getOrThrow().sent)
        assertEquals(4, to.getOrThrow().received.added)
        assertTrue(from.getOrThrow().delivered && to.getOrThrow().delivered)
        assertEquals(phone.device.canonical()["events"], tablet.device.canonical()["events"])
        assertEquals("one key for both afterwards", phone.keys.primary(), tablet.keys.primary())
        assertEquals(0, phone.device.engine.overview().peers.single().unconfirmed)

        // Known devices exchange without asking again, in both directions.
        phone.device.studied(11, "c")
        tablet.device.clock.at(11, 12)
        tablet.device.answer("a")
        phone.device.clock.at(12)
        tablet.device.clock.at(12)
        val (again, back) = meet(tablet, phone)
        assertEquals(1, again.getOrThrow().sent)
        assertEquals(2, back.getOrThrow().sent)
        assertEquals(1, phone.asked.size)
        assertEquals(1, tablet.asked.size)
        assertEquals(phone.device.canonical()["events"], tablet.device.canonical()["events"])
        assertEquals(phone.device.canonical()["senses"], tablet.device.canonical()["senses"])
    }

    @Test
    fun aReplacedKeyNeverComesBackFromADeviceThatKeptIt() = runBlocking {
        val phone = endpoint("phone")
        val tablet = endpoint("tablet")
        val old = tablet.keys.primaryOrCreate()
        tablet.device.studied(2, "a", "b")
        // Replaced on the phone, which has less history, so the old rule would have preferred the tablet's key.
        phone.keys.primaryOrCreate()
        val new = phone.keys.rotate()

        meet(tablet, phone).let { (a, b) ->
            assertTrue("the tablet is told its key changed", a.getOrThrow().keyReplaced)
            assertFalse(b.getOrThrow().keyReplaced)
        }

        assertEquals(new, tablet.keys.primary())
        assertEquals(new, phone.keys.primary())
        assertEquals("the tablet no longer makes files with the old key", new, tablet.keys.replyKey(old))
    }

    @Test
    fun decliningOnEitherScreenExchangesNothing() = runBlocking {
        val phone = endpoint("phone")
        val tablet = endpoint("tablet")
        phone.device.studied(2, "a")
        tablet.accepts = false

        val (from, to) = meet(phone, tablet)

        assertEquals(true, (from.exceptionOrNull() as PeerDeclinedException).byPeer)
        assertEquals(false, (to.exceptionOrNull() as PeerDeclinedException).byPeer)
        assertTrue(tablet.device.store.events().isEmpty())
        assertTrue(phone.device.db.dao().peers().isEmpty() && tablet.device.db.dao().peers().isEmpty())
    }

    @Test
    fun separateHistoriesAreNamedBeforeTheyAreCombined() = runBlocking {
        val phone = endpoint("phone")
        val tablet = endpoint("tablet")
        phone.device.studied(2, "a", "b")
        tablet.device.studied(3, "c")

        val (from, to) = meet(phone, tablet)
        from.getOrThrow()
        to.getOrThrow()

        assertTrue(phone.asked.single().combinesHistories && tablet.asked.single().combinesHistories)
        assertEquals(1, phone.asked.single().peerWords)
        assertEquals(2, phone.asked.single().localWords)
        assertEquals(setOf("a", "b", "c"), phone.device.store.allSenseStates().keys)
        assertEquals(phone.device.canonical()["events"], tablet.device.canonical()["events"])
        assertEquals(phone.device.canonical()["senses"], tablet.device.canonical()["senses"])
    }

    @Test
    fun aRemovedOrChangedDeviceIsAskedAboutAgain() = runBlocking {
        val phone = endpoint("phone")
        val tablet = endpoint("tablet")
        phone.device.studied(2, "a")
        meet(phone, tablet).first.getOrThrow()

        val tabletId = tablet.device.db.dao().currentDevice()!!.originId
        phone.device.engine.revoke(tabletId)
        meet(phone, tablet).first.getOrThrow()
        assertEquals("the one who removed it is asked", 2, phone.asked.size)
        assertEquals("and so is the other side", 2, tablet.asked.size)

        // A different key under the same name is not the same device.
        tablet.identity = testIdentity()
        meet(phone, tablet).first.getOrThrow()
        assertTrue(phone.asked.last().newDevice)
    }

    @Test
    fun aConnectionLostAfterSavingStillConverges() = runBlocking {
        val phone = endpoint("phone")
        val tablet = endpoint("tablet")
        phone.device.studied(2, "a")
        tablet.device.clock.at(10)

        // The listener saves, then the link drops before the receipt can leave.
        val (from, to) = meet(phone, tablet) { step, socket -> if (step == PeerStep.SAVING) socket.close() }
        assertTrue(from.isFailure && to.isFailure)
        assertEquals(1, tablet.device.store.allSenseStates().size)
        assertEquals(2, phone.device.engine.overview().peers.single().unconfirmed)

        val (retry, _) = meet(phone, tablet)
        assertEquals("nothing is sent twice", 0, retry.getOrThrow().sent)
        assertEquals(0, phone.device.engine.overview().peers.single().unconfirmed)
        assertEquals(phone.device.canonical()["events"], tablet.device.canonical()["events"])
    }

    @Test
    fun aConnectionLostMidTransferAppliesNothing() = runBlocking {
        val phone = endpoint("phone")
        val tablet = endpoint("tablet")
        phone.device.studied(2, "a", "b")
        tablet.device.clock.at(10)

        val (from, to) = meet(phone, tablet) { step, socket -> if (step == PeerStep.RECEIVING) socket.close() }
        assertTrue(from.isFailure && to.isFailure)
        assertTrue("nothing half-saved", tablet.device.store.events().isEmpty())

        meet(phone, tablet).let { (a, b) -> a.getOrThrow(); b.getOrThrow() }
        assertEquals(phone.device.canonical()["events"], tablet.device.canonical()["events"])
    }

    @Test
    fun cancellingEndsAWaitingSession() = runBlocking {
        val phone = endpoint("phone")
        val (client, server) = sockets()
        val waiting = async(Dispatchers.IO) {
            phone.session.run(connection(server), Role.LISTENER, false, confirm = { awaitCancellation() })
        }
        withTimeout(10_000) {
            kotlinx.coroutines.delay(300)
            waiting.cancelAndJoin()
        }
        assertTrue(waiting.isCancelled)
        client.close()
    }
}
