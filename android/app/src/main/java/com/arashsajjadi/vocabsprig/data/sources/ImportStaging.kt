package com.arashsajjadi.vocabsprig.data.sources

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream

/**
 * The one import in progress, kept in app-private storage that is never backed up, so it survives the app
 * being closed. Discarding it leaves no trace; only confirming changes the library.
 */
class ImportStaging(private val directory: File) {

    enum class Kind { LIST, PACKAGE }

    @Serializable
    data class Session(
        val kind: Kind,
        val name: String,
        val format: ListFormat = ListFormat.TEXT,
        val title: String = "",
        val originalOrder: Boolean = true,
        val edits: Map<Int, RowEdit> = emptyMap(),
        val choices: Map<Int, Choice> = emptyMap(),
    )

    val file: File get() = File(directory, "source.bin")
    private val meta get() = File(directory, "meta.json")

    fun current(): Session? {
        if (!meta.isFile || !file.isFile) return null
        return runCatching { json.decodeFromString(Session.serializer(), meta.readText()) }.getOrNull()
    }

    /** Copies the chosen input, stopping as soon as it exceeds [limit]; the caller checks cancellation. */
    fun begin(session: Session, input: InputStream, limit: Long, checkpoint: () -> Unit = {}) {
        discard()
        check(directory.isDirectory || directory.mkdirs()) { "cannot create the staging folder" }
        try {
            file.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    checkpoint()
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > limit) throw TooLarge(limit)
                    out.write(buffer, 0, count)
                }
            }
            save(session)
        } catch (e: Throwable) {
            discard()
            throw e
        }
    }

    fun save(session: Session) {
        val partial = File(directory, "meta.json.part")
        partial.writeText(json.encodeToString(Session.serializer(), session))
        check(partial.renameTo(meta)) { "cannot save the import" }
    }

    fun discard() {
        directory.listFiles()?.forEach { it.delete() }
    }

    class TooLarge(val limit: Long) : Exception("The file is larger than ${limit / 1024 / 1024} MB.")

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}
