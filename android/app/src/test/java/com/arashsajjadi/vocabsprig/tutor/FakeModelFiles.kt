package com.arashsajjadi.vocabsprig.tutor

import java.security.MessageDigest

/** A small file standing in for a model, accepted by a catalogue made for it. */
internal object FakeModelFiles {
    val bytes = "not a real model".encodeToByteArray()
    private val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    val catalog = catalog()
    val checkingTwice = catalog(""","secondLook":true""")
    val highEnd = catalog(""","highEnd":true""")

    private fun catalog(extra: String = "") = ModelCatalog(
        """{"version":1,"runtime":"fake 1","models":[{"id":"fake","name":"Fake model","role":"default",""" +
            """"fileName":"fake.litertlm","bytes":${bytes.size},"sha256":"$sha","revision":"0000000000",""" +
            """"licence":"Apache-2.0","source":"nowhere","minimumRamMb":1$extra}]}""",
    )
}
