package com.arashsajjadi.vocabsprig.data.sources

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Packages the publisher has released, bundled with the app. A checksum only detects damage, so a package
 * counts as official solely when its manifest matches this list; everything else stays personal.
 */
class TrustList(private val packs: List<Trusted>) {

    @Serializable
    data class Trusted(
        @SerialName("package_id") val packageId: String,
        val revision: String,
        @SerialName("manifest_sha256") val manifestSha256: String,
    )

    @Serializable
    private data class Document(val schema: Int, val packs: List<Trusted>)

    fun isOfficial(packageId: String, revision: String, manifestSha256: String): Boolean =
        packs.any { it.packageId == packageId && it.revision == revision && it.manifestSha256 == manifestSha256 }

    companion object {
        const val ASSET = "trust/official_packs.json"
        val EMPTY = TrustList(emptyList())

        fun parse(text: String): TrustList = TrustList(Json.decodeFromString(Document.serializer(), text).packs)
    }
}
