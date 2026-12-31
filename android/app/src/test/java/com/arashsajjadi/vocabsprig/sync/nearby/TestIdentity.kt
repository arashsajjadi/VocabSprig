package com.arashsajjadi.vocabsprig.sync.nearby

import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Date
import javax.security.auth.x500.X500Principal

/** The same kind of identity the keystore makes on a device: a P-256 key with a self-signed certificate. */
fun testIdentity(): PeerIdentity {
    val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    val name = X500Principal("CN=VocabSprig device")
    val builder = JcaX509v3CertificateBuilder(
        name, BigInteger.ONE, Date(0), Date(4_102_444_800_000), name, pair.public,
    )
    val holder = builder.build(JcaContentSignerBuilder("SHA256withECDSA").build(pair.private))
    return PeerIdentity(pair.private, JcaX509CertificateConverter().getCertificate(holder))
}
