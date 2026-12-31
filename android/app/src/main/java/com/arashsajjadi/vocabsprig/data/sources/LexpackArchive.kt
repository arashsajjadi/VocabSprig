package com.arashsajjadi.vocabsprig.data.sources

import kotlinx.serialization.json.JsonObject
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.Locale

/**
 * An opened package whose envelope has passed: size, ZIP structure, member names and types, and a valid
 * manifest listing exactly the other members. Record contents and digests are checked by [LexpackValidator].
 */
class LexpackArchive private constructor(
    private val zip: ZipArchive,
    private val policy: FormatPolicy,
    val manifest: PackManifest,
    val manifestSha256: String,
    private val files: Map<String, ZipArchive.Member>,
) : Closeable {

    val expandedBytes: Long get() = files.values.sumOf { it.size }

    val paths: Set<String> get() = files.keys

    fun size(path: String): Long = member(path).size

    fun stream(path: String): InputStream = zip.open(member(path))

    /** A whole text file, within the document limit, as strict UTF-8. */
    fun text(path: String): String {
        val limit = policy.maxDocumentBytes
        if (size(path) > limit) throw PackRejected(PackError.RECORD_TOO_LARGE, "larger than $limit bytes", path)
        return decode(stream(path).use { it.readBytes() }, path, null)
    }

    fun json(path: String): JsonObject = parse(text(path), path, null)

    fun lines(path: String): Lines = Lines(stream(path), path, policy.maxRecordBytes)

    override fun close() = zip.close()

    private fun member(path: String) = files[path] ?: throw PackRejected(PackError.MISSING_MEMBER, "not in the package", path)

    /** JSONL lines, each bounded and decoded on its own so errors name the line. */
    class Lines(private val input: InputStream, private val path: String, private val maxBytes: Int) : Closeable {
        private val chunk = ByteArray(32 * 1024)
        private var position = 0
        private var length = 0
        var number = 0
            private set

        /** The next non-blank line, or null at the end. */
        fun next(): String? {
            while (true) {
                val bytes = rawLine() ?: return null
                number++
                var text = decode(bytes, path, number)
                if (number == 1) text = text.removePrefix("\uFEFF")
                if (text.isNotBlank()) return text.removeSuffix("\r")
            }
        }

        private fun rawLine(): ByteArray? {
            val line = ByteArrayOutputStream()
            var any = false
            while (true) {
                if (position == length) {
                    length = input.read(chunk).coerceAtLeast(0)
                    position = 0
                    if (length == 0) return if (any) line.toByteArray() else null
                }
                var end = position
                while (end < length && chunk[end] != '\n'.code.toByte()) end++
                line.write(chunk, position, end - position)
                any = true
                if (line.size() > maxBytes) {
                    throw PackRejected(PackError.RECORD_TOO_LARGE, "longer than $maxBytes bytes", path, number + 1)
                }
                if (end < length) {
                    position = end + 1
                    return line.toByteArray()
                }
                position = length
            }
        }

        override fun close() = input.close()
    }

    companion object {
        const val MANIFEST = "manifest.json"
        const val ENTRIES = "entries.jsonl"
        const val EXERCISES = "exercises.jsonl"
        const val COLLECTIONS = "collections.json"
        const val SOURCES = "sources.json"
        const val LICENSES = "LICENSES/"
        const val MEDIA = "media/"

        private val REQUIRED = listOf(MANIFEST, ENTRIES, EXERCISES, COLLECTIONS, SOURCES)
        private val SEGMENT = Regex("[A-Za-z0-9._()+-]+")
        private val SCRIPT_EXTENSIONS = setOf(
            "js", "mjs", "ts", "sh", "bash", "zsh", "py", "rb", "pl", "php", "lua", "vbs", "ps1", "bat", "cmd",
            "exe", "dll", "so", "dex", "class", "apk", "wasm", "jsp", "html", "htm", "xhtml", "svg", "sql",
        )
        private val ARCHIVE_EXTENSIONS = setOf(
            "zip", "jar", "aar", "aab", "7z", "rar", "tar", "gz", "tgz", "bz2", "xz", "zst", "lexpack",
            "lexsync", "lexbackup",
        )
        private val MEDIA_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "ogg", "mp3", "wav")

        fun open(file: File, policy: FormatPolicy): LexpackArchive {
            if (file.length() > policy.maxArchiveBytes) {
                throw PackRejected(PackError.ARCHIVE_TOO_LARGE, "${file.length()} bytes, at most ${policy.maxArchiveBytes}")
            }
            val zip = ZipArchive.open(file, policy.maxMembers)
            try {
                val files = checkMembers(zip.members, policy)
                val manifestMember = files.getValue(MANIFEST)
                if (manifestMember.size > policy.maxDocumentBytes) {
                    throw PackRejected(PackError.RECORD_TOO_LARGE, "larger than ${policy.maxDocumentBytes} bytes", MANIFEST)
                }
                val bytes = zip.open(manifestMember).use { it.readBytes() }
                val json = parse(decode(bytes, MANIFEST, null), MANIFEST, null)
                val manifest = record(MANIFEST, null) { PackRecords.manifest(json, policy) }
                val listed = manifest.members.map { it.path }.toSet()
                (files.keys - listed - MANIFEST).firstOrNull()?.let {
                    throw PackRejected(PackError.UNEXPECTED_MEMBER, "not listed in the manifest", it)
                }
                (listed - files.keys).firstOrNull()?.let {
                    throw PackRejected(PackError.MISSING_MEMBER, "listed in the manifest but not in the package", it)
                }
                return LexpackArchive(zip, policy, manifest, sha256(bytes), files)
            } catch (e: Throwable) {
                zip.close()
                throw e
            }
        }

        /** Names, link types and member set. Returns the files, without directory entries. */
        private fun checkMembers(members: List<ZipArchive.Member>, policy: FormatPolicy): Map<String, ZipArchive.Member> {
            val seen = HashMap<String, String>()
            val files = LinkedHashMap<String, ZipArchive.Member>()
            var total = 0L
            for (member in members) {
                val name = member.name
                nameError(name)?.let { (error, detail) -> throw PackRejected(error, detail, name.take(120)) }
                val type = member.unixMode and 0xF000
                if (type == 0xA000 || member.linkExtra) throw PackRejected(PackError.SYMLINK, "it is a link", name)
                if (type != 0 && type != 0x8000 && type != 0x4000) throw PackRejected(PackError.SYMLINK, "it is a special file", name)
                val folded = name.removeSuffix("/").lowercase(Locale.ROOT)
                seen.put(folded, name)?.let { previous ->
                    val error = if (previous == name) PackError.DUPLICATE_MEMBER else PackError.CONFUSABLE_MEMBER
                    throw PackRejected(error, "clashes with $previous", name)
                }
                val extension = name.substringAfterLast('/').substringAfterLast('.', "").lowercase(Locale.ROOT)
                if (extension in SCRIPT_EXTENSIONS) throw PackRejected(PackError.SCRIPT, "scripts and programs are not data", name)
                if (extension in ARCHIVE_EXTENSIONS) throw PackRejected(PackError.NESTED_ARCHIVE, "archives may not be nested", name)
                val inFolder = name.startsWith(LICENSES) || name.startsWith(MEDIA)
                if (member.isDirectory) {
                    if (!inFolder || member.size != 0L) throw PackRejected(PackError.UNEXPECTED_MEMBER, "unknown folder", name)
                    continue
                }
                val allowed = name in REQUIRED ||
                    (name.startsWith(LICENSES) && extension in setOf("", "txt", "md")) ||
                    (name.startsWith(MEDIA) && extension in MEDIA_EXTENSIONS)
                if (!allowed) throw PackRejected(PackError.UNEXPECTED_MEMBER, "not part of the format", name)
                files[name] = member
                total += member.size
                if (total > policy.maxExpandedBytes) {
                    throw PackRejected(PackError.EXPANDED_TOO_LARGE, "more than ${policy.maxExpandedBytes} bytes")
                }
            }
            REQUIRED.firstOrNull { it !in files }?.let { throw PackRejected(PackError.MISSING_MEMBER, "required", it) }
            return files
        }

        private fun nameError(name: String): Pair<PackError, String>? {
            if (name.isEmpty()) return PackError.CONFUSABLE_MEMBER to "empty name"
            if (name.startsWith("/") || name.startsWith("\\") || Regex("^[A-Za-z]:").containsMatchIn(name)) {
                return PackError.ABSOLUTE_PATH to "absolute path"
            }
            if ('\\' in name) return PackError.PATH_TRAVERSAL to "backslash in the name"
            val segments = name.removeSuffix("/").split('/')
            if (segments.any { it.isEmpty() || it == "." || it == ".." }) return PackError.PATH_TRAVERSAL to "relative segment"
            if (segments.any { !SEGMENT.matches(it) || it.endsWith(".") }) {
                return PackError.CONFUSABLE_MEMBER to "only plain letters, digits and ._()+- are allowed"
            }
            return null
        }

        fun decode(bytes: ByteArray, member: String, line: Int?): String = try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (e: CharacterCodingException) {
            throw PackRejected(PackError.INVALID_UTF8, "invalid bytes", member, line)
        }

        /** Strict JSON object with the location attached to any problem. */
        fun parse(text: String, member: String, line: Int?): JsonObject {
            val value = try {
                StrictJson.parse(text.removePrefix("\uFEFF"))
            } catch (e: StrictJson.Problem) {
                val error = if (e.duplicateKey) PackError.DUPLICATE_KEY else PackError.INVALID_JSON
                throw PackRejected(error, e.message.orEmpty(), member, line)
            }
            return value as? JsonObject ?: throw PackRejected(PackError.INVALID_FIELD, "must be a JSON object", member, line)
        }

        /** Runs a record parser, attaching the location to field problems. */
        fun <T> record(member: String, line: Int?, parse: () -> T): T = try {
            parse()
        } catch (e: FieldProblem) {
            throw PackRejected(e.error, e.message.orEmpty(), member, line)
        }

        fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).hex()

        internal fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }
    }
}
