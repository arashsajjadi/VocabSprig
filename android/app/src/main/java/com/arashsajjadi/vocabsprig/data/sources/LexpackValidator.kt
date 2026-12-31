package com.arashsajjadi.vocabsprig.data.sources

import com.arashsajjadi.vocabsprig.exercises.ExercisePayload
import com.arashsajjadi.vocabsprig.exercises.ExerciseType
import java.io.File
import java.security.MessageDigest
import java.util.Locale

/** A catalogue word a package may link to by ID instead of copying it. */
data class CatalogueWord(val lemma: String, val pos: String?)

/** What a validated package holds, shown to the learner before anything is written. */
data class PackSummary(
    val manifest: PackManifest,
    val manifestSha256: String,
    val sources: List<PackSource>,
    val collections: List<PackCollection>,
    val entries: Int,
    val exercises: Int,
    /** Pack sense ids that are catalogue words; the collection links to the catalogue instead. */
    val linkedSenses: Set<String>,
    /** Pack sense ids with checked questions for both recognition and recall. */
    val practisableSenses: Set<String>,
    val expandedBytes: Long,
    val mediaFiles: Int,
    val official: Boolean,
)

/**
 * Checks everything in a package before anything is installed: digests, licences and rights, every record,
 * references, counts and that sentences kept for later checks are not used for practice. Record problems
 * are collected so an author can fix them in one pass; the package is still refused as a whole.
 */
class LexpackValidator(
    private val policy: FormatPolicy = FormatPolicy(),
    private val catalogue: Map<String, CatalogueWord> = emptyMap(),
    private val trust: TrustList = TrustList.EMPTY,
) {
    private class SenseInfo(val lemma: String, val linked: Boolean, val checked: Boolean)

    fun validate(file: File, checkpoint: () -> Unit = {}, progress: (Float) -> Unit = {}): PackSummary =
        LexpackArchive.open(file, policy).use { archive -> check(archive, checkpoint, progress) }

    private fun check(archive: LexpackArchive, checkpoint: () -> Unit, progress: (Float) -> Unit): PackSummary {
        val manifest = archive.manifest
        verifyMembers(archive, checkpoint) { progress(it * 0.4f) }

        val sources = archive.json(LexpackArchive.SOURCES).let { json ->
            LexpackArchive.record(LexpackArchive.SOURCES, null) { PackRecords.sources(json) }
        }
        checkRights(archive, manifest, sources)
        val sourceIds = sources.map { it.id }.toSet()
        val collections = archive.json(LexpackArchive.COLLECTIONS).let { json ->
            LexpackArchive.record(LexpackArchive.COLLECTIONS, null) { PackRecords.collections(json, policy) }
        }

        val problems = ArrayList<PackProblem>()
        val senses = HashMap<String, SenseInfo>()
        val evaluation = HashMap<String, Int>()
        val taught = HashMap<String, Int>()

        readRecords(archive, LexpackArchive.ENTRIES, problems, checkpoint, progress, 0.4f, 0.65f) { line, json ->
            val entry = PackRecords.entry(json)
            if (entry.senseId in senses) throw FieldProblem(PackError.DUPLICATE_ID, "sense ${entry.senseId} appears twice")
            entry.sourceIds.firstOrNull { it !in sourceIds }?.let {
                throw FieldProblem(PackError.BROKEN_REFERENCE, "provenance names unknown source $it")
            }
            val word = catalogue[entry.senseId]
            if (word != null && (Terms.lookupKey(word.lemma) != Terms.lookupKey(entry.lemma) || word.pos != entry.pos)) {
                throw FieldProblem(PackError.CATALOGUE_CONFLICT, "${entry.senseId} is \"${word.lemma}\" in the catalogue")
            }
            senses[entry.senseId] = SenseInfo(entry.lemma, word != null, entry.quality in CHECKED)
            entry.examples.forEach { example ->
                val key = Terms.sentenceKey(example.text)
                if (example.role == "evaluation") evaluation.putIfAbsent(key, line) else taught.putIfAbsent(key, line)
            }
        }
        (evaluation.keys intersect taught.keys).forEach { key ->
            problems += PackProblem(
                PackError.HELD_OUT_LEAK, "a later-check sentence is also a study or practice sentence",
                LexpackArchive.ENTRIES, taught.getValue(key),
            )
        }
        val entries = senses.size
        if (problems.isEmpty() && entries != manifest.entries) {
            problems += PackProblem(PackError.COUNT_MISMATCH, "$entries entries, manifest says ${manifest.entries}", LexpackArchive.ENTRIES)
        }

        val exerciseIds = HashSet<String>()
        val types = HashMap<String, MutableSet<ExerciseType>>()
        readRecords(archive, LexpackArchive.EXERCISES, problems, checkpoint, progress, 0.65f, 0.95f) { _, json ->
            val exercise = PackRecords.exercise(json)
            if (!exerciseIds.add(exercise.id)) throw FieldProblem(PackError.DUPLICATE_ID, "exercise ${exercise.id} appears twice")
            exercise.senseIds.firstOrNull { it !in senses }?.let {
                throw FieldProblem(PackError.BROKEN_REFERENCE, "${exercise.id} refers to unknown sense $it")
            }
            if (exercise.purpose == "practice" && sentences(exercise.payload).any { Terms.sentenceKey(it) in evaluation }) {
                throw FieldProblem(PackError.HELD_OUT_LEAK, "${exercise.id} practises a later-check sentence")
            }
            if (exercise.quality in CHECKED) {
                exercise.senseIds.forEach { types.getOrPut(it) { mutableSetOf() }.add(exercise.type) }
            }
        }
        if (problems.isEmpty() && exerciseIds.size != manifest.exercises) {
            problems += PackProblem(
                PackError.COUNT_MISMATCH, "${exerciseIds.size} exercises, manifest says ${manifest.exercises}", LexpackArchive.EXERCISES,
            )
        }

        for (collection in collections) {
            val missing = collection.items.firstOrNull { it.senseId !in senses && it.senseId !in catalogue }
            if (missing != null) {
                problems += PackProblem(
                    PackError.BROKEN_REFERENCE, "collection ${collection.id} lists unknown sense ${missing.senseId}",
                    LexpackArchive.COLLECTIONS,
                )
            }
        }
        if (problems.isNotEmpty()) throw PackRejected(problems)
        progress(1f)

        val practisable = senses.filterValues { it.checked && !it.linked }.keys.filter { id ->
            val available = types[id].orEmpty()
            ExerciseType.MEANING_IN_CONTEXT in available &&
                (ExerciseType.DEFINITION_RECALL in available || ExerciseType.CLOZE in available)
        }.toSet()
        return PackSummary(
            manifest = manifest,
            manifestSha256 = archive.manifestSha256,
            sources = sources,
            collections = collections,
            entries = entries,
            exercises = exerciseIds.size,
            linkedSenses = senses.filterValues { it.linked }.keys.toSet(),
            practisableSenses = practisable,
            expandedBytes = archive.expandedBytes,
            mediaFiles = archive.paths.count { it.startsWith(LexpackArchive.MEDIA) },
            official = trust.isOfficial(manifest.packageId, manifest.revision, archive.manifestSha256),
        )
    }

    /** Sizes, SHA-256 digests and content checks for every listed member. */
    private fun verifyMembers(archive: LexpackArchive, checkpoint: () -> Unit, progress: (Float) -> Unit) {
        val total = archive.expandedBytes.coerceAtLeast(1)
        var seen = 0L
        for (member in archive.manifest.members) {
            val path = member.path
            if (archive.size(path) != member.bytes) {
                throw PackRejected(PackError.SIZE_MISMATCH, "${archive.size(path)} bytes, manifest says ${member.bytes}", path)
            }
            val digest = MessageDigest.getInstance("SHA-256")
            val head = ByteArray(HEAD)
            var headSize = 0
            archive.stream(path).use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    checkpoint()
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                    if (headSize < HEAD) {
                        val copy = minOf(count, HEAD - headSize)
                        System.arraycopy(buffer, 0, head, headSize, copy)
                        headSize += copy
                    }
                    seen += count
                    progress(seen.toFloat() / total)
                }
            }
            if (with(LexpackArchive) { digest.digest().hex() } != member.sha256) {
                throw PackRejected(PackError.DIGEST_MISMATCH, "content differs from the manifest", path)
            }
            checkContent(archive, path, head.copyOf(headSize))
        }
    }

    private fun checkContent(archive: LexpackArchive, path: String, head: ByteArray) {
        fun starts(vararg bytes: Int, at: Int = 0) =
            head.size >= at + bytes.size && bytes.indices.all { head[at + it] == bytes[it].toByte() }
        fun startsText(text: String, at: Int = 0) = starts(*IntArray(text.length) { text[it].code }, at = at)

        val archived = starts(0x50, 0x4B, 0x03, 0x04) || starts(0x50, 0x4B, 0x05, 0x06) || starts(0x1F, 0x8B) ||
            startsText("7z") && starts(0xBC, 0xAF, at = 2) || startsText("Rar!") || starts(0xFD, 0x37, 0x7A, 0x58, 0x5A) ||
            startsText("BZh") || starts(0x28, 0xB5, 0x2F, 0xFD) || startsText("ustar", at = 257)
        if (archived) throw PackRejected(PackError.NESTED_ARCHIVE, "the file is itself an archive", path)

        val text = String(head, Charsets.ISO_8859_1).removePrefix("\u00EF\u00BB\u00BF").trimStart().lowercase(Locale.ROOT)
        if (starts(0x7F, 0x45, 0x4C, 0x46) || startsText("MZ") || startsText("dex\n") || text.startsWith("#!") ||
            text.startsWith("<script") || text.startsWith("<?php")
        ) {
            throw PackRejected(PackError.SCRIPT, "the file is a program or script", path)
        }

        if (path.startsWith(LexpackArchive.LICENSES)) {
            val content = archive.text(path)
            if (content.any { it == '\u0000' }) throw PackRejected(PackError.UNEXPECTED_MEMBER, "a licence must be plain text", path)
        }
        if (path.startsWith(LexpackArchive.MEDIA)) {
            val matches = when (path.substringAfterLast('.').lowercase(Locale.ROOT)) {
                "png" -> starts(0x89, 0x50, 0x4E, 0x47)
                "jpg", "jpeg" -> starts(0xFF, 0xD8, 0xFF)
                "webp" -> startsText("RIFF") && startsText("WEBP", at = 8)
                "wav" -> startsText("RIFF") && startsText("WAVE", at = 8)
                "ogg" -> startsText("OggS")
                "mp3" -> startsText("ID3") || (head.size >= 2 && head[0] == 0xFF.toByte() && head[1].toInt() and 0xE0 == 0xE0)
                else -> false
            }
            if (!matches) throw PackRejected(PackError.UNEXPECTED_MEMBER, "the content does not match the file type", path)
        }
    }

    /** Every sentence a question would show, play or ask the learner to produce, with gaps filled in. */
    private fun sentences(payload: ExercisePayload): List<String> {
        val answers = payload.accepted + listOfNotNull(payload.correct?.let { payload.options.getOrNull(it) })
        val text = listOfNotNull(payload.text, payload.audio)
        val filled = text.filter { Terms.GAP in it }.flatMap { gap -> answers.map { gap.replace(Terms.GAP, it) } }
        val built = payload.orders.map { order -> order.joinToString(" ") { payload.parts[it] } }
        return text + filled + built + payload.accepted + listOfNotNull(payload.reference)
    }

    private fun checkRights(archive: LexpackArchive, manifest: PackManifest, sources: List<PackSource>) {
        val byId = sources.associateBy { it.id }
        if (manifest.rightsRecord !in byId) {
            throw PackRejected(PackError.BROKEN_REFERENCE, "rights_record ${manifest.rightsRecord} is not a source", LexpackArchive.MANIFEST)
        }
        for (source in sources.filter { it.classification != PackSource.USER_SUPPLIED }) {
            val licence = source.licenseFile
            if (licence == null || !licence.startsWith(LexpackArchive.LICENSES) || licence !in archive.paths) {
                throw PackRejected(PackError.RIGHTS_REFUSED, "${source.id} has no licence text under LICENSES/", LexpackArchive.SOURCES)
            }
        }
    }

    /** Runs [accept] for each JSONL record, collecting record problems up to [MAX_PROBLEMS]. */
    private fun readRecords(
        archive: LexpackArchive,
        path: String,
        problems: MutableList<PackProblem>,
        checkpoint: () -> Unit,
        progress: (Float) -> Unit,
        from: Float,
        to: Float,
        accept: (Int, kotlinx.serialization.json.JsonObject) -> Unit,
    ) {
        val total = archive.size(path).coerceAtLeast(1)
        var read = 0L
        archive.lines(path).use { lines ->
            while (true) {
                checkpoint()
                val text = lines.next() ?: break
                read += text.length + 1
                progress(from + (to - from) * (read.toFloat() / total).coerceAtMost(1f))
                try {
                    val json = LexpackArchive.parse(text, path, lines.number)
                    accept(lines.number, json)
                } catch (e: PackRejected) {
                    problems += e.problems
                } catch (e: FieldProblem) {
                    problems += PackProblem(e.error, e.message.orEmpty(), path, lines.number)
                }
                if (problems.size >= MAX_PROBLEMS) throw PackRejected(problems)
            }
        }
    }

    private companion object {
        const val HEAD = 512
        const val MAX_PROBLEMS = 50
        val CHECKED = setOf("checked", "eligible")
    }
}
