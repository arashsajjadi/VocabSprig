package com.arashsajjadi.vocabsprig.tutor

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest

class ModelStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val catalog = FakeModelFiles.catalog
    private val bytes = FakeModelFiles.bytes
    private fun store(free: Long = Long.MAX_VALUE / 2) = ModelStore(File(folder.root, "models"), catalog) { free }

    private fun install(store: ModelStore, data: ByteArray, size: Long? = data.size.toLong()) =
        runBlocking { store.install(ByteArrayInputStream(data), size) }

    private fun leftovers() = File(folder.root, "models").list().orEmpty().toList()

    @Test
    fun anExactFileIsInstalledUnderItsDigest() {
        val store = store()
        val result = install(store, bytes)
        assertTrue("$result", result is InstallResult.Installed)
        assertEquals(listOf("fake"), store.installed().map { it.spec.id })
        assertEquals(listOf("${catalog.models.single().sha256}.litertlm"), leftovers())
        store.remove(catalog.models.single())
        assertTrue(store.installed().isEmpty())
    }

    @Test
    fun anInstalledModelStaysUntilItIsReplaced() {
        val other = "another fake model".encodeToByteArray()
        val sha = MessageDigest.getInstance("SHA-256").digest(other).joinToString("") { "%02x".format(it) }
        fun entry(id: String, length: Int, digest: String) = """{"id":"$id","name":"$id","role":"default",""" +
            """"fileName":"$id.litertlm","bytes":$length,"sha256":"$digest","revision":"0000000000",""" +
            """"licence":"Apache-2.0","source":"nowhere","minimumRamMb":1}"""
        val first = catalog.models.single()
        val two = ModelCatalog(
            """{"version":1,"runtime":"fake 1","models":[${entry("fake", bytes.size, first.sha256)},${entry("second", other.size, sha)}]}""",
        )
        val store = ModelStore(File(folder.root, "models"), two) { Long.MAX_VALUE / 2 }
        install(store, bytes)
        install(store, other)
        assertEquals(listOf("fake", "second"), store.installed().map { it.spec.id })
        store.keepOnly(two.models[1])
        assertEquals(listOf("second"), store.installed().map { it.spec.id })
        assertEquals(listOf("$sha.litertlm"), leftovers())
    }

    @Test
    fun theMostAccurateModelSuggestedForThisMemoryIsRecommended() {
        fun entry(id: String, size: Int, ram: Int) = """{"id":"$id","name":"$id","role":"default",""" +
            """"fileName":"$id.litertlm","bytes":$size,"sha256":"${id.padEnd(64, '0')}","revision":"0000000000",""" +
            """"licence":"Apache-2.0","source":"nowhere","minimumRamMb":$ram}"""
        val two = ModelCatalog(
            """{"version":1,"runtime":"fake 1","models":[${entry("large", 20, 7500)},${entry("small", 10, 5500)}]}""",
        )
        val store = ModelStore(File(folder.root, "models"), two) { Long.MAX_VALUE / 2 }
        assertEquals("large", store.recommended(12_000).id)
        assertEquals("small", store.recommended(6_000).id)
        assertEquals("small", store.recommended(3_000).id)
        assertEquals("large", store.recommended(0).id) // Unknown memory.
        // Room to download and add only the smaller one.
        assertEquals("small", ModelStore(File(folder.root, "tight"), two) { 25 }.recommended(12_000).id)
    }

    @Test
    fun removingAModelDeletesWhatTheRuntimeBuiltFromIt() {
        val cache = folder.newFolder("cache")
        val store = ModelStore(File(folder.root, "models"), catalog, cache) { Long.MAX_VALUE / 2 }
        assertTrue(install(store, bytes) is InstallResult.Installed)
        val spec = catalog.models.single()
        val built = File(cache, "${spec.sha256}.litertlm_1_2.xnnpack_cache").apply { writeText("weights") }
        val other = File(cache, "another.litertlm_1_2.xnnpack_cache").apply { writeText("weights") }
        store.remove(spec)
        assertFalse(built.exists())
        assertTrue(other.exists())
    }

    @Test
    fun alteredOrUnknownFilesAreNeverKept() {
        val store = store()
        val altered = bytes.copyOf().also { it[0] = 'N'.code.toByte() }
        assertEquals(InstallResult.UnknownFile, install(store, altered))
        // Refused by size before copying, and by content when the size is not known.
        assertEquals(InstallResult.UnknownFile, install(store, bytes + 1, size = bytes.size + 1L))
        assertEquals(InstallResult.UnknownFile, install(store, bytes + 1, size = null))
        assertEquals(InstallResult.UnknownFile, install(store, bytes.copyOf(5), size = null))
        // A download that stopped part-way.
        assertEquals(InstallResult.UnknownFile, install(store, bytes.copyOf(5), size = 5L))
        assertTrue(store.installed().isEmpty())
        assertTrue(leftovers().isEmpty())
    }

    @Test
    fun aFullPhoneIsReportedWithoutCopying() {
        val store = store(free = 10)
        val result = install(store, bytes)
        assertTrue("$result", result is InstallResult.NotEnoughSpace)
        assertTrue(store.installed().isEmpty())
    }

    @Test
    fun aCopyLeftByAClosedAppIsRemoved() {
        val directory = File(folder.root, "models").apply { mkdirs() }
        File(directory, "incoming.part").writeText("half a model")
        store()
        assertTrue(leftovers().isEmpty())
    }

    @Test
    fun aHighEndModelIsRefusedOnAPhoneWithoutItsMemoryAndTheInstalledOneStays() {
        val big = "a large fake model".encodeToByteArray()
        val sha = MessageDigest.getInstance("SHA-256").digest(big).joinToString("") { "%02x".format(it) }
        val small = catalog.models.single()
        fun entry(id: String, length: Int, digest: String, ram: Int, highEnd: Boolean) =
            """{"id":"$id","name":"$id","role":"default","fileName":"$id.litertlm","bytes":$length,""" +
                """"sha256":"$digest","revision":"0000000000","licence":"Apache-2.0","source":"nowhere",""" +
                """"minimumRamMb":$ram,"highEnd":$highEnd}"""
        val two = ModelCatalog(
            """{"version":1,"runtime":"fake 1","models":[""" +
                """${entry("big", big.size, sha, 14500, true)},${entry("fake", bytes.size, small.sha256, 1, false)}]}""",
        )
        var memory = 8_000L
        val store = ModelStore(File(folder.root, "models"), two, totalMemoryMb = { memory }) { Long.MAX_VALUE / 2 }
        install(store, bytes)

        assertEquals("big", (install(store, big) as InstallResult.TooLittleMemory).model.id)
        assertEquals("big", (install(store, big, size = null) as InstallResult.TooLittleMemory).model.id)
        assertEquals(listOf("fake"), store.installed().map { it.spec.id })
        assertEquals(listOf("${small.sha256}.litertlm"), leftovers())
        assertEquals("fake", store.recommended(memory).id)
        assertEquals(16, two.models.first().minimumGb)

        memory = 15_200L
        assertTrue(install(store, big) is InstallResult.Installed)
        // Offered, but not suggested until it has run on physical phones.
        assertEquals("fake", store.recommended(memory).id)
        assertEquals(setOf("$sha.litertlm", "${small.sha256}.litertlm"), leftovers().toSet())
    }
}
