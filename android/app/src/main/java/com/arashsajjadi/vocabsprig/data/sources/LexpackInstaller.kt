package com.arashsajjadi.vocabsprig.data.sources

import androidx.room.withTransaction
import com.arashsajjadi.vocabsprig.data.AppClock
import com.arashsajjadi.vocabsprig.data.learner.InstalledPackageEntity
import com.arashsajjadi.vocabsprig.data.learner.LearnerDatabase
import com.arashsajjadi.vocabsprig.data.learner.LearningSourceEntity
import com.arashsajjadi.vocabsprig.data.learner.OverlayExerciseEntity
import com.arashsajjadi.vocabsprig.data.learner.OverlaySearchEntity
import com.arashsajjadi.vocabsprig.data.learner.OverlaySenseEntity
import com.arashsajjadi.vocabsprig.data.learner.PackageItemEntity
import com.arashsajjadi.vocabsprig.exercises.ExercisePayload
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.coroutines.CoroutineContext

sealed interface InstallResult {
    /** [kept] counts words from an earlier revision that stay because they were studied. */
    data class Installed(val words: Int, val linked: Int, val kept: Int) : InstallResult

    data object AlreadyInstalled : InstallResult
}

/**
 * Writes a validated package into the learner database in one transaction: a failure or cancellation leaves
 * whatever was installed before exactly as it was. A new revision replaces the old one.
 */
class LexpackInstaller(
    private val db: LearnerDatabase,
    private val clock: AppClock,
    private val policy: FormatPolicy = FormatPolicy(),
    private val freeBytes: () -> Long,
) {
    private val dao get() = db.dao()
    private val sources get() = db.sources()

    /** [originalOrder] is how lessons walk the package's collections; the learner can change it later. */
    suspend fun install(
        file: File,
        summary: PackSummary,
        progress: (Float) -> Unit = {},
        originalOrder: Boolean = true,
    ): InstallResult {
        // Rows and their index take about twice the unpacked size, and the write-ahead log as much again.
        val needed = summary.expandedBytes * 4 + SPARE_BYTES
        if (freeBytes() < needed) throw PackRejected(PackError.NO_SPACE, "about ${needed / 1_000_000} MB are needed")
        val context = currentCoroutineContext()
        return LexpackArchive.open(file, policy).use { archive ->
            if (archive.manifestSha256 != summary.manifestSha256) {
                throw PackRejected(PackError.DIGEST_MISMATCH, "the file changed after it was checked")
            }
            db.withTransaction { write(archive, summary, originalOrder, context, progress) }
        }
    }

    /**
     * Removes a package. Words with learning history stay, outside any collection, so their reviews keep
     * working; returns how many.
     */
    suspend fun remove(packageId: String): Int = db.withTransaction {
        val kept = keptContent(packageId)
        clear(packageId)
        restore(kept, kept.senses)
        dao.deletePackage(packageId)
        kept.senses.size
    }

    private suspend fun write(
        archive: LexpackArchive,
        summary: PackSummary,
        originalOrder: Boolean,
        context: CoroutineContext,
        progress: (Float) -> Unit,
    ): InstallResult {
        val manifest = summary.manifest
        val packageId = manifest.packageId
        val existing = dao.packages().firstOrNull { it.packageId == packageId }
        if (existing != null && existing.revision == manifest.revision) {
            if (existing.manifestSha256 == summary.manifestSha256) return InstallResult.AlreadyInstalled
            throw PackRejected(
                PackError.REVISION_CONFLICT,
                "revision ${manifest.revision} is already installed with different content",
            )
        }
        val kept = keptContent(packageId)
        clear(packageId)

        val names = summary.sources.associateBy { it.id }
        val prefix = if (summary.official) manifest.title else "Personal pack · ${manifest.title}"
        val now = clock.nowMs()
        val written = HashSet<String>()
        var words = 0
        val total = (summary.entries + summary.exercises).coerceAtLeast(1)
        var done = 0

        fun local(senseId: String) =
            if (senseId in summary.linkedSenses) senseId else SourceIds.packaged(packageId, senseId)

        chunks(archive, LexpackArchive.ENTRIES, context, PackRecords::entry) { entries ->
            val rows = entries.filter { it.senseId !in summary.linkedSenses }.map { entry ->
                val credit = entry.sourceIds.mapNotNull { names[it]?.credit }.distinct().joinToString(", ")
                OverlaySenseEntity(
                    id = SourceIds.packaged(packageId, entry.senseId),
                    lemma = entry.lemma,
                    lookup = Terms.lookupKey(entry.lemma),
                    pos = entry.pos,
                    definition = entry.definition,
                    // Only study examples are shown; practice and later-check sentences stay unseen.
                    examples = json(entry.examples.filter { it.role == "study" }.map { it.text }),
                    collocations = json(entry.collocations),
                    topics = json(entry.topics),
                    sourceLabel = listOf(prefix, credit).filter { it.isNotEmpty() }.joinToString(" · "),
                    packageId = packageId,
                    status = if (entry.senseId in summary.practisableSenses) PACKAGE else REFERENCE,
                    updatedAt = now,
                    revision = entry.revision,
                    kind = entry.kind,
                    forms = json(entry.forms),
                    variants = json(entry.variants),
                    register = entry.register,
                    usageNote = entry.usageNote,
                )
            }
            dao.saveOverlaySenses(rows)
            sources.insertSearch(rows.map(::searchRow))
            rows.forEach { written += it.id }
            words += rows.size
            done += entries.size
            progress(done.toFloat() / total)
        }
        val survivors = kept.senses.filter { it.id !in written }
        restore(kept, survivors)

        chunks(archive, LexpackArchive.EXERCISES, context, PackRecords::exercise) { exercises ->
            val rows = exercises.mapNotNull { exercise ->
                val target = exercise.senseIds.firstOrNull { it in summary.practisableSenses }
                if (target == null || exercise.quality !in CHECKED) return@mapNotNull null
                val payload = exercise.payload.copy(targets = exercise.senseIds.map(::local))
                OverlayExerciseEntity(
                    id = SourceIds.packaged(packageId, exercise.id),
                    revision = exercise.revision,
                    type = exercise.type.code,
                    senseId = local(target),
                    channel = exercise.type.channel?.name,
                    payload = Json.encodeToString(ExercisePayload.serializer(), payload),
                    packageId = packageId,
                    partition = exercise.purpose,
                    contentFamily = SourceIds.packaged(packageId, exercise.family ?: target),
                )
            }
            dao.saveOverlayExercises(rows)
            done += exercises.size
            progress(done.toFloat() / total)
        }

        for (collection in summary.collections) {
            val collectionId = SourceIds.packaged(packageId, collection.id)
            sources.saveSource(
                LearningSourceEntity(
                    collectionId, collection.title, PACKAGE, packageId, originalOrder = originalOrder, createdAt = now,
                    description = collection.description,
                ),
            )
            collection.items.mapIndexed { index, item ->
                PackageItemEntity(collectionId, index + 1, local(item.senseId), item.chapter, item.line)
            }.chunked(CHUNK).forEach { sources.insertItems(it) }
        }

        dao.savePackage(
            InstalledPackageEntity(
                packageId = packageId,
                revision = manifest.revision,
                title = manifest.title,
                installedAt = now,
                manifest = archive.text(LexpackArchive.MANIFEST),
                official = summary.official,
                manifestSha256 = summary.manifestSha256,
                credits = summary.sources.joinToString("\n") { source ->
                    listOfNotNull(source.title, source.license, source.attribution).joinToString(" · ")
                },
            ),
        )
        progress(1f)
        return InstallResult.Installed(words, summary.linkedSenses.size, survivors.size)
    }

    private class Kept(val senses: List<OverlaySenseEntity>, val exercises: List<OverlayExerciseEntity>)

    private suspend fun keptContent(packageId: String): Kept {
        val studied = sources.packageSenseIds(packageId).chunked(CHUNK).flatMap { sources.studied(it) }
        val senses = studied.chunked(CHUNK).flatMap { dao.overlaySenses(it) }
        val exercises = studied.chunked(CHUNK).flatMap { sources.packageExercises(packageId, it) }
        return Kept(senses, exercises)
    }

    private suspend fun clear(packageId: String) {
        sources.deletePackageItems(packageId)
        sources.deletePackageSources(packageId)
        sources.deleteSearchWithPrefix(SourceIds.packagePrefix(packageId))
        dao.deleteOverlayPackage(packageId)
        dao.deleteOverlayExercises(packageId)
    }

    private suspend fun restore(kept: Kept, senses: List<OverlaySenseEntity>) {
        val ids = senses.mapTo(HashSet()) { it.id }
        dao.saveOverlaySenses(senses)
        sources.insertSearch(senses.map(::searchRow))
        dao.saveOverlayExercises(kept.exercises.filter { it.senseId in ids })
    }

    private fun searchRow(sense: OverlaySenseEntity) = OverlaySearchEntity(
        sense.id, sense.lemma, text(sense.variants), sense.definition.orEmpty(), text(sense.collocations),
    )

    /** Streams a JSONL member in bounded batches, stopping promptly when cancelled. */
    private suspend fun <T> chunks(
        archive: LexpackArchive,
        path: String,
        context: CoroutineContext,
        parse: (kotlinx.serialization.json.JsonObject) -> T,
        save: suspend (List<T>) -> Unit,
    ) {
        archive.lines(path).use { lines ->
            val batch = ArrayList<T>(CHUNK)
            while (true) {
                val line = lines.next() ?: break
                val json = LexpackArchive.parse(line, path, lines.number)
                batch += LexpackArchive.record(path, lines.number) { parse(json) }
                if (batch.size == CHUNK) {
                    context.ensureActive()
                    save(batch.toList())
                    batch.clear()
                }
            }
            context.ensureActive()
            if (batch.isNotEmpty()) save(batch)
        }
    }

    private fun json(values: List<String>) = Json.encodeToString(ListSerializer(String.serializer()), values)

    private fun text(jsonList: String) =
        Json.decodeFromString(ListSerializer(String.serializer()), jsonList).joinToString(" ")

    private companion object {
        const val CHUNK = 500
        const val SPARE_BYTES = 16L * 1024 * 1024
        const val PACKAGE = "package"
        const val REFERENCE = "reference"
        val CHECKED = setOf("checked", "eligible")
    }
}
