package com.arashsajjadi.vocabsprig.data.sources

import com.arashsajjadi.vocabsprig.exercises.ExercisePayload
import com.arashsajjadi.vocabsprig.exercises.ExerciseType
import com.arashsajjadi.vocabsprig.exercises.Interaction
import kotlinx.serialization.json.JsonObject

/*
 * The records inside a package, parsed field by field. dataset-builder/schemas describes the same contract
 * for authors; this parser is what decides.
 */

data class PackMember(val path: String, val bytes: Long, val sha256: String)

data class PackManifest(
    val packageId: String,
    val revision: String,
    val title: String,
    val locale: String,
    val entries: Int,
    val exercises: Int,
    val rightsRecord: String,
    val members: List<PackMember>,
)

data class PackSource(
    val id: String,
    val title: String,
    val license: String,
    val classification: String,
    val attribution: String?,
    val licenseFile: String?,
) {
    /** Text the learner sees next to words from this source. */
    val credit: String? get() = license.takeIf { classification != USER_SUPPLIED }

    companion object {
        const val USER_SUPPLIED = "user supplied locally"
        val ALLOWED = setOf("bundle", "separate licensed supplement", USER_SUPPLIED)
        val REFUSED = setOf("reference only", "exclude")
    }
}

data class PackExample(val role: String, val text: String)

data class PackEntry(
    val senseId: String,
    val lexemeId: String,
    val revision: Int,
    val lemma: String,
    val kind: String,
    val pos: String,
    val definition: String,
    val forms: List<String>,
    val variants: List<String>,
    val topics: List<String>,
    val register: String?,
    val usageNote: String?,
    val collocations: List<String>,
    val examples: List<PackExample>,
    val sourceIds: List<String>,
    val quality: String,
)

data class PackExercise(
    val id: String,
    val revision: Int,
    val senseIds: List<String>,
    val type: ExerciseType,
    val purpose: String,
    val family: String?,
    val payload: ExercisePayload,
    val quality: String,
)

data class PackCollectionItem(val senseId: String, val chapter: String?, val line: Int?)

data class PackCollection(val id: String, val title: String, val description: String?, val items: List<PackCollectionItem>)

/** Exercise type names used in packages, one for each mode. */
object PackTypes {
    val byName: Map<String, ExerciseType> = mapOf(
        "word_recognition" to ExerciseType.WORD_RECOGNITION,
        "meaning_in_context" to ExerciseType.MEANING_IN_CONTEXT,
        "definition_recall" to ExerciseType.DEFINITION_RECALL,
        "matching" to ExerciseType.MATCHING,
        "word_formation" to ExerciseType.WORD_FORMATION,
        "cloze" to ExerciseType.CLOZE,
        "sentence_builder" to ExerciseType.SENTENCE_BUILDING,
        "error_correction" to ExerciseType.ERROR_CORRECTION,
        "paraphrase" to ExerciseType.PARAPHRASE,
        "collocation" to ExerciseType.COLLOCATION,
        "dictation" to ExerciseType.DICTATION,
        "listen_and_choose" to ExerciseType.LISTEN_AND_CHOOSE,
        "listen_and_complete" to ExerciseType.LISTEN_AND_COMPLETE,
        "listen_and_summarise" to ExerciseType.LISTEN_AND_SUMMARISE,
        "reading_comprehension" to ExerciseType.READING_COMPREHENSION,
        "infer_meaning" to ExerciseType.INFER_MEANING,
        "read_aloud" to ExerciseType.READ_ALOUD,
        "repeat_after_model" to ExerciseType.REPEAT_AFTER_MODEL,
        "shadowing" to ExerciseType.SHADOWING,
        "minimal_pairs" to ExerciseType.MINIMAL_PAIRS,
        "original_sentence" to ExerciseType.ORIGINAL_SENTENCE,
        "spoken_sentence" to ExerciseType.SPOKEN_SENTENCE,
        "situational_response" to ExerciseType.SITUATIONAL_RESPONSE,
        "conversation" to ExerciseType.CONVERSATION,
        "paragraph" to ExerciseType.PARAGRAPH,
        "presentation" to ExerciseType.PRESENTATION,
        "delayed_recall" to ExerciseType.DELAYED_RECALL,
        "word_choice" to ExerciseType.WORD_CHOICE,
    )
}

object PackRecords {
    private val ID = Regex("[^\\s\\p{C}]{1,128}")
    private val SLUG = Regex("[a-z0-9_]{1,40}")
    private val SHA256 = Regex("[0-9a-f]{64}")
    private val UUID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    private val REVISION = Regex("[0-9A-Za-z][0-9A-Za-z.+_-]{0,39}")
    private val LOCALE = Regex("en(-[A-Za-z0-9]{2,8})*")

    val PARTS_OF_SPEECH = setOf(
        "noun", "verb", "adjective", "adverb", "preposition", "conjunction", "determiner", "pronoun",
        "interjection", "phrase", "phrasal verb", "idiom", "expression", "frame",
    )
    val KINDS = setOf("word", "phrase", "collocation", "phrasal_verb", "idiom", "expression", "frame")
    private val REGISTERS = setOf("formal", "neutral", "informal")
    private val ROLES = setOf("study", "practice", "evaluation")
    private val PURPOSES = setOf("practice", "assessment", "verification")
    private val QUALITY = setOf("raw", "normalised", "draft", "checked", "eligible")
    private val SKILLS = setOf(
        "listening", "reading", "usage", "collocation", "spelling", "word_formation", "pronunciation", "register",
    )
    private val CEFR = setOf("A1", "A2", "B1", "B2", "C1", "C2")

    fun manifest(json: JsonObject, policy: FormatPolicy): PackManifest {
        val f = Fields(json)
        if (f.text("format", 80) != PackFormat.NAME) f.fail("format", "is not ${PackFormat.NAME}", PackError.NOT_A_PACKAGE)
        if (f.int("schema", 0..Int.MAX_VALUE) != PackFormat.SCHEMA) {
            f.fail("schema", "is not supported", PackError.UNSUPPORTED_VERSION)
        }
        val unknown = f.strings("required_features", 50, 80).filter { it !in PackFormat.KNOWN_FEATURES }
        if (unknown.isNotEmpty()) f.fail("required_features", "needs ${unknown.joinToString()}", PackError.UNKNOWN_FEATURE)
        f.strings("optional_features", 50, 80)
        val range = f.obj("app_schema")
        val min = range.int("min", 1..10_000)
        val max = range.int("max", 1..10_000)
        range.done()
        if (min > max || PackFormat.APP_SCHEMA !in min..max) {
            f.fail("app_schema", "$min to $max does not include ${PackFormat.APP_SCHEMA}", PackError.UNSUPPORTED_VERSION)
        }
        val packageId = f.text("package_id", 36)
        if (!UUID.matches(packageId)) f.fail("package_id", "is not a UUID")
        val revision = f.text("revision", 40)
        if (!REVISION.matches(revision)) f.fail("revision", "is not a revision string")
        val locale = f.text("locale", 20)
        if (!LOCALE.matches(locale)) f.fail("locale", "is not an English locale", PackError.UNSUPPORTED_VERSION)
        val title = f.text("title", 120)
        val counts = f.obj("counts")
        val entries = counts.int("entries", 0..policy.maxEntries)
        val exercises = counts.int("exercises", 0..policy.maxExercises)
        counts.done()
        val rights = id(f, "rights_record")
        val members = f.objects("members", policy.maxMembers, required = true).map { m ->
            val path = m.text("path", 200)
            val bytes = m.long("bytes", 0..policy.maxExpandedBytes)
            val sha = m.text("sha256", 64)
            if (!SHA256.matches(sha)) m.fail("sha256", "is not a lower-case SHA-256")
            m.done()
            PackMember(path, bytes, sha)
        }
        if (members.distinctBy { it.path }.size != members.size) f.fail("members", "lists a file twice", PackError.DUPLICATE_MEMBER)
        f.done()
        return PackManifest(packageId, revision, title, locale, entries, exercises, rights, members)
    }

    fun sources(json: JsonObject): List<PackSource> {
        val f = Fields(json)
        if (f.int("schema", 0..Int.MAX_VALUE) != 1) f.fail("schema", "is not supported", PackError.UNSUPPORTED_VERSION)
        val sources = f.objects("sources", 1000, required = true).map { s ->
            val sourceId = id(s, "id")
            val title = s.text("title", 200)
            val license = s.text("license", 100)
            val classification = s.text("classification", 60)
            if (classification in PackSource.REFUSED) {
                s.fail("classification", "\"$classification\" may not be redistributed", PackError.RIGHTS_REFUSED)
            }
            if (classification !in PackSource.ALLOWED) s.fail("classification", "is unknown")
            s.optText("url", 500)
            s.optText("revision", 80)
            s.optText("accessed", 40)
            val attribution = s.optText("attribution", 1000)
            val licenseFile = s.optText("license_file", 200)
            s.optText("changes", 2000)
            s.done()
            PackSource(sourceId, title, license, classification, attribution, licenseFile)
        }
        f.done()
        if (sources.distinctBy { it.id }.size != sources.size) {
            throw FieldProblem(PackError.DUPLICATE_ID, "a source id is used twice")
        }
        return sources
    }

    fun entry(json: JsonObject): PackEntry {
        val f = Fields(json)
        schemaOne(f)
        val senseId = id(f, "sense_id")
        val lexemeId = id(f, "lexeme_id")
        val revision = f.int("revision", 1..1_000_000)
        val lemma = Terms.clean(f.text("lemma", 120))
        val kind = f.oneOf("kind", KINDS)
        val pos = f.oneOf("pos", PARTS_OF_SPEECH)
        val definition = f.text("definition", 1000)
        val forms = f.strings("forms", 60, 120)
        val variants = f.strings("variants", 30, 120)
        val topics = f.strings("topics", 12, 40).also { list ->
            if (!list.all(SLUG::matches)) f.fail("topics", "must be short lower-case names")
        }
        f.strings("functions", 12, 40)
        val register = f.optText("register", 20)?.also { if (it !in REGISTERS) f.fail("register", "is unknown") }
        val usageNote = f.optText("usage_note", 600)
        f.optText("cefr", 2)?.let { if (it !in CEFR) f.fail("cefr", "is not A1 to C2") }
        f.objects("difficulty_evidence", 50).forEach { evidence ->
            evidence.text("measure", 80)
            evidence.text("unit", 80)
            evidence.number("value")
            id(evidence, "source")
            listOf("scope", "population", "modality", "note").forEach { evidence.optText(it, 300) }
            evidence.done()
        }
        val collocations = f.strings("collocations", 30, 200)
        val examples = f.objects("examples", 20).map { e ->
            val role = e.oneOf("role", ROLES)
            val text = e.text("text", 1000)
            e.done()
            PackExample(role, text)
        }
        val sourceIds = f.objects("provenance", 20, required = true).map { p ->
            val source = id(p, "source")
            p.text("field", 60)
            p.done()
            source
        }
        val quality = f.oneOf("quality", QUALITY)
        f.done()
        return PackEntry(
            senseId, lexemeId, revision, lemma, kind, pos, definition, forms, variants, topics, register,
            usageNote, collocations, examples, sourceIds.distinct(), quality,
        )
    }

    fun exercise(json: JsonObject): PackExercise {
        val f = Fields(json)
        schemaOne(f)
        val exerciseId = id(f, "id")
        val revision = f.int("revision", 1..1_000_000)
        val senseIds = f.strings("sense_ids", 20, 128, required = true)
        if (!senseIds.all(ID::matches)) f.fail("sense_ids", "has an invalid id")
        val typeName = f.text("type", 40)
        val type = PackTypes.byName[typeName] ?: f.fail("type", "\"$typeName\" is not an exercise type")
        val purpose = f.oneOf("purpose", PURPOSES)
        val family = f.optText("family", 128)
        val prompt = f.text("prompt", 1000, multiline = true)
        val title = f.optText("title", 200)
        val text = f.optText("text", 6000, multiline = true)
        val options = f.strings("options", 8, 1000)
        val correct = f.optInt("correct", 0..7)
        val accepted = f.strings("accepted", 20, 1000)
        val parts = f.objects("parts", 20).map { part ->
            val partId = part.text("id", 40)
            val value = part.text("text", 300)
            part.done()
            partId to value
        }
        val orders = f.stringLists("accepted_orders", 20, 20, 40)
        val unchanged = f.bool("unchanged")
        val hint = f.optText("hint", 200)
        val audio = f.optText("audio", 6000, multiline = true)
        val term = f.optText("term", 120)
        val definition = f.optText("definition", 1000)
        val reference = f.optText("reference", 1000, multiline = true)
        val points = f.strings("points", 10, 300)
        val feedback = f.optText("feedback", 2000, multiline = true)
        val skill = f.optText("skill", 20)?.also { if (it !in SKILLS) f.fail("skill", "is unknown") }
        val quality = f.oneOf("quality", QUALITY)
        f.done()

        fun broken(message: String): Nothing =
            throw FieldProblem(PackError.INVALID_EXERCISE, "$exerciseId: $message")

        val partIds = parts.map { it.first }
        if (partIds.distinct().size != partIds.size) broken("a part id is used twice")
        val orderIndices = orders.map { order ->
            if (order.sorted() != partIds.sorted()) broken("every accepted order must use each part once")
            order.map { partIds.indexOf(it) }
        }
        val answer = correct?.let { options.getOrNull(it) ?: broken("the correct option does not exist") }
        if (options.map { Terms.lookupKey(it) }.distinct().size != options.size) broken("two options are the same")
        when (type.interaction) {
            Interaction.CHOICE -> if (options.size < 2 || answer == null) broken("needs options and a correct one")
            Interaction.TYPED -> {
                if (accepted.isEmpty()) broken("needs an accepted answer")
                if (answer != null && accepted.none { Terms.lookupKey(it) == Terms.lookupKey(answer) }) {
                    broken("the correct option is not an accepted answer")
                }
            }
            Interaction.ORDER -> if (parts.size < 2 || orderIndices.isEmpty()) broken("needs parts and an accepted order")
            Interaction.MATCH -> if (term == null || definition == null) broken("needs a term and a definition")
            Interaction.CORRECTION -> if (text == null || (!unchanged && accepted.isEmpty())) broken("needs a sentence and a correction")
            Interaction.DICTATION -> if (audio == null || accepted.isEmpty()) broken("needs audio text and the expected sentence")
            Interaction.WRITE, Interaction.SPEAK, Interaction.DIALOGUE -> Unit
        }
        if (type in NEEDS_AUDIO && audio == null) broken("needs text to speak")
        if (type in NEEDS_GAP && text?.contains(Terms.GAP) != true) broken("the sentence needs a gap marked _____")
        val shown = when {
            type in TYPED_WITH_SHOWN_ANSWER -> listOfNotNull(text, prompt)
            type == ExerciseType.LISTEN_AND_COMPLETE -> listOfNotNull(text)
            else -> emptyList()
        }
        val secrets = if (type == ExerciseType.COLLOCATION) listOfNotNull(answer) else accepted
        if (shown.any { display -> secrets.any { Terms.containsWord(display, it) } }) broken("the question shows its answer")

        return PackExercise(
            exerciseId, revision, senseIds.distinct(), type, purpose, family,
            ExercisePayload(
                prompt = prompt, title = title, text = text, options = options, correct = correct,
                explanation = feedback, targets = senseIds.distinct(), accepted = accepted, hint = hint,
                audio = audio, term = term, definition = definition, parts = parts.map { it.second },
                orders = orderIndices, unchanged = unchanged, reference = reference, points = points,
                skill = skill,
            ),
            quality,
        )
    }

    fun collections(json: JsonObject, policy: FormatPolicy): List<PackCollection> {
        val f = Fields(json)
        if (f.int("schema", 0..Int.MAX_VALUE) != 1) f.fail("schema", "is not supported", PackError.UNSUPPORTED_VERSION)
        var total = 0
        val collections = f.objects("collections", 1000).map { c ->
            val collectionId = id(c, "id")
            val title = c.text("title", 120)
            val description = c.optText("description", 500)
            val items = c.objects("items", policy.maxCollectionItems).map { i ->
                val sense = id(i, "sense_id")
                val chapter = i.optText("chapter", 120)
                val line = i.optInt("line", 0..10_000_000)
                i.done()
                PackCollectionItem(sense, chapter, line)
            }
            c.done()
            total += items.size
            if (total > policy.maxCollectionItems) c.fail("items", "lists more words than allowed")
            PackCollection(collectionId, title, description, items)
        }
        f.done()
        if (collections.distinctBy { it.id }.size != collections.size) {
            throw FieldProblem(PackError.DUPLICATE_ID, "a collection id is used twice")
        }
        return collections
    }

    private fun schemaOne(f: Fields) {
        if (f.int("schema", 0..Int.MAX_VALUE) != 1) f.fail("schema", "is not supported", PackError.UNSUPPORTED_VERSION)
    }

    private fun id(f: Fields, name: String): String {
        val value = f.text(name, 128)
        if (!ID.matches(value)) f.fail(name, "may not contain spaces or control characters")
        return value
    }

    private val NEEDS_AUDIO = setOf(
        ExerciseType.LISTEN_AND_CHOOSE, ExerciseType.LISTEN_AND_COMPLETE, ExerciseType.MINIMAL_PAIRS,
    )
    private val NEEDS_GAP = setOf(ExerciseType.CLOZE, ExerciseType.DELAYED_RECALL)
    private val TYPED_WITH_SHOWN_ANSWER = setOf(
        ExerciseType.DEFINITION_RECALL, ExerciseType.WORD_FORMATION, ExerciseType.CLOZE,
        ExerciseType.DELAYED_RECALL, ExerciseType.COLLOCATION,
    )
}
