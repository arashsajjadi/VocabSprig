package com.arashsajjadi.vocabsprig.sync.keys

import com.arashsajjadi.vocabsprig.sync.format.RecoveryKey
import com.arashsajjadi.vocabsprig.sync.format.TransferException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Base64

/**
 * The recovery keys this device knows. New files use the primary one; older ones stay so that files made with
 * them still open. The file holds each key sealed, never in the clear, and is left out of backups.
 */
class KeyRing(private val file: File, private val box: SecretBox) {
    @Serializable
    private data class Stored(
        val primary: String? = null,
        val keys: List<String> = emptyList(),
        /** How often the key has been replaced. Between devices the higher count wins. */
        val generation: Int = 0,
        /** Replaced after removing a device that knows them: they still open old files but never make new ones. */
        val retired: Set<String> = emptySet(),
    )

    @Synchronized
    fun primary(): RecoveryKey? = read().let { stored -> stored.primary?.let { find(it) } }

    /** The key new files are made with, created on first use. */
    @Synchronized
    fun primaryOrCreate(): RecoveryKey = primary() ?: RecoveryKey.generate().also { add(it, makePrimary = true) }

    @Synchronized
    fun find(id: String): RecoveryKey? = read().keys.firstNotNullOfOrNull { sealed -> open(sealed)?.takeIf { it.id == id } }

    @Synchronized
    fun generation(): Int = read().generation

    /** The key for a file sent back to where [fileKey] made one: the same, unless it has been replaced here. */
    @Synchronized
    fun replyKey(fileKey: RecoveryKey?): RecoveryKey = fileKey?.takeIf { it.id !in read().retired } ?: primaryOrCreate()

    /** A [generation] above the current one retires the primary it replaces. */
    @Synchronized
    fun add(key: RecoveryKey, makePrimary: Boolean, generation: Int? = null) {
        val stored = read()
        // Entries that can't be opened right now are kept: a keystore hiccup must not destroy a key.
        val others = stored.keys.filter { open(it)?.id != key.id }
        val sealed = Base64.getEncoder().encodeToString(box.seal(key.bytes()))
        val primary = if (makePrimary || stored.primary == null) key.id else stored.primary
        val replaces = generation != null && generation > stored.generation
        val retired = stored.retired + listOfNotNull(stored.primary.takeIf { replaces })
        write(Stored(primary, others + sealed, if (replaces) generation!! else stored.generation, retired - primary))
    }

    /**
     * Checks a key typed by the learner against the id a file asks for and remembers it. The file itself then
     * proves the key by decrypting.
     */
    @Synchronized
    fun unlock(typed: String, keyId: String): RecoveryKey {
        val key = RecoveryKey.parse(typed)?.takeIf { it.id == keyId } ?: throw TransferException.WrongKey()
        add(key, makePrimary = false)
        return key
    }

    /** A new primary key, for after removing a device that knows the old one. */
    @Synchronized
    fun rotate(): RecoveryKey = RecoveryKey.generate().also { add(it, makePrimary = true, generation = read().generation + 1) }

    @Synchronized
    fun clear() {
        file.delete()
        box.destroy()
    }

    private fun open(sealed: String): RecoveryKey? =
        runCatching { RecoveryKey.fromBytes(box.open(Base64.getDecoder().decode(sealed))) }.getOrNull()

    private fun read(): Stored = file.takeIf { it.isFile }
        ?.let { runCatching { Json.decodeFromString(Stored.serializer(), it.readText()) }.getOrNull() }
        ?: Stored()

    private fun write(stored: Stored) {
        file.parentFile?.mkdirs()
        val temporary = File(file.path + ".new")
        temporary.writeText(Json.encodeToString(Stored.serializer(), stored))
        check(temporary.renameTo(file)) { "Could not save the key file" }
    }
}
