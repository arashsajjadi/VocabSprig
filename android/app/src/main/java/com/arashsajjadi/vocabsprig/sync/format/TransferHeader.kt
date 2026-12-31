package com.arashsajjadi.vocabsprig.sync.format

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.InputStream

/** The two personal file types. Each has its own format name and version; the extension is only a hint. */
enum class TransferKind(val format: String, val extension: String, val mimeType: String) {
    SYNC("vocabsprig.lexsync", "lexsync", "application/vnd.vocabsprig.lexsync"),
    BACKUP("vocabsprig.lexbackup", "lexbackup", "application/vnd.vocabsprig.lexbackup"),
}

/**
 * One plain line before the encrypted part: what the file is and which key opens it. Its exact bytes are the
 * encryption's associated data, so changing them makes the file unreadable.
 */
class TransferHeader(val kind: TransferKind, val keyId: String, val version: Int = VERSION) {
    fun bytes(): ByteArray =
        "{\"format\":\"${kind.format}\",\"key\":\"$keyId\",\"version\":$version}\n".toByteArray(Charsets.US_ASCII)

    companion object {
        const val VERSION = 1
        private const val MAX_LENGTH = 200
        private val KEY_ID = Regex("[0-9a-f]{8}")

        /** Reads exactly the header line and leaves the stream at the first encrypted byte. */
        fun read(input: InputStream): Pair<TransferHeader, ByteArray> {
            val line = ByteArrayOutputStream()
            while (true) {
                val next = input.read()
                if (next < 0 || line.size() >= MAX_LENGTH) throw TransferException.NotATransferFile()
                line.write(next)
                if (next == '\n'.code) break
            }
            val bytes = line.toByteArray()
            val json = runCatching { Json.parseToJsonElement(bytes.decodeToString()) as JsonObject }
                .getOrElse { throw TransferException.NotATransferFile() }
            val format = json["format"]?.jsonPrimitive?.content
            val kind = TransferKind.entries.firstOrNull { it.format == format }
                ?: throw TransferException.NotATransferFile()
            val version = json["version"]?.jsonPrimitive?.intOrNull ?: throw TransferException.NotATransferFile()
            if (version > VERSION) throw TransferException.NewerVersion()
            val keyId = json["key"]?.jsonPrimitive?.content?.takeIf(KEY_ID::matches)
                ?: throw TransferException.NotATransferFile()
            return TransferHeader(kind, keyId, version) to bytes
        }
    }
}
