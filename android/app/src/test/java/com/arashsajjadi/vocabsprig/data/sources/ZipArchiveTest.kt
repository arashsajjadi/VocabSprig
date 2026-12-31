package com.arashsajjadi.vocabsprig.data.sources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ZipArchiveTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val text = "The bean vine climbs the trellis. ".repeat(200)

    private fun zip(vararg entries: Pair<String, String>, method: Int = ZipEntry.DEFLATED): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, content) in entries) {
                val bytes = content.toByteArray()
                val entry = ZipEntry(name)
                entry.method = method
                if (method == ZipEntry.STORED) {
                    entry.size = bytes.size.toLong()
                    entry.crc = CRC32().apply { update(bytes) }.value
                }
                zip.putNextEntry(entry)
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun file(bytes: ByteArray): File = folder.newFile().apply { writeBytes(bytes) }

    private fun refused(bytes: ByteArray, expected: PackError, maxMembers: Int = 10) {
        val rejected = assertThrows(PackRejected::class.java) {
            ZipArchive.open(file(bytes), maxMembers).use { zip ->
                zip.members.forEach { member -> zip.open(member).use { it.readBytes() } }
            }
        }
        assertEquals(expected, rejected.error)
    }

    /** Offset of the central directory header of the first member. */
    private fun central(bytes: ByteArray): Int =
        (0 until bytes.size - 4).first { bytes[it] == 'P'.code.toByte() && bytes[it + 1] == 'K'.code.toByte() && bytes[it + 2] == 1.toByte() && bytes[it + 3] == 2.toByte() }

    private fun patch(bytes: ByteArray, at: Int, value: Int, width: Int = 2): ByteArray {
        val copy = bytes.copyOf()
        val buffer = ByteBuffer.wrap(copy).order(ByteOrder.LITTLE_ENDIAN)
        if (width == 2) buffer.putShort(at, value.toShort()) else buffer.putInt(at, value)
        return copy
    }

    @Test
    fun readsStoredAndDeflatedMembers() {
        for (method in listOf(ZipEntry.STORED, ZipEntry.DEFLATED)) {
            val bytes = zip("a.txt" to text, "b/c.txt" to "", method = method)
            ZipArchive.open(file(bytes), 10).use { archive ->
                assertEquals(listOf("a.txt", "b/c.txt"), archive.members.map { it.name })
                assertEquals(text, archive.members[0].let { m -> archive.open(m).use { String(it.readBytes()) } })
                assertEquals("", archive.open(archive.members[1]).use { String(it.readBytes()) })
            }
        }
    }

    @Test
    fun refusesFilesThatAreNotCompleteZips() {
        val good = zip("a.txt" to text)
        refused("plain text".repeat(5).toByteArray(), PackError.NOT_A_PACKAGE)
        refused(good.copyOf(good.size - 5), PackError.CORRUPT_ARCHIVE)
        refused(good + byteArrayOf(1, 2, 3), PackError.CORRUPT_ARCHIVE)
    }

    @Test
    fun refusesHeadersThatDisagreeAndHiddenFeatures() {
        val stored = zip("a.txt" to text, method = ZipEntry.STORED)
        val c = central(stored)
        // The central name says b.txt while the local header still says a.txt.
        refused(patch(stored, c + 46, 'b'.code or ('.'.code shl 8)), PackError.CORRUPT_ARCHIVE)
        refused(patch(stored, c + 8, 1), PackError.UNSUPPORTED_ARCHIVE)
        refused(patch(stored, c + 10, 14), PackError.UNSUPPORTED_ARCHIVE)
        refused(patch(stored, c + 16, 0, width = 4), PackError.CORRUPT_ARCHIVE)
    }

    @Test
    fun detectsDamagedContentAndUndeclaredExpansion() {
        val deflated = zip("a.txt" to text)
        val c = central(deflated)
        // Claim a smaller size in both headers: the data then expands past it.
        val shrunk = patch(patch(deflated, c + 24, 10, width = 4), 22, 10, width = 4)
        refused(shrunk, PackError.CORRUPT_ARCHIVE)
        val damaged = deflated.copyOf().apply { this[40] = (this[40] + 1).toByte() }
        refused(damaged, PackError.CORRUPT_ARCHIVE)
    }

    @Test
    fun boundsTheMemberCount() {
        val many = zip(*Array(11) { "m$it.txt" to "x" })
        refused(many, PackError.TOO_MANY_MEMBERS, maxMembers = 10)
    }
}
