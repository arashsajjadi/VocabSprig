package com.arashsajjadi.vocabsprig.data.sources

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.zip.CRC32
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/**
 * A deliberately narrow ZIP reader for untrusted packages. Android's ZipFile hides file modes (so links go
 * unnoticed) and trusts headers that disagree, so this one reads the central directory itself: local and
 * central headers must agree, data regions may not overlap, and every member is inflated against its
 * declared size and CRC. Encryption, ZIP64, multi-disk files and other compression methods are refused.
 */
class ZipArchive private constructor(private val file: RandomAccessFile, val members: List<Member>) : Closeable {

    class Member(
        val name: String,
        val size: Long,
        val compressedSize: Long,
        /** Unix file type and permission bits, or zero when the archive does not record them. */
        val unixMode: Int,
        /** True when an extra field describes a link. */
        val linkExtra: Boolean,
        internal val method: Int,
        internal val crc: Long,
        internal val dataOffset: Long,
    ) {
        val isDirectory: Boolean get() = name.endsWith("/")
    }

    /** The uncompressed bytes. Reading to the end checks the size and CRC. */
    fun open(member: Member): InputStream = MemberStream(file, member)

    override fun close() = file.close()

    companion object {
        private const val EOCD = 0x06054b50
        private const val ZIP64_LOCATOR = 0x07064b50
        private const val CENTRAL = 0x02014b50
        private const val LOCAL = 0x04034b50
        private const val STORED = 0
        private const val DEFLATED = 8
        private const val FLAG_ENCRYPTED = 1
        private const val FLAG_DESCRIPTOR = 8
        private const val FLAG_STRONG = 64
        private const val FLAG_UTF8 = 1 shl 11

        fun open(source: File, maxMembers: Int): ZipArchive {
            val file = RandomAccessFile(source, "r")
            try {
                return ZipArchive(file, read(file, maxMembers))
            } catch (e: Throwable) {
                file.close()
                if (e is IOException) throw PackRejected(PackError.CORRUPT_ARCHIVE, e.message ?: "read failed")
                throw e
            }
        }

        private fun read(file: RandomAccessFile, maxMembers: Int): List<Member> {
            val length = file.length()
            if (length < 22) throw PackRejected(PackError.NOT_A_PACKAGE, "too small to be a ZIP file")
            val start = bytes(file, 0, 4)
            if (!(start.u16(0) == 0x4b50 && (start.u16(2) == 0x0403 || start.u16(2) == 0x0605))) {
                throw PackRejected(PackError.NOT_A_PACKAGE, "not a ZIP file")
            }

            // The end record sits at the very end, after an optional comment of at most 65535 bytes.
            val tailSize = minOf(length, 22L + 65535).toInt()
            val tail = bytes(file, length - tailSize, tailSize)
            var at = tailSize - 22
            while (at >= 0 && !(tail.u32(at) == EOCD.toLong() && at + 22 + tail.u16(at + 20) == tailSize)) at--
            if (at < 0) throw corrupt("no end of central directory")
            val eocd = length - tailSize + at
            if (eocd >= 20 && bytes(file, eocd - 20, 4).u32(0) == ZIP64_LOCATOR.toLong()) throw unsupported("ZIP64")
            if (tail.u16(at + 4) != 0 || tail.u16(at + 6) != 0 || tail.u16(at + 8) != tail.u16(at + 10)) {
                throw unsupported("split across disks")
            }
            val count = tail.u16(at + 10)
            val directorySize = tail.u32(at + 12)
            val directoryOffset = tail.u32(at + 16)
            if (count == 0xFFFF || directorySize == 0xFFFFFFFF || directoryOffset == 0xFFFFFFFF) throw unsupported("ZIP64")
            if (count > maxMembers) throw PackRejected(PackError.TOO_MANY_MEMBERS, "$count files, at most $maxMembers")
            if (directoryOffset + directorySize != eocd) throw corrupt("central directory does not end at the end record")
            if (directorySize > 0 && directorySize < count * 46L) throw corrupt("central directory is too short")
            if (directorySize > 64L * 1024 * 1024) throw corrupt("central directory is implausibly large")

            val directory = bytes(file, directoryOffset, directorySize.toInt())
            val members = ArrayList<Member>(count)
            val regions = ArrayList<Pair<Long, Long>>(count)
            var p = 0
            repeat(count) {
                if (p + 46 > directory.capacity() || directory.u32(p) != CENTRAL.toLong()) throw corrupt("bad central header")
                val madeBy = directory.u16(p + 4) shr 8
                val flags = directory.u16(p + 8)
                val method = directory.u16(p + 10)
                val crc = directory.u32(p + 16)
                val compressed = directory.u32(p + 20)
                val size = directory.u32(p + 24)
                val nameLength = directory.u16(p + 28)
                val extraLength = directory.u16(p + 30)
                val commentLength = directory.u16(p + 32)
                val external = directory.u32(p + 38)
                val localOffset = directory.u32(p + 42)
                val next = p + 46 + nameLength + extraLength + commentLength
                if (next > directory.capacity()) throw corrupt("central header runs past the directory")
                if (flags and (FLAG_ENCRYPTED or FLAG_STRONG) != 0) throw unsupported("encrypted files")
                if (method != STORED && method != DEFLATED) throw unsupported("compression method $method")
                if (compressed == 0xFFFFFFFF || size == 0xFFFFFFFF || localOffset == 0xFFFFFFFF) throw unsupported("ZIP64")
                if (directory.u16(p + 34) != 0) throw unsupported("split across disks")
                if (method == STORED && compressed != size) throw corrupt("stored sizes disagree")

                val rawName = directory.copyOf(p + 46, nameLength)
                val name = decodeName(rawName, flags)
                val linkExtra = hasLinkExtra(directory.copyOf(p + 46 + nameLength, extraLength), name)
                val mode = (external shr 16).toInt()
                // Some tools record a Unix mode under another host, so the file type bits are always read.
                val unixMode = if (madeBy == 3 || madeBy == 19 || mode and 0xF000 != 0) mode else 0

                if (localOffset + 30 > directoryOffset) throw corrupt("local header outside the archive")
                val local = bytes(file, localOffset, 30)
                if (local.u32(0) != LOCAL.toLong()) throw corrupt("bad local header")
                val localFlags = local.u16(6)
                if (localFlags and (FLAG_ENCRYPTED or FLAG_STRONG) != 0) throw unsupported("encrypted files")
                if (local.u16(8) != method) throw corrupt("headers disagree on compression")
                val localName = local.u16(26)
                if (localName != nameLength || localOffset + 30 + localName > directoryOffset) throw corrupt("headers disagree on the name")
                if (!bytes(file, localOffset + 30, localName).array().contentEquals(rawName.toByteArray())) {
                    throw corrupt("headers disagree on the name")
                }
                if (localFlags and FLAG_DESCRIPTOR == 0 &&
                    (local.u32(14) != crc || local.u32(18) != compressed || local.u32(22) != size)
                ) {
                    throw corrupt("headers disagree on size or checksum")
                }
                val data = localOffset + 30 + localName + local.u16(28)
                if (data + compressed > directoryOffset) throw corrupt("file data runs into the directory")
                regions += localOffset to data + compressed
                members += Member(name, size, compressed, unixMode, linkExtra, method, crc, data)
                p = next
            }
            if (p != directory.capacity()) throw corrupt("extra bytes after the central directory")
            var covered = 0L
            for ((begin, end) in regions.sortedBy { it.first }) {
                if (begin < covered) throw corrupt("two files share the same bytes")
                covered = end
            }
            return members
        }

        private fun decodeName(raw: ByteBuffer, flags: Int): String {
            val ascii = (0 until raw.remaining()).all { raw.get(it) >= 0 }
            if (!ascii && flags and FLAG_UTF8 == 0) {
                throw PackRejected(PackError.INVALID_UTF8, "a file name is not marked as UTF-8")
            }
            return try {
                Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(raw.duplicate())
                    .toString()
            } catch (e: CharacterCodingException) {
                throw PackRejected(PackError.INVALID_UTF8, "a file name is not valid UTF-8")
            }
        }

        /** Unix link fields, and an alternative name field other tools might prefer over the real name. */
        private fun hasLinkExtra(extra: ByteBuffer, name: String): Boolean {
            var p = 0
            var link = false
            while (p + 4 <= extra.capacity()) {
                val id = extra.u16(p)
                val size = extra.u16(p + 2)
                if (p + 4 + size > extra.capacity()) throw corrupt("extra field runs past its header")
                when (id) {
                    0x0001 -> throw unsupported("ZIP64")
                    0x756e -> link = true
                    0x000d -> if (size > 12) link = true
                    0x7075 -> throw PackRejected(PackError.CONFUSABLE_MEMBER, "a second file name is hidden for $name")
                }
                p += 4 + size
            }
            return link
        }

        private fun bytes(file: RandomAccessFile, offset: Long, count: Int): ByteBuffer {
            if (offset < 0 || offset + count > file.length()) throw corrupt("truncated")
            val data = ByteArray(count)
            file.seek(offset)
            file.readFully(data)
            return ByteBuffer.wrap(data).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        }

        private fun ByteBuffer.u16(at: Int): Int = getShort(at).toInt() and 0xFFFF

        private fun ByteBuffer.u32(at: Int): Long = getInt(at).toLong() and 0xFFFFFFFF

        // Not named slice: newer platforms have a member with that signature that older ones lack.
        private fun ByteBuffer.copyOf(at: Int, count: Int): ByteBuffer {
            val copy = ByteArray(count)
            for (i in 0 until count) copy[i] = get(at + i)
            return ByteBuffer.wrap(copy).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        }

        private fun ByteBuffer.toByteArray(): ByteArray = ByteArray(remaining()).also { duplicate().get(it) }

        private fun corrupt(detail: String) = PackRejected(PackError.CORRUPT_ARCHIVE, detail)

        private fun unsupported(detail: String) = PackRejected(PackError.UNSUPPORTED_ARCHIVE, detail)
    }

    private class MemberStream(private val file: RandomAccessFile, private val member: Member) : InputStream() {
        private var position = member.dataOffset
        private var remaining = member.compressedSize
        private var produced = 0L
        private var done = false
        private val crc = CRC32()
        private val inflater = if (member.method == DEFLATED) Inflater(true) else null
        private val input = ByteArray(16 * 1024)
        private var paddingFed = false

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (done) return -1
            val count = if (inflater == null) readStored(b, off, len) else inflate(inflater, b, off, len)
            if (count < 0) {
                finish()
                return -1
            }
            produced += count
            if (produced > member.size) throw corrupt("expands beyond its declared size")
            crc.update(b, off, count)
            return count
        }

        private fun readStored(b: ByteArray, off: Int, len: Int): Int {
            if (remaining == 0L) return -1
            val count = minOf(len.toLong(), remaining).toInt()
            file.seek(position)
            file.readFully(b, off, count)
            position += count
            remaining -= count
            return count
        }

        private fun inflate(inflater: Inflater, b: ByteArray, off: Int, len: Int): Int {
            while (true) {
                if (inflater.finished()) return -1
                if (inflater.needsInput()) {
                    if (remaining > 0) {
                        val count = minOf(input.size.toLong(), remaining).toInt()
                        file.seek(position)
                        file.readFully(input, 0, count)
                        position += count
                        remaining -= count
                        inflater.setInput(input, 0, count)
                    } else if (!paddingFed) {
                        // Raw deflate streams may need one extra byte to report their end.
                        paddingFed = true
                        input[0] = 0
                        inflater.setInput(input, 0, 1)
                    } else {
                        throw corrupt("compressed data ends early")
                    }
                }
                val count = try {
                    inflater.inflate(b, off, len)
                } catch (e: DataFormatException) {
                    throw corrupt("compressed data is damaged")
                }
                if (count > 0) return count
                if (inflater.needsDictionary()) throw corrupt("compressed data needs a dictionary")
            }
        }

        private fun finish() {
            done = true
            val unused = inflater?.remaining ?: 0
            if (remaining != 0L || unused > (if (paddingFed) 1 else 0)) throw corrupt("bytes left after the compressed data")
            inflater?.end()
            if (produced != member.size) throw corrupt("size differs from the directory")
            if (crc.value != member.crc) throw corrupt("checksum differs from the directory")
        }

        override fun close() {
            if (!done) inflater?.end()
            done = true
        }

        private fun corrupt(detail: String) = PackRejected(PackError.CORRUPT_ARCHIVE, "${member.name}: $detail")
    }
}
