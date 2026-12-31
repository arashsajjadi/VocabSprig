package com.arashsajjadi.vocabsprig.sync.nearby

import android.annotation.SuppressLint
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.math.BigInteger
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509ExtendedTrustManager
import javax.security.auth.x500.X500Principal

/** This installation's long-term key and self-signed certificate. Other devices remember its fingerprint. */
class PeerIdentity(val privateKey: PrivateKey, val certificate: X509Certificate) {
    val fingerprint: String = fingerprintOf(certificate)

    /** A TLS context that presents this identity and accepts any well-formed one, to be checked by fingerprint. */
    fun sslContext(protocol: String = "TLS"): SSLContext = SSLContext.getInstance(protocol).apply {
        init(arrayOf(OneKeyManager(this@PeerIdentity)), arrayOf(SelfSignedTrust), null)
    }

    companion object {
        private const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "vocabsprig.peer"

        /** The private key is generated inside the Android keystore and never leaves it. */
        fun fromKeystore(alias: String = ALIAS): PeerIdentity {
            val keystore = KeyStore.getInstance(PROVIDER).apply { load(null) }
            if (!keystore.containsAlias(alias)) {
                KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, PROVIDER).run {
                    initialize(
                        KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                            // TLS hashes the transcript itself, so the key must also sign bare digests.
                            .setDigests(
                                KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256,
                                KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512,
                            )
                            .setCertificateSubject(X500Principal("CN=VocabSprig device"))
                            .build(),
                    )
                    generateKeyPair()
                }
            }
            return PeerIdentity(
                keystore.getKey(alias, null) as PrivateKey,
                keystore.getCertificate(alias) as X509Certificate,
            )
        }

        fun destroy(alias: String = ALIAS) {
            KeyStore.getInstance(PROVIDER).apply { load(null) }.deleteEntry(alias)
        }

        fun fingerprintOf(certificate: X509Certificate): String =
            MessageDigest.getInstance("SHA-256").digest(certificate.encoded).joinToString("") { "%02x".format(it) }

        /**
         * Twenty digits of a fingerprint for people to compare. Each device's number is shown separately, so
         * forging a match means finding a second key with the same 66 bits.
         */
        fun digits(fingerprint: String): String {
            val number = BigInteger(fingerprint.take(32), 16).mod(BigInteger.TEN.pow(20))
            return number.toString().padStart(20, '0').chunked(4).joinToString(" ")
        }
    }
}

private class OneKeyManager(private val identity: PeerIdentity) : X509ExtendedKeyManager() {
    private val alias = "device"

    override fun chooseEngineClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, engine: SSLEngine?) =
        alias

    override fun chooseEngineServerAlias(keyType: String?, issuers: Array<out Principal>?, engine: SSLEngine?) =
        alias.takeIf { keyType == null || keyType.startsWith("EC") }

    override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = alias
    override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?) = alias
    override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(alias)
    override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(alias)
    override fun getCertificateChain(alias: String?) = arrayOf(identity.certificate)
    override fun getPrivateKey(alias: String?) = identity.privateKey
}

/**
 * Accepts exactly one kind of certificate: a single EC certificate signed with its own key. Who it belongs to
 * is decided afterwards by its fingerprint, which the learner confirms for a new device; only a greeting with
 * the device name and counts is exchanged before that, never learning records.
 */
@SuppressLint("CustomX509TrustManager") // Pinned by fingerprint in PeerSession, not by a certificate authority.
private object SelfSignedTrust : X509ExtendedTrustManager() {
    private fun requireSelfSigned(chain: Array<out X509Certificate>?) {
        val certificate = chain?.singleOrNull() ?: throw CertificateException("Expected one device certificate")
        if (certificate.publicKey !is ECPublicKey) throw CertificateException("Expected an EC device key")
        runCatching { certificate.verify(certificate.publicKey) }
            .getOrElse { throw CertificateException("The device certificate is not self-signed", it) }
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = requireSelfSigned(chain)
    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = requireSelfSigned(chain)

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) =
        requireSelfSigned(chain)

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) =
        requireSelfSigned(chain)

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) =
        requireSelfSigned(chain)

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) =
        requireSelfSigned(chain)

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}
