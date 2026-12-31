package com.arashsajjadi.vocabsprig.tutor

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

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
    fun alteredOrUnknownFilesAreNeverKept() {
        val store = store()
        val altered = bytes.copyOf().also { it[0] = 'N'.code.toByte() }
        assertEquals(InstallResult.UnknownFile, install(store, altered))
        // Refused by size before copying, and by content when the size is not known.
        assertEquals(InstallResult.UnknownFile, install(store, bytes + 1, size = bytes.size + 1L))
        assertEquals(InstallResult.UnknownFile, install(store, bytes + 1, size = null))
        assertEquals(InstallResult.UnknownFile, install(store, bytes.copyOf(5), size = null))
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
}
