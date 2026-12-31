package com.arashsajjadi.vocabsprig.sync

import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.arashsajjadi.vocabsprig.sync.keys.KeyRing
import com.arashsajjadi.vocabsprig.sync.keys.KeystoreSecretBox
import com.arashsajjadi.vocabsprig.sync.nearby.PeerIdentity
import com.arashsajjadi.vocabsprig.sync.nearby.TlsChannel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * What only a real device can show: keys held by the Android keystore doing their work. Run by hand, as JVM
 * tests have no keystore.
 */
@RunWith(AndroidJUnit4::class)
class KeystoreOnDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun recoveryKeysAreSealedByTheKeystore() {
        val file = File(context.cacheDir, "keystore-test.json")
        val box = KeystoreSecretBox("vocabsprig.test.keyring")
        try {
            val key = KeyRing(file, box).primaryOrCreate()
            assertArrayEquals(key.bytes(), KeyRing(file, box).primary()!!.bytes())
            box.destroy()
            assertNull(KeyRing(file, box).find(key.id))
        } finally {
            box.destroy()
            file.delete()
        }
    }

    @Test
    fun keystoreIdentitiesCompleteATlsExchange() {
        val names = listOf("vocabsprig.test.a", "vocabsprig.test.b")
        try {
            val (first, second) = names.map(PeerIdentity::fromKeystore)
            exchange(first, second, "TLSv1.3")
            exchange(first, second, "TLSv1.2")
        } finally {
            names.forEach(PeerIdentity::destroy)
        }
    }

    private fun exchange(client: PeerIdentity, server: PeerIdentity, protocol: String) {
        // A local socket pair needs no network permission.
        val pipes = ParcelFileDescriptor.createSocketPair()
        val pool = Executors.newFixedThreadPool(2)
        try {
            val sent = listOf(Random(1).nextBytes(500_000), Random(2).nextBytes(500_000))
            val sides = listOf(client, server).mapIndexed { index, identity ->
                pool.submit<Pair<String, ByteArray>> {
                    val descriptor = pipes[index].fileDescriptor
                    val tls = TlsChannel.handshake(
                        identity.sslContext(protocol), index == 0, FileInputStream(descriptor),
                        FileOutputStream(descriptor),
                    )
                    val received = ByteArray(sent[1 - index].size)
                    val input = DataInputStream(tls.input)
                    if (index == 0) {
                        tls.output.write(sent[index])
                        input.readFully(received)
                    } else {
                        input.readFully(received)
                        tls.output.write(sent[index])
                    }
                    PeerIdentity.fingerprintOf(tls.peerCertificate) to received
                }
            }.map { it.get(60, TimeUnit.SECONDS) }

            assertEquals(server.fingerprint, sides[0].first)
            assertEquals(client.fingerprint, sides[1].first)
            assertArrayEquals(sent[1], sides[0].second)
            assertArrayEquals(sent[0], sides[1].second)
        } finally {
            pool.shutdownNow()
            pipes.forEach { it.close() }
        }
    }
}
