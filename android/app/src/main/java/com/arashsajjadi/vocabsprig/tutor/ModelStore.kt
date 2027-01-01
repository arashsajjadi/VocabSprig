package com.arashsajjadi.vocabsprig.tutor

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** A model file the app accepts, identified by its exact bytes. */
@Serializable
data class ModelSpec(
    val id: String,
    val name: String,
    val role: String,
    val fileName: String,
    val bytes: Long,
    val sha256: String,
    val revision: String,
    val licence: String,
    val source: String,
    val minimumRamMb: Int,
    /** Whether a proposed correction is checked again before it is shown; on where measurement showed it helps. */
    val secondLook: Boolean = false,
    /** Used only on a phone with [minimumRamMb] of memory, and only after it passes the test on that phone. */
    val highEnd: Boolean = false,
) {
    /** False only for a high-end model on a phone known to have too little memory. */
    fun fits(totalMemoryMb: Long): Boolean = !highEnd || totalMemoryMb <= 0 || totalMemoryMb >= minimumRamMb

    /** The memory of the phones it suits, as they are sold: a 16 GB phone reports about 14,500 MB or more. */
    val memoryGb: Int get() = (minimumRamMb + 2047) / 2048 * 2
}

@Serializable
private data class ModelFile(val version: Int, val runtime: String, val models: List<ModelSpec>)

class ModelCatalog(source: String) {
    private val file = Json.decodeFromString(ModelFile.serializer(), source)
    val runtime: String get() = file.runtime
    val models: List<ModelSpec> get() = file.models

    /** The model to offer a phone that can't use a high-end one. */
    val compatibility: ModelSpec? get() = models.firstOrNull { it.role == "compatibility" }

    companion object {
        const val ASSET = "tutor/models.json"
    }
}

data class InstalledModel(val spec: ModelSpec, val file: File)

sealed interface InstallResult {
    data class Installed(val model: InstalledModel) : InstallResult
    data class NotEnoughSpace(val needed: Long, val free: Long) : InstallResult

    /** A high-end model on a phone without the memory for it; nothing was kept. */
    data class TooLittleMemory(val model: ModelSpec) : InstallResult

    /** The bytes do not match any accepted model, so nothing was kept. */
    data object UnknownFile : InstallResult
}

/**
 * Model files copied into private storage after their length and digest match the catalogue. A model is
 * never loaded from anywhere else.
 */
class ModelStore(
    private val directory: File,
    val catalog: ModelCatalog,
    /** The phone's total memory, or 0 when unknown. */
    private val totalMemoryMb: () -> Long = { 0 },
    private val freeBytes: () -> Long = { directory.apply { mkdirs() }.usableSpace },
) {
    init {
        // A copy the app was closed during would otherwise keep several gigabytes until the next install.
        File(directory, STAGING).delete()
    }

    fun fits(spec: ModelSpec): Boolean = spec.fits(totalMemoryMb())

    /** The most accurate model the phone's memory fits; the smallest when none does. */
    fun recommended(totalMemoryMb: Long): ModelSpec =
        catalog.models.filter { totalMemoryMb <= 0 || totalMemoryMb >= it.minimumRamMb }.maxByOrNull { it.bytes }
            ?: catalog.models.minBy { it.bytes }

    fun installed(): List<InstalledModel> = catalog.models.mapNotNull { spec ->
        file(spec).takeIf { it.isFile && it.length() == spec.bytes }?.let { InstalledModel(spec, it) }
    }

    /**
     * Copies a model from [source] while checking it. [size] is the length the file picker reports, which
     * lets an unknown file be refused before several gigabytes are copied.
     */
    suspend fun install(source: InputStream, size: Long?, progress: (Long) -> Unit = {}): InstallResult =
        withContext(Dispatchers.IO) {
            if (size != null) {
                // Refused before copying, so a model that can't be used never replaces one that can.
                val sized = catalog.models.filter { it.bytes == size }
                if (sized.isEmpty()) return@withContext InstallResult.UnknownFile
                if (sized.none(::fits)) return@withContext InstallResult.TooLittleMemory(sized.first())
            }
            val expected = size ?: catalog.models.minOf { it.bytes }
            val free = freeBytes()
            if (free < expected + SPACE_MARGIN) return@withContext InstallResult.NotEnoughSpace(expected + SPACE_MARGIN, free)

            directory.mkdirs()
            val staging = File(directory, STAGING)
            try {
                val digest = MessageDigest.getInstance("SHA-256")
                val largest = catalog.models.maxOf { it.bytes }
                var total = 0L
                staging.outputStream().use { out ->
                    val buffer = ByteArray(BUFFER)
                    while (true) {
                        ensureActive()
                        val read = source.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > largest) return@withContext InstallResult.UnknownFile
                        digest.update(buffer, 0, read)
                        out.write(buffer, 0, read)
                        progress(total)
                    }
                    out.fd.sync()
                }
                val sha = digest.digest().joinToString("") { "%02x".format(it) }
                val spec = catalog.models.firstOrNull { it.bytes == total && it.sha256 == sha }
                    ?: return@withContext InstallResult.UnknownFile
                if (!fits(spec)) return@withContext InstallResult.TooLittleMemory(spec)
                check(staging.renameTo(file(spec))) { "could not move the model into place" }
                // One model at a time: the new one replaces any other.
                catalog.models.filter { it.sha256 != spec.sha256 }.forEach { file(it).delete() }
                InstallResult.Installed(InstalledModel(spec, file(spec)))
            } finally {
                staging.delete()
            }
        }

    fun remove(spec: ModelSpec) {
        file(spec).delete()
    }

    private fun file(spec: ModelSpec) = File(directory, "${spec.sha256}.litertlm")

    private companion object {
        const val STAGING = "incoming.part"
        const val BUFFER = 1 shl 20
        const val SPACE_MARGIN = 200L * 1024 * 1024
    }
}
