package com.arashsajjadi.vocabsprig.sync.keys

import com.arashsajjadi.vocabsprig.sync.format.RecoveryKey
import com.arashsajjadi.vocabsprig.sync.format.TransferException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

/** Stands in for the Android keystore, which the JVM doesn't have: real AES-GCM under an in-memory key. */
class MemorySecretBox : SecretBox {
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    var broken = false

    override fun seal(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
        return cipher.iv + cipher.doFinal(plain)
    }

    override fun open(sealed: ByteArray): ByteArray {
        check(!broken) { "keystore unavailable" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            .apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, sealed, 0, 12)) }
        return cipher.doFinal(sealed, 12, sealed.size - 12)
    }

    override fun destroy() {
        broken = true
    }
}

class KeyRingTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val box = MemorySecretBox()
    private val file by lazy { File(folder.root, "sync/keys.json") }
    private fun ring() = KeyRing(file, box)

    @Test
    fun theFirstKeyIsMadeOnceAndSurvivesARestartSealed() {
        val key = ring().primaryOrCreate()
        assertEquals(key, ring().primaryOrCreate())
        assertEquals(key, ring().find(key.id))
        val text = file.readText()
        assertFalse(key.code() in text)
        assertFalse(key.code().replace("-", "") in text)
    }

    @Test
    fun olderKeysStillOpenOlderFiles() {
        val first = ring().primaryOrCreate()
        val second = ring().rotate()
        assertEquals(second, ring().primary())
        assertEquals(first, ring().find(first.id))
    }

    @Test
    fun aReplacedKeyNeverMakesFilesAgain() {
        val first = ring().primaryOrCreate()
        val second = ring().rotate()
        assertEquals(1, ring().generation())
        assertEquals(second, ring().replyKey(first))
        val other = RecoveryKey.generate()
        assertEquals("another device's own key is fine", other, ring().replyKey(other))
        assertEquals(second, ring().replyKey(null))
    }

    @Test
    fun aTypedKeyMustMatchTheFile() {
        val other = RecoveryKey.generate()
        assertThrows(TransferException.WrongKey::class.java) { ring().unlock("not a key", other.id) }
        assertThrows(TransferException.WrongKey::class.java) { ring().unlock(RecoveryKey.generate().code(), other.id) }
        assertNull(ring().find(other.id))
        assertEquals(other, ring().unlock(other.code().lowercase(), other.id))
        assertEquals(other, ring().find(other.id))
    }

    @Test
    fun aKeystoreFailureDoesNotThrowKeysAway() {
        val first = ring().primaryOrCreate()
        box.broken = true
        assertNull(ring().primary())
        ring().add(RecoveryKey.generate(), makePrimary = true)
        box.broken = false
        assertEquals(first, ring().find(first.id))
    }

    @Test
    fun clearingForgetsEverything() {
        val key = ring().primaryOrCreate()
        ring().clear()
        assertFalse(file.exists())
        assertNull(ring().find(key.id))
    }
}
