package com.arashsajjadi.vocabsprig.sync.format

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * The portable secret that opens sync and backup files: 128 random bits. People copy it between devices, so
 * it is written in Crockford base32 (no I, L, O or U) with two check characters that catch typing mistakes.
 */
class RecoveryKey private constructor(private val secret: ByteArray) {
    /** Names the key in a file header without revealing it, so the right one can be chosen or asked for. */
    val id: String = idOf(secret)

    fun bytes(): ByteArray = secret.copyOf()

    /** The code shown to the learner, in groups of four. */
    fun code(): String = (encode(secret) + checkSymbols(secret)).chunked(GROUP).joinToString("-")

    override fun equals(other: Any?): Boolean = other is RecoveryKey && MessageDigest.isEqual(secret, other.secret)

    override fun hashCode(): Int = id.hashCode()

    /** Never prints the secret. */
    override fun toString(): String = "RecoveryKey($id)"

    companion object {
        const val SIZE = 16
        private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
        private const val GROUP = 4
        private const val DATA_SYMBOLS = 26 // 128 bits, five per symbol, rounded up.
        private const val CHECK_SYMBOLS = 2
        private const val ID_LABEL = "vocabsprig.recovery-key.id"

        fun generate(random: SecureRandom = SecureRandom()): RecoveryKey =
            RecoveryKey(ByteArray(SIZE).also(random::nextBytes))

        fun fromBytes(bytes: ByteArray): RecoveryKey {
            require(bytes.size == SIZE) { "A recovery key has $SIZE bytes" }
            return RecoveryKey(bytes.copyOf())
        }

        /** Reads a typed code: case, spaces and dashes don't matter, and O, I and L are read as 0, 1 and 1. */
        fun parse(text: String): RecoveryKey? {
            val symbols = buildString {
                for (raw in text.uppercase()) {
                    if (raw == '-' || raw.isWhitespace()) continue
                    append(if (raw == 'O') '0' else if (raw == 'I' || raw == 'L') '1' else raw)
                }
            }
            if (symbols.length != DATA_SYMBOLS + CHECK_SYMBOLS) return null
            val values = symbols.take(DATA_SYMBOLS).map { ALPHABET.indexOf(it) }
            if (values.any { it < 0 }) return null
            val secret = decode(values) ?: return null
            if (symbols.takeLast(CHECK_SYMBOLS) != checkSymbols(secret)) return null
            return RecoveryKey(secret)
        }

        private fun idOf(secret: ByteArray): String {
            val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(secret, "HmacSHA256")) }
            return mac.doFinal(ID_LABEL.toByteArray()).copyOf(4).joinToString("") { "%02x".format(it) }
        }

        private fun encode(bytes: ByteArray): String = buildString {
            var buffer = 0
            var bits = 0
            for (byte in bytes) {
                buffer = (buffer shl 8) or (byte.toInt() and 0xff)
                bits += 8
                while (bits >= 5) {
                    append(ALPHABET[(buffer shr (bits - 5)) and 31])
                    bits -= 5
                }
                buffer = buffer and ((1 shl bits) - 1)
            }
            if (bits > 0) append(ALPHABET[(buffer shl (5 - bits)) and 31])
        }

        /** Null when the unused padding bits are not zero, which only a typing mistake can cause. */
        private fun decode(values: List<Int>): ByteArray? {
            val bytes = ByteArray(SIZE)
            var buffer = 0
            var bits = 0
            var written = 0
            for (value in values) {
                buffer = (buffer shl 5) or value
                bits += 5
                if (bits >= 8) {
                    bytes[written++] = (buffer shr (bits - 8)).toByte()
                    bits -= 8
                }
                buffer = buffer and ((1 shl bits) - 1)
            }
            return bytes.takeIf { written == SIZE && buffer == 0 }
        }

        private fun checkSymbols(secret: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(secret)
            val value = ((digest[0].toInt() and 0xff) shl 8) or (digest[1].toInt() and 0xff)
            return "${ALPHABET[(value shr 11) and 31]}${ALPHABET[(value shr 6) and 31]}"
        }
    }
}
