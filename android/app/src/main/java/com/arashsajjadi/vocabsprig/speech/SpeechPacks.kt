package com.arashsajjadi.vocabsprig.speech

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** A downloadable file, identified by its exact bytes. [extract] names the entries kept from an archive. */
@Serializable
data class PackFile(
    val name: String,
    val bytes: Long,
    val sha256: String,
    val source: String,
    val extract: List<String> = emptyList(),
)

@Serializable
data class VoiceSpeaker(val id: Int, val name: String)

enum class PackKind { VOICE, RECOGNISER }

/** One optional speech feature: a voice or a recogniser, made of one or more files. */
@Serializable
data class SpeechPack(
    val id: String,
    val kind: PackKind,
    /** kokoro, vits, moonshine or whisper. */
    val engine: String,
    val name: String,
    val summary: String,
    val licence: String,
    val installedBytes: Long,
    val files: List<PackFile>,
    /** File name for each part the engine needs: model, voices, tokens, lexicon, encoder or decoder. */
    val parts: Map<String, String>,
    val speakers: List<VoiceSpeaker> = emptyList(),
)

@Serializable
private data class PackList(val version: Int, val runtime: String, val packs: List<SpeechPack>)

class SpeechCatalog(source: String) {
    private val list = Json.decodeFromString(PackList.serializer(), source)
    val runtime: String get() = list.runtime
    val packs: List<SpeechPack> get() = list.packs

    fun pack(id: String): SpeechPack? = packs.firstOrNull { it.id == id }

    companion object {
        const val ASSET = "speech/packs.json"
    }
}

/** Files of one pack, ready to load. */
class InstalledPack(val pack: SpeechPack, private val locate: (String) -> File) {
    fun file(part: String): File = locate(pack.parts.getValue(part))
}

sealed interface PackInstall {
    /** The file was accepted; [completed] packs are now ready and [waiting] ones still need files. */
    data class Accepted(val completed: List<SpeechPack>, val waiting: Map<SpeechPack, List<String>>) : PackInstall
    data class NotEnoughSpace(val needed: Long, val free: Long) : PackInstall
    data object UnknownFile : PackInstall
}

/**
 * Speech files copied into private storage after their length and digest match the catalogue. Archives
 * are verified before anything is extracted, and only the listed entries are kept.
 */
class SpeechPackStore(
    private val directory: File,
    val catalog: SpeechCatalog,
    private val freeBytes: () -> Long = { directory.apply { mkdirs() }.usableSpace },
) {
    init {
        // Partial copies and extractions left by a closed app would keep space until the same pack returns.
        directory.listFiles { file -> file.name.endsWith(".part") }?.forEach { it.deleteRecursively() }
    }

    fun installed(): List<InstalledPack> = catalog.packs.mapNotNull(::installed)

    fun installed(pack: SpeechPack): InstalledPack? =
        InstalledPack(pack) { locate(pack, it) }.takeIf { missing(pack).isEmpty() }

    /** File names a pack still needs. */
    fun missing(pack: SpeechPack): List<String> = pack.files.filterNot { present(pack, it) }.map { it.name }

    suspend fun install(source: InputStream, size: Long?): PackInstall = withContext(Dispatchers.IO) {
        val candidates = catalog.packs.flatMap { p -> p.files.map { p to it } }
        if (size != null && candidates.none { it.second.bytes == size }) return@withContext PackInstall.UnknownFile
        val largest = candidates.maxOf { it.second.bytes }
        directory.mkdirs()
        val staging = File(directory, "incoming.part")
        try {
            val needed = (size ?: largest) + SPACE_MARGIN
            if (freeBytes() < needed) return@withContext PackInstall.NotEnoughSpace(needed, freeBytes())
            val (bytes, sha) = copy(source, staging, largest) ?: return@withContext PackInstall.UnknownFile
            val matches = candidates.filter { it.second.bytes == bytes && it.second.sha256 == sha }
            if (matches.isEmpty()) return@withContext PackInstall.UnknownFile
            val extracted = matches.filter { it.second.extract.isNotEmpty() }
            val space = extracted.sumOf { it.first.installedBytes } + SPACE_MARGIN
            if (freeBytes() < space) return@withContext PackInstall.NotEnoughSpace(space, freeBytes())
            place(staging, matches)
            val touched = matches.map { it.first }.distinct()
            PackInstall.Accepted(
                completed = touched.filter { missing(it).isEmpty() },
                waiting = touched.associateWith { missing(it) }.filterValues { it.isNotEmpty() },
            )
        } finally {
            staging.delete()
        }
    }

    /**
     * Installs a complete, verified download of the file with this digest: archives are unpacked and other
     * files moved into place.
     */
    suspend fun adopt(file: File, sha256: String): Unit = withContext(Dispatchers.IO) {
        val matches = catalog.packs.flatMap { p -> p.files.map { p to it } }
            .filter { it.second.sha256 == sha256 && it.second.bytes == file.length() }
        require(matches.isNotEmpty()) { "not an expected speech file" }
        directory.mkdirs()
        place(file, matches)
    }

    /** Whether [file] of [pack] is installed. */
    fun has(pack: SpeechPack, file: PackFile): Boolean = present(pack, file)

    private suspend fun place(staged: File, matches: List<Pair<SpeechPack, PackFile>>) {
        matches.filter { it.second.extract.isNotEmpty() }.forEach { (pack, file) -> extract(staged, pack, file) }
        matches.firstOrNull { it.second.extract.isEmpty() }?.let { (_, file) ->
            val shared = shared(file)
            shared.parentFile?.mkdirs()
            check(staged.renameTo(shared)) { "could not keep ${file.name}" }
        }
    }

    /** Removes a pack; files another installed pack also uses are kept. */
    fun remove(pack: SpeechPack) {
        folder(pack).deleteRecursively()
        val used = installed().flatMap { it.pack.files }.map { it.sha256 }.toSet()
        pack.files.filter { it.extract.isEmpty() && it.sha256 !in used }.forEach { shared(it).delete() }
    }

    /** Where generated files for a pack, such as a merged lexicon, may be kept. */
    fun folder(pack: SpeechPack): File = File(directory, pack.id)

    private suspend fun copy(source: InputStream, target: File, limit: Long): Pair<Long, String>? =
        withContext(Dispatchers.IO) {
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            target.outputStream().use { out ->
                val buffer = ByteArray(BUFFER)
                while (true) {
                    ensureActive()
                    val read = source.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > limit) return@withContext null
                    digest.update(buffer, 0, read)
                    out.write(buffer, 0, read)
                }
                out.fd.sync()
            }
            total to digest.digest().joinToString("") { "%02x".format(it) }
        }

    private suspend fun extract(archive: File, pack: SpeechPack, file: PackFile) {
        val target = folder(pack)
        val partial = File(directory, "${pack.id}.part")
        partial.deleteRecursively()
        check(partial.mkdirs()) { "could not create ${partial.name}" }
        val wanted = file.extract.toMutableSet()
        // The listed files never exceed the pack's declared size by much; anything bigger is refused.
        var room = pack.installedBytes + pack.installedBytes / 4 + EXPANSION_SLACK
        TarArchiveInputStream(BZip2CompressorInputStream(archive.inputStream().buffered())).use { tar ->
            while (wanted.isNotEmpty()) {
                currentCoroutineContext().ensureActive()
                val entry = tar.nextEntry ?: break
                // Only "<folder>/<listed name>" files are written, so an entry can't escape the folder.
                val parts = entry.name.removePrefix("./").split('/')
                if (!entry.isFile || parts.size != 2 || parts[1] !in wanted) continue
                room -= entry.size
                check(room >= 0) { "${file.name} expands further than expected" }
                File(partial, parts[1]).outputStream().use { tar.copyTo(it, BUFFER) }
                wanted.remove(parts[1])
            }
        }
        check(wanted.isEmpty()) { "${file.name} lacks ${wanted.joinToString()}" }
        File(partial, marker(file)).writeText(file.sha256)
        target.deleteRecursively()
        check(partial.renameTo(target)) { "could not move ${pack.id} into place" }
    }

    private fun present(pack: SpeechPack, file: PackFile): Boolean =
        if (file.extract.isEmpty()) {
            shared(file).let { it.isFile && it.length() == file.bytes }
        } else {
            File(folder(pack), marker(file)).isFile && file.extract.all { File(folder(pack), it).isFile }
        }

    private fun locate(pack: SpeechPack, name: String): File =
        pack.files.firstOrNull { it.name == name }?.let(::shared) ?: File(folder(pack), name)

    private fun shared(file: PackFile) = File(File(directory, "shared"), "${file.sha256.take(16)}-${file.name}")

    private fun marker(file: PackFile) = ".from-${file.sha256.take(16)}"

    private companion object {
        const val BUFFER = 1 shl 16
        const val SPACE_MARGIN = 100L * 1024 * 1024
        const val EXPANSION_SLACK = 5L * 1024 * 1024
    }
}
