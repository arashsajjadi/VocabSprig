package com.arashsajjadi.vocabsprig.sync.format

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class TransferArchiveTest {
    private val manifest = Manifest(
        format = TransferKind.SYNC.format, formatVersion = 1, exportId = "e1", createdAt = 5, appVersion = "t",
        contentVersion = "c", eventSchema = 1, databaseSchema = 1, learnerIds = listOf("l"), studyZone = "UTC",
        originId = "o", alias = "Phone", received = mapOf("o" to listOf(listOf(1L, 3L))),
    )

    private fun archive(build: ArchiveWriter.() -> Unit): ByteArray {
        val out = ByteArrayOutputStream()
        ArchiveWriter(out).apply(build).finish(manifest)
        return out.toByteArray()
    }

    private fun zip(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun read(bytes: ByteArray, limits: ArchiveLimits = ArchiveLimits()): Pair<Manifest, List<Pair<String, String>>> {
        val lines = mutableListOf<Pair<String, String>>()
        val result = ArchiveReader.read(ByteArrayInputStream(bytes), SectionNames.SYNC, limits, onLine = { s, l -> lines += s to l })
        return result to lines
    }

    private fun manifestJson(vararg sections: Section) =
        Manifest.json.encodeToString(Manifest.serializer(), manifest.copy(sections = sections.toList()))

    @Test
    fun sectionsAndTheirDigestsRoundTrip() {
        val bytes = archive {
            lines(SectionNames.EVENTS, listOf("{\"a\":1}", "{\"a\":\"é\"}"))
            lines(SectionNames.GOALS, emptyList())
        }
        val (result, lines) = read(bytes)
        assertEquals(listOf(SectionNames.EVENTS to "{\"a\":1}", SectionNames.EVENTS to "{\"a\":\"é\"}"), lines)
        assertEquals(listOf(2, 0), result.sections.map { it.records })
        assertEquals(19L, result.sections.first().bytes)
        assertEquals(manifest.received, result.received)
    }

    @Test
    fun aWrongDigestLengthOrCountIsRefused() {
        val good = archive { lines(SectionNames.EVENTS, listOf("one", "two")) }
        val section = read(good).first.sections.single()
        val changes = listOf(
            section.copy(sha256 = "0".repeat(64)),
            section.copy(bytes = section.bytes + 1),
            section.copy(records = 1),
            section.copy(name = SectionNames.GOALS),
        )
        for (wrong in changes) {
            val bytes = zip(SectionNames.EVENTS to "one\ntwo\n", SectionNames.MANIFEST to manifestJson(wrong))
            assertThrows("$wrong", TransferException.Damaged::class.java) { read(bytes) }
        }
        read(zip(SectionNames.EVENTS to "one\ntwo\n", SectionNames.MANIFEST to manifestJson(section)))
    }

    @Test
    fun missingUnexpectedOrEscapingEntriesAreRefused() {
        val cases = listOf(
            zip(SectionNames.EVENTS to "x\n"), // no manifest
            zip("../../databases/learner.db" to "x\n", SectionNames.MANIFEST to manifestJson()),
            zip(SectionNames.DATABASE to "x", SectionNames.MANIFEST to manifestJson()), // backup entry in a sync file
            zip("other.jsonl" to "x\n", SectionNames.MANIFEST to manifestJson()),
            zip(SectionNames.MANIFEST to manifestJson(), SectionNames.EVENTS to "x\n"), // data after the manifest
            zip(SectionNames.MANIFEST to "not json"),
            "not a zip at all".toByteArray(),
        )
        for ((index, bytes) in cases.withIndex()) {
            assertThrows("case $index", TransferException.Damaged::class.java) { read(bytes) }
        }
    }

    @Test
    fun aCutArchiveIsRefused() {
        val bytes = archive { lines(SectionNames.EVENTS, (1..500).map { "record $it" }) }
        for (length in listOf(10, 100, bytes.size / 2, bytes.size - 200)) {
            assertThrows("cut at $length", TransferException.Damaged::class.java) { read(bytes.copyOf(length)) }
        }
        assertThrows(TransferException.Damaged::class.java) {
            read(zip(SectionNames.EVENTS to "no newline at the end", SectionNames.MANIFEST to manifestJson()))
        }
    }

    @Test
    fun sizeAndCountLimitsHoldWhateverTheFileClaims() {
        val bytes = archive { lines(SectionNames.EVENTS, listOf("a".repeat(5_000))) }
        assertThrows(TransferException.TooLarge::class.java) { read(bytes, ArchiveLimits(maxSectionBytes = 1_000)) }
        assertThrows(TransferException.TooLarge::class.java) { read(bytes, ArchiveLimits(maxLineBytes = 100)) }
        assertThrows(TransferException.TooLarge::class.java) { read(bytes, ArchiveLimits(maxTotalBytes = 2_000)) }
        val many = archive { lines(SectionNames.EVENTS, (1..10).map { "r" }) }
        assertThrows(TransferException.TooLarge::class.java) { read(many, ArchiveLimits(maxRecords = 5)) }
        // A small compressed file that expands enormously is stopped while it expands.
        val bomb = archive { binary(SectionNames.EVENTS, zeros(20L * 1024 * 1024)) }
        assert(bomb.size < 100_000)
        assertThrows(TransferException.TooLarge::class.java) { read(bomb, ArchiveLimits(maxSectionBytes = 1L shl 20)) }
    }

    private fun zeros(count: Long): InputStream = object : InputStream() {
        private var left = count
        override fun read(): Int = if (left-- > 0) 0 else -1
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left <= 0) return -1
            val n = minOf(len.toLong(), left).toInt()
            b.fill(0, off, off + n)
            left -= n
            return n
        }
    }
}
