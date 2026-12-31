package com.arashsajjadi.vocabsprig.sync.format

import com.google.crypto.tink.InsecureSecretKeyAccess
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.StreamingAead
import com.google.crypto.tink.streamingaead.AesGcmHkdfStreamingKey
import com.google.crypto.tink.streamingaead.AesGcmHkdfStreamingParameters
import com.google.crypto.tink.streamingaead.StreamingAeadConfig
import com.google.crypto.tink.util.SecretBytes
import java.io.InputStream
import java.io.OutputStream

/**
 * Authenticated streaming encryption from Tink (AES-128-GCM with HKDF-SHA-256 in 4 KiB segments). The
 * recovery key is imported as Tink key material, so Tink derives a fresh key for every file and rejects
 * changed, reordered or missing segments. A reader must consume the whole stream before trusting it.
 */
object TransferCrypto {
    private val parameters: AesGcmHkdfStreamingParameters by lazy {
        StreamingAeadConfig.register()
        AesGcmHkdfStreamingParameters.builder()
            .setKeySizeBytes(RecoveryKey.SIZE)
            .setDerivedAesGcmKeySizeBytes(16)
            .setCiphertextSegmentSizeBytes(4096)
            .setHkdfHashType(AesGcmHkdfStreamingParameters.HashType.SHA256)
            .build()
    }

    fun encrypt(output: OutputStream, key: RecoveryKey, header: ByteArray): OutputStream =
        primitive(key).newEncryptingStream(output, header)

    fun decrypt(input: InputStream, key: RecoveryKey, header: ByteArray): InputStream =
        primitive(key).newDecryptingStream(input, header)

    private fun primitive(key: RecoveryKey): StreamingAead {
        val material = SecretBytes.copyFrom(key.bytes(), InsecureSecretKeyAccess.get())
        val handle = KeysetHandle.newBuilder()
            .addEntry(
                KeysetHandle.importKey(AesGcmHkdfStreamingKey.create(parameters, material))
                    .withFixedId(1)
                    .makePrimary(),
            )
            .build()
        return handle.getPrimitive(RegistryConfiguration.get(), StreamingAead::class.java)
    }
}
