package com.arashsajjadi.vocabsprig.sync.format

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.random.Random

class TransferCryptoTest {
    private val key = RecoveryKey.fromBytes(ByteArray(RecoveryKey.SIZE) { it.toByte() })
    private val header = TransferHeader(TransferKind.SYNC, key.id).bytes()

    private fun encrypt(plain: ByteArray, with: RecoveryKey = key, aad: ByteArray = header): ByteArray {
        val out = ByteArrayOutputStream()
        TransferCrypto.encrypt(out, with, aad).use { it.write(plain) }
        return out.toByteArray()
    }

    private fun decrypt(cipher: ByteArray, with: RecoveryKey = key, aad: ByteArray = header): ByteArray =
        TransferCrypto.decrypt(ByteArrayInputStream(cipher), with, aad).use { it.readBytes() }

    @Test
    fun theKeyCodeSurvivesBeingTypedAndCatchesMistakes() {
        val generated = RecoveryKey.generate()
        val code = generated.code()
        assertEquals(7, code.split('-').size)
        assertEquals(generated, RecoveryKey.parse(code))
        assertEquals(generated, RecoveryKey.parse(code.lowercase().replace("-", "  ")))
        // Look-alike letters are read as the digits they resemble.
        assertEquals(generated, RecoveryKey.parse(code.replace('0', 'O').replace('1', 'l')))
        assertEquals(generated.id, RecoveryKey.parse(code)!!.id)

        val index = code.indexOfFirst { it != '-' }
        val wrong = code.substring(0, index) + (if (code[index] == '7') '8' else '7') + code.substring(index + 1)
        assertNull("one changed character is rejected", RecoveryKey.parse(wrong))
        assertNull(RecoveryKey.parse(code.dropLast(1)))
        assertNull(RecoveryKey.parse(code + "A"))
        assertNull(RecoveryKey.parse("this is not a key"))
        assertNotNull(RecoveryKey.parse("  $code  "))
        assertNotEquals(generated.id, RecoveryKey.generate().id)
        assert(!generated.toString().contains(code.take(4)))
    }

    @Test
    fun aRoundTripRestoresTheBytesAndHidesThem() {
        val plain = Random(1).nextBytes(20_000)
        val cipher = encrypt(plain)
        assertArrayEquals(plain, decrypt(cipher))
        assert(!String(cipher, Charsets.ISO_8859_1).contains(String(plain.copyOf(64), Charsets.ISO_8859_1)))
        // Every file gets fresh key material, so the same content never encrypts the same way twice.
        assert(!cipher.contentEquals(encrypt(plain)))
    }

    @Test
    fun aDifferentKeyCannotReadTheFile() {
        val cipher = encrypt("private history".toByteArray())
        assertThrows(IOException::class.java) { decrypt(cipher, with = RecoveryKey.generate()) }
    }

    @Test
    fun aTruncatedFileIsRefusedEvenOnASegmentBoundary() {
        val plain = Random(2).nextBytes(20_000)
        val cipher = encrypt(plain)
        // Streaming AEAD header plus whole 4 KiB segments: the reader must still notice the missing end.
        for (length in listOf(0, 1, 24, 4096, 8192, cipher.size - 1, cipher.size - 17)) {
            assertThrows("cut at $length", IOException::class.java) { decrypt(cipher.copyOf(length)) }
        }
    }

    @Test
    fun aChangedByteOrHeaderIsRefused() {
        val cipher = encrypt(Random(3).nextBytes(10_000))
        for (position in listOf(3, 100, 5_000, cipher.size - 1)) {
            val tampered = cipher.clone().also { it[position] = (it[position] + 1).toByte() }
            assertThrows("byte $position", IOException::class.java) { decrypt(tampered) }
        }
        val otherHeader = TransferHeader(TransferKind.BACKUP, key.id).bytes()
        assertThrows(IOException::class.java) { decrypt(cipher, aad = otherHeader) }
    }

    @Test
    fun theHeaderNamesTheFormatAndKeyAndRefusesAnythingElse() {
        val (parsed, raw) = TransferHeader.read(ByteArrayInputStream(header + byteArrayOf(9, 9)))
        assertEquals(TransferKind.SYNC, parsed.kind)
        assertEquals(key.id, parsed.keyId)
        assertArrayEquals(header, raw)

        fun refused(text: String) = TransferHeader.read(ByteArrayInputStream(text.toByteArray()))
        assertThrows(TransferException.NotATransferFile::class.java) { refused("PK\u0003\u0004 a zip file\n") }
        assertThrows(TransferException.NotATransferFile::class.java) { refused("x".repeat(500)) }
        assertThrows(TransferException.NotATransferFile::class.java) {
            refused("{\"format\":\"vocabsprig.lexpack\",\"key\":\"00000000\",\"version\":1}\n")
        }
        assertThrows(TransferException.NewerVersion::class.java) {
            refused("{\"format\":\"vocabsprig.lexsync\",\"key\":\"00000000\",\"version\":2}\n")
        }
    }
}
