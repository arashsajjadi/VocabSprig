package com.arashsajjadi.vocabsprig.sync.nearby

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.net.ServerSocket
import java.net.Socket
import java.security.cert.X509Certificate
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.random.Random

class TlsChannelTest {
    private val client = testIdentity()
    private val server = testIdentity()

    private fun exchange(protocol: String, size: Int) {
        val pool = Executors.newFixedThreadPool(2)
        try {
            ServerSocket(0).use { listener ->
                val dialled = Socket("127.0.0.1", listener.localPort)
                val accepted = listener.accept()
                val fromClient = Random(1).nextBytes(size)
                val fromServer = Random(2).nextBytes(size)

                fun side(socket: Socket, identity: PeerIdentity, isClient: Boolean, out: ByteArray) = pool.submit<Pair<X509Certificate, ByteArray>> {
                    val tls = TlsChannel.handshake(
                        identity.sslContext(protocol), isClient, socket.getInputStream(), socket.getOutputStream(),
                    )
                    val received = ByteArray(size)
                    val input = DataInputStream(tls.input)
                    // One side talks first so a large transfer can't fill both socket buffers at once.
                    if (isClient) {
                        tls.output.write(out)
                        input.readFully(received)
                    } else {
                        input.readFully(received)
                        tls.output.write(out)
                    }
                    tls.peerCertificate to received
                }

                val clientSide = side(dialled, client, true, fromClient)
                val serverSide = side(accepted, server, false, fromServer)
                val (seenByClient, gotByClient) = clientSide.get(30, TimeUnit.SECONDS)
                val (seenByServer, gotByServer) = serverSide.get(30, TimeUnit.SECONDS)

                assertArrayEquals(fromServer, gotByClient)
                assertArrayEquals(fromClient, gotByServer)
                assertEquals(server.fingerprint, PeerIdentity.fingerprintOf(seenByClient))
                assertEquals(client.fingerprint, PeerIdentity.fingerprintOf(seenByServer))
                dialled.close()
                accepted.close()
            }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun bothSidesProveTheirKeysAndCarryLargeData() = exchange("TLSv1.3", 3_000_000)

    /** Android 8 and 9 have no TLS 1.3. */
    @Test
    fun olderProtocolWorksToo() = exchange("TLSv1.2", 200_000)

    @Test
    fun theComparisonDigitsAreTwentyAndStable() {
        val digits = PeerIdentity.digits(client.fingerprint)
        assertEquals(digits, PeerIdentity.digits(client.fingerprint))
        assertTrue(digits, Regex("(\\d{4} ){4}\\d{4}").matches(digits))
    }
}
