package com.arashsajjadi.vocabsprig.tutor

import java.security.MessageDigest

/** A small file standing in for a model, accepted by a catalogue made for it. */
internal object FakeModelFiles {
    val bytes = "not a real model".encodeToByteArray()
    private val sha by lazy { digest(bytes) }

    val catalog by lazy { catalog() }
    val checkingTwice by lazy { catalog(""","secondLook":true""") }
    val highEnd by lazy { catalog(""","highEnd":true""") }

    /** The three choices, as the app offers them, with fake files. */
    val tierBytes = listOf("light model", "balanced model", "high accuracy model").map { it.encodeToByteArray() }
    val tiers by lazy {
        ModelCatalog(
            """{"version":1,"runtime":"fake 1","models":[""" + listOf(
                entry("high", "High", tierBytes[2], digest(tierBytes[2]), ""","highEnd":true""", role = "primary"),
                entry("balanced", "Balanced", tierBytes[1], digest(tierBytes[1]), role = "compatibility"),
                entry("light", "Light", tierBytes[0], digest(tierBytes[0]), role = "smaller"),
            ).joinToString(",") + "]}",
        )
    }

    /** The fake model and a second file, so that one can replace the other. */
    fun withSecond(second: ByteArray, extra: String = "") = ModelCatalog(
        """{"version":1,"runtime":"fake 1","models":[${entry("fake", "Fake model", bytes, sha)},""" +
            """${entry("second", "Second model", second, digest(second), extra)}]}""",
    )

    private fun catalog(extra: String = "") =
        ModelCatalog("""{"version":1,"runtime":"fake 1","models":[${entry("fake", "Fake model", bytes, sha, extra)}]}""")

    private fun entry(id: String, name: String, data: ByteArray, sha: String, extra: String = "", role: String = "default") =
        """{"id":"$id","name":"$name","role":"$role","fileName":"$id.litertlm","bytes":${data.size},"sha256":"$sha",""" +
            """"revision":"0000000000","licence":"Apache-2.0","source":"https://example.org/$id","minimumRamMb":1$extra}"""

    private fun digest(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
}
