package com.arashsajjadi.vocabsprig.sync.format

import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Upper bounds for a file from outside, checked while it is being read. */
data class ArchiveLimits(
    val maxSectionBytes: Long = 256L * 1024 * 1024,
    val maxTotalBytes: Long = 384L * 1024 * 1024,
    val maxLineBytes: Int = 1 shl 20,
    val maxRecords: Int = 2_000_000,
    val maxManifestBytes: Long = 4L * 1024 * 1024,
)

/** Writes a ZIP of JSON-lines sections, then the manifest that records each section's length and digest. */
class ArchiveWriter(output: OutputStream) {
    private val zip = ZipOutputStream(output)
    private val sections = mutableListOf<Section>()

    fun lines(name: String, lines: Iterable<String>) = entry(name) { sink ->
        var records = 0
        for (line in lines) {
            require('\n' !in line) { "A record must fit on one line" }
            sink.write(line.toByteArray(Charsets.UTF_8))
            sink.write('\n'.code)
            records++
        }
        records
    }

    fun binary(name: String, input: InputStream) = entry(name) { sink ->
        input.copyTo(sink)
        1
    }

    /** Ends the archive without closing [OutputStream]; the caller closes the encrypting stream. */
    fun finish(manifest: Manifest) {
        zip.putNextEntry(ZipEntry(SectionNames.MANIFEST))
        zip.write(Manifest.json.encodeToString(Manifest.serializer(), manifest.copy(sections = sections)).toByteArray())
        zip.closeEntry()
        zip.finish()
        zip.flush()
    }

    private fun entry(name: String, write: (OutputStream) -> Int) {
        zip.putNextEntry(ZipEntry(name))
        val digest = MessageDigest.getInstance("SHA-256")
        var bytes = 0L
        val sink = object : FilterOutputStream(zip) {
            override fun write(b: Int) {
                out.write(b)
                digest.update(b.toByte())
                bytes++
            }

            override fun write(b: ByteArray, off: Int, len: Int) {
                out.write(b, off, len)
                digest.update(b, off, len)
                bytes += len
            }
        }
        val records = write(sink)
        sink.flush()
        zip.closeEntry()
        sections += Section(name, records, bytes, digest.digest().toHex())
    }
}

/**
 * Reads an archive as a stream, never trusting names or sizes. Sections are handed to the caller as they are
 * read and must be treated as unverified until [read] returns: only then have every digest and the
 * encryption's final segment been checked.
 */
object ArchiveReader {
    fun read(
        input: InputStream,
        allowed: Set<String>,
        limits: ArchiveLimits = ArchiveLimits(),
        onLine: (section: String, line: String) -> Unit = { _, _ -> },
        onBinary: (section: String, content: InputStream) -> Unit = { _, _ -> },
    ): Manifest = guard {
        val zip = ZipInputStream(input)
        val seen = LinkedHashMap<String, Section>()
        var manifest: Manifest? = null
        var total = 0L
        var records = 0
        while (true) {
            val entry = zip.nextEntry ?: break
            val name = entry.name
            if (manifest != null || name in seen) throw TransferException.Damaged()
            if (name == SectionNames.MANIFEST) {
                val bytes = Counting(zip, limits.maxManifestBytes).readBytes()
                manifest = Manifest.json.decodeFromString(Manifest.serializer(), bytes.decodeToString())
                continue
            }
            if (name !in allowed) throw TransferException.Damaged()
            val content = Counting(zip, minOf(limits.maxSectionBytes, limits.maxTotalBytes - total))
            val count = if (name.endsWith(".jsonl")) {
                readLines(content, limits) { line ->
                    if (++records > limits.maxRecords) throw TransferException.TooLarge()
                    onLine(name, line)
                }
            } else {
                onBinary(name, content)
                content.drain()
                1
            }
            total += content.bytes
            seen[name] = Section(name, count, content.bytes, content.digest.digest().toHex())
        }
        val result = manifest ?: throw TransferException.Damaged()
        if (result.sections.associateBy { it.name } != seen) throw TransferException.Damaged()
        // The encryption only proves completeness once its last segment has been read.
        Counting(input, limits.maxTotalBytes).drain()
        result
    }

    private fun readLines(input: InputStream, limits: ArchiveLimits, onLine: (String) -> Unit): Int {
        val line = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var count = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            var start = 0
            for (i in 0 until read) {
                if (buffer[i] != '\n'.code.toByte()) continue
                line.write(buffer, start, i - start)
                if (line.size() > limits.maxLineBytes) throw TransferException.TooLarge()
                onLine(line.toByteArray().decodeToString())
                line.reset()
                count++
                start = i + 1
            }
            line.write(buffer, start, read - start)
            if (line.size() > limits.maxLineBytes) throw TransferException.TooLarge()
        }
        // The writer ends every record, so a leftover means the section was cut short.
        if (line.size() > 0) throw TransferException.Damaged()
        return count
    }

    /** Counts and hashes what is read and stops past [limit], whatever the ZIP header claimed. */
    private class Counting(input: InputStream, private val limit: Long) : FilterInputStream(input) {
        val digest: MessageDigest = MessageDigest.getInstance("SHA-256")
        var bytes = 0L
            private set

        override fun read(): Int {
            val value = `in`.read()
            if (value >= 0) {
                count(1)
                digest.update(value.toByte())
            }
            return value
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val read = `in`.read(b, off, len)
            if (read > 0) {
                count(read)
                digest.update(b, off, read)
            }
            return read
        }

        override fun skip(n: Long): Long = 0

        override fun markSupported(): Boolean = false

        /** A consumer closing this must not close the archive. */
        override fun close() = Unit

        fun drain() {
            val buffer = ByteArray(8192)
            while (read(buffer, 0, buffer.size) >= 0) Unit
        }

        private fun count(n: Int) {
            bytes += n
            if (bytes > limit) throw TransferException.TooLarge()
        }
    }

    private fun <T> guard(block: () -> T): T = try {
        block()
    } catch (e: TransferException) {
        throw e
    } catch (e: ZipException) {
        throw TransferException.Damaged(e)
    } catch (e: IOException) {
        throw TransferException.Damaged(e)
    } catch (e: IllegalArgumentException) {
        // Malformed JSON in the manifest.
        throw TransferException.Damaged(e)
    }
}

internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
