package com.arashsajjadi.vocabsprig.data.content

import android.content.Context
import com.arashsajjadi.vocabsprig.data.learner.LearnerDao
import com.arashsajjadi.vocabsprig.data.learner.OverlayExerciseEntity
import com.arashsajjadi.vocabsprig.data.learner.OverlaySenseEntity
import com.arashsajjadi.vocabsprig.data.learner.SourceDao
import com.arashsajjadi.vocabsprig.data.sources.SourceIds
import com.arashsajjadi.vocabsprig.data.sources.Terms
import com.arashsajjadi.vocabsprig.exercises.Exercise
import com.arashsajjadi.vocabsprig.exercises.ExercisePayload
import com.arashsajjadi.vocabsprig.exercises.ExerciseType
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.Material
import com.arashsajjadi.vocabsprig.learning.SenseCandidate
import com.arashsajjadi.vocabsprig.learning.TaskTag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** A page the profile's provider publishes besides its test description. */
@Serializable
data class ProfileLink(val title: String, val url: String)

/** One meaning, from the packaged catalogue or the learner's own overlay. */
data class Sense(
    val id: String,
    val revision: Int,
    val lemma: String,
    val pos: String?,
    val kind: String,
    val definition: String?,
    val usageNote: String?,
    val register: String?,
    val band: Int?,
    val ipa: String?,
    val arpabet: String?,
    val forms: List<String>,
    val variants: List<String>,
    /** True for personal or package entries, which are shown with their source label. */
    val overlay: Boolean,
    val sourceLabel: String?,
    /** False for unreviewed entries and reference-only package words, which lessons never test. */
    val practisable: Boolean = true,
)

data class SenseDetail(
    val sense: Sense,
    val studyExamples: List<String>,
    val collocations: List<String>,
    val topics: List<TopicEntity>,
    val synonyms: List<String>,
)

/**
 * Read access to the catalogue with the learner's personal overlay merged in. The database is installed on
 * first use, off the main thread.
 */
class ContentRepository(
    private val context: Context,
    private val learnerDao: LearnerDao,
    /** Personal and package collections, and search over them. */
    private val sourceDao: SourceDao? = null,
) {
    private val lock = Mutex()
    private var installed: ContentDatabase? = null

    suspend fun database(): ContentDatabase = installed ?: lock.withLock {
        installed ?: withContext(Dispatchers.IO) {
            val version = context.assets.open(ContentDatabase.VERSION_PATH).bufferedReader().use { it.readText().trim() }
            ContentInstaller.open(context, version = version)
        }.also { installed = it }
    }

    private suspend fun dao() = database().dao()

    suspend fun sense(id: String): Sense? {
        learnerDao.overlaySense(id)?.let { return it.toSense() }
        val resolved = dao().alias(id) ?: id
        return dao().sense(resolved)?.toSense()
    }

    /**
     * Every sense a word could mean: catalogue headwords and inflections, then the learner's own and package
     * words. Reference-only package words are offered only when nothing else matches.
     */
    suspend fun matches(term: String): List<Sense> {
        val key = Terms.lookupKey(term)
        val public = dao().sensesByForm(key).map { it.toSense() }
        val overlay = learnerDao.overlayByLookup(key).map { it.toSense() }
        val (reference, usable) = overlay.partition { it.id.startsWith(SourceIds.PACKAGE_PREFIX) && !it.practisable }
        return (public + usable).ifEmpty { reference }
    }

    suspend fun senses(ids: List<String>): Map<String, Sense> {
        if (ids.isEmpty()) return emptyMap()
        val public = ids.chunked(500).flatMap { dao().senses(it) }.associate { it.id to it.toSense() }
        val overlay = ids.chunked(500).flatMap { learnerDao.overlaySenses(it) }.associate { it.id to it.toSense() }
        return public + overlay
    }

    suspend fun detail(id: String): SenseDetail? {
        val overlay = learnerDao.overlaySense(id)
        if (overlay != null) {
            val known = dao().topics().associateBy { it.id }
            return SenseDetail(
                overlay.toSense(), strings(overlay.examples), strings(overlay.collocations),
                strings(overlay.topics).mapNotNull(known::get), emptyList(),
            )
        }
        val sense = sense(id) ?: return null
        val dao = dao()
        val topics = dao.topicsOf(listOf(sense.id)).sortedByDescending { it.isPrimary }.map { it.topicId }
        val allTopics = dao.topics().associateBy { it.id }
        val synonyms = dao.relations(sense.id).filter { it.type == "synonym" }.mapNotNull { dao.sense(it.toSense)?.lemma }
        return SenseDetail(
            sense = sense,
            studyExamples = dao.examples(sense.id).filter { it.role == "study" }.map { it.text },
            // An idiom or set phrase is its own collocation, which tells the learner nothing.
            collocations = dao.collocations(sense.id).map { it.text }.filterNot { it.equals(sense.lemma, ignoreCase = true) },
            topics = topics.mapNotNull(allTopics::get),
            synonyms = synonyms,
        )
    }

    /** Other meanings of the same word, so one meaning is never taken for the whole word. */
    suspend fun otherMeanings(sense: Sense): List<Sense> =
        if (sense.overlay) emptyList() else dao().sensesByLemma(sense.lemma.lowercase()).filter { it.id != sense.id }.map { it.toSense() }

    suspend fun sourceOf(sense: Sense): SourceEntity? {
        if (sense.overlay) return null
        val row = dao().sense(sense.id) ?: return null
        return dao().source(row.sourceId)
    }

    suspend fun topics(): List<TopicEntity> = dao().topics()

    suspend fun profiles(): List<ProfileEntity> = dao().profiles()

    suspend fun profile(id: String): ProfileEntity? = dao().profile(id)

    suspend fun profileLinks(profileId: String): List<ProfileLink> = dao().meta("profile_links:$profileId")
        ?.let { Json.decodeFromString(ListSerializer(ProfileLink.serializer()), it) }.orEmpty()

    suspend fun sources(): List<SourceEntity> = dao().sources()

    /** The catalogue's collections, then the learner's lists and installed package collections. */
    suspend fun collections(): List<CollectionEntity> {
        val packaged = dao().collections()
        val taken = packaged.mapTo(mutableSetOf()) { it.id }
        val memberships = learnerDao.memberships().groupBy { it.collectionId }
        val items = sourceDao?.itemCounts().orEmpty().associate { it.collectionId to it.words }
        fun own(id: String, title: String, description: String?): CollectionEntity {
            val words = items[id] ?: memberships[id].orEmpty().distinctBy { it.ref }.size
            val count = if (words == 1) "1 word" else "$words words"
            return CollectionEntity(id, title, description ?: "Your list · $count", OWN_SOURCE, "1")
        }
        val sources = sourceDao?.sources().orEmpty().filter { it.collectionId !in taken }
        val listed = sources.mapTo(taken) { it.collectionId }
        // Lists that arrived by transfer have memberships but no local source row.
        val others = memberships.filterKeys { it !in listed }.map { (id, rows) -> own(id, rows.first().collectionTitle, null) }
        return packaged + sources.map { own(it.collectionId, it.title, it.description) } + others
    }

    suspend fun collectionSenseIds(collectionId: String): List<String> {
        val packaged = dao().collectionItems(collectionId).map { it.senseId }
        val installed = sourceDao?.items(collectionId).orEmpty().map { it.ref }
        val personal = learnerDao.memberships().filter { it.collectionId == collectionId }.sortedBy { it.position }.map { it.ref }
        return (packaged + installed + personal).distinct()
    }

    /** Words of a collection that lessons can teach; unreviewed and lookup-only words are left out. */
    suspend fun practisableCount(collectionId: String): Int =
        senses(collectionSenseIds(collectionId)).values.count { it.practisable }

    /** Catalogue ids with their headwords, so packages link to catalogue words instead of copying them. */
    suspend fun catalogueWords(): List<Sense> = dao().sensePage(Int.MAX_VALUE, 0).map { it.toSense() }

    /** Catalogue collections keep their authored order; learner sources keep the choice made for them. */
    suspend fun originalOrder(collectionId: String): Boolean = sourceDao?.source(collectionId)?.originalOrder ?: true

    /** Whether the list behind a lesson, chosen now or named by the goal, is studied in its own order. */
    suspend fun inOwnOrder(goal: GoalSpec, collectionId: String?): Boolean {
        val chosen = collectionId ?: goal.collectionIds.takeIf { it.isNotEmpty() }?.let { named ->
            val existing = collections().map { it.id }.toSet()
            named.firstOrNull { it in existing }
        }
        return chosen?.let { originalOrder(it) } ?: goal.originalOrder
    }

    /** Candidates for a goal: its chosen collections if any, otherwise the profile's senses. */
    suspend fun candidates(goal: GoalSpec, collectionId: String? = null): List<SenseCandidate> {
        // A goal may still name a list that has since been removed; a removed list is simply ignored.
        val existing = if (collectionId == null && goal.collectionIds.isNotEmpty()) collections().map { it.id }.toSet() else emptySet()
        val collections = collectionId?.let(::listOf) ?: goal.collectionIds.filter { it in existing }
        val dao = dao()
        val topics = dao.allSenseTopics().filter { it.isPrimary }.associate { it.senseId to it.topicId }
        val profile = dao.candidates(goal.profileId).associateBy { it.id }
        val related = mutableMapOf<String, MutableSet<String>>()
        for ((from, to) in dao.relatedPairs()) {
            related.getOrPut(from) { mutableSetOf() } += to
            related.getOrPut(to) { mutableSetOf() } += from
        }
        if (collections.isEmpty()) {
            return profile.values.map {
                SenseCandidate(it.id, it.band, it.relevance, it.sortKey, topics[it.id].orEmpty(), related[it.id].orEmpty())
            }
                .sortedBy { it.order }
        }
        val ordered = collections.flatMap { collectionSenseIds(it) }.distinct()
        val found = senses(ordered)
        val overlayTopics = ordered.filter { found[it]?.overlay == true }.chunked(500)
            .flatMap { learnerDao.overlaySenses(it) }
            .associate { it.id to strings(it.topics).firstOrNull().orEmpty() }
        return ordered.mapIndexedNotNull { index, id ->
            val sense = found[id]?.takeIf { it.practisable } ?: return@mapIndexedNotNull null
            SenseCandidate(
                id, sense.band, profile[id]?.relevance ?: 1, index, topics[id] ?: overlayTopics[id].orEmpty(),
                related[id].orEmpty(),
            )
        }
    }

    /** All packaged exercises for a sense, plus personal and package ones. */
    suspend fun screeningItems(): List<ScreeningRow> = dao().screeningItems()

    /** Words the learner added or imported themselves: they are material to study, never check questions. */
    suspend fun ownSenseIds(): Set<String> {
        val imported = sourceDao?.let { source -> source.itemCounts().flatMap { source.items(it.collectionId) } }.orEmpty()
        return (learnerDao.memberships().map { it.ref } + imported.map { it.ref }).toSet()
    }

    suspend fun exercisesFor(senseId: String): List<Exercise> =
        dao().exercisesForSense(senseId).mapNotNull { it.toExercise() } +
            learnerDao.overlayExercises(senseId).mapNotNull { it.toExercise() }

    suspend fun exercise(id: String): Exercise? =
        dao().exercise(id)?.toExercise() ?: learnerDao.overlayExercise(id)?.toExercise()

    suspend fun passage(id: String): PassageEntity? = dao().passage(id)

    /** Passages and production tasks whose target words overlap [senseIds]. */
    suspend fun materials(senseIds: Set<String>, profileId: String): List<Material> {
        val dao = dao()
        val kinds = dao.allPassages().associate { it.id to it.kind }
        // An exam passage belongs to its exam; other goals don't meet it in lessons.
        val passages = dao.passageExercises().filter { it.profileId == null || it.profileId == profileId }
            .mapNotNull { it.toExercise() }.groupBy { it.passageId!! }
            .map { (passageId, items) ->
                val questions = items.filter { it.type == ExerciseType.READING_COMPREHENSION || it.type == ExerciseType.INFER_MEANING }
                Material(
                    exerciseIds = questions.map { it.id },
                    targets = items.flatMapTo(mutableSetOf()) { it.payload.targets },
                    kind = if (kinds[passageId] == "listening") Material.Kind.LISTENING else Material.Kind.READING,
                    types = questions.map { it.type },
                )
            }
        val tasks = dao.productionTasks(profileId).mapNotNull { it.toExercise() }.map {
            Material(listOf(it.id), it.payload.targets.toSet(), Material.Kind.TASK, listOf(it.type))
        }
        return (passages + tasks).filter { material -> material.targets.any(senseIds::contains) && material.exerciseIds.isNotEmpty() }
    }

    suspend fun byType(type: ExerciseType): List<Exercise> =
        dao().exercisesByType(type.code, "practice", 1_000).mapNotNull { it.toExercise() }

    /** The summary tasks of listening passages. */
    suspend fun listeningSummaries(): List<Exercise> {
        val listening = dao().allPassages().filter { it.kind == "listening" }.mapTo(mutableSetOf()) { it.id }
        return byType(ExerciseType.LISTEN_AND_SUMMARISE).filter { it.passageId in listening }
    }

    /** The words each exam or communication task of [profileId] practises, in the profile's task order. */
    suspend fun taskWords(profileId: String): Map<String, Set<String>> {
        val items = (dao().productionTasks(profileId) + dao().profileExercises(profileId)).distinctBy { it.id }
        val words = items.mapNotNull { it.toExercise() }
            .mapNotNull { exercise -> exercise.payload.task?.let { it to exercise.payload.targets } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, targets) -> targets.flatten().toSet() }
        return inTaskOrder(profileId, words.filterValues { it.isNotEmpty() })
    }

    /** The practice written for each task of [profileId], in the profile's task order. */
    suspend fun examTasks(profileId: String): Map<String, List<Exercise>> =
        inTaskOrder(
            profileId,
            dao().profileExercises(profileId).mapNotNull { it.toExercise() }
                .filter { it.payload.task != null }.groupBy { it.payload.task!! },
        )

    /** A profile's tasks under the skill each one uses, in the profile's order. */
    suspend fun examTasksBySkill(profileId: String): List<Pair<TaskTag, List<String>>> {
        val skills = mutableMapOf<String, TaskTag>()
        dao().profileExercises(profileId).forEach { entity ->
            val exercise = entity.toExercise() ?: return@forEach
            val task = exercise.payload.task ?: return@forEach
            val skill = TaskTag.of(exercise.type, entity.modality, exercise.payload.skill) ?: TaskTag.WORDS
            skills.putIfAbsent(task, skill)
        }
        val ordered = inTaskOrder(profileId, skills)
        return TaskTag.entries.mapNotNull { tag ->
            ordered.filterValues { it == tag }.keys.toList().takeIf { it.isNotEmpty() }?.let { tag to it }
        }
    }

    /** Exam practice of every profile, grouped by the kind of task, for a custom goal. */
    suspend fun taggedItems(tags: Collection<TaskTag>): Map<TaskTag, List<Exercise>> {
        val wanted = tags.toSet()
        return dao().allProfileExercises().mapNotNull { entity ->
            val exercise = entity.toExercise() ?: return@mapNotNull null
            val tag = TaskTag.of(exercise.type, entity.modality, exercise.payload.skill)
            tag?.takeIf { it in wanted }?.let { it to exercise }
        }.groupBy({ it.first }, { it.second })
    }

    private suspend fun <T> inTaskOrder(profileId: String, byTask: Map<String, T>): Map<String, T> {
        val order = dao().profile(profileId)?.tasks?.let(::strings).orEmpty()
        return byTask.toSortedMap(compareBy<String> { order.indexOf(it) }.thenBy { it })
    }

    /** Full-text search over catalogue and overlay. Every word must match as a prefix. */
    suspend fun search(query: String, limit: Int = 100): List<Sense> {
        val words = Regex("[\\p{L}\\p{N}]+").findAll(query.lowercase()).map { it.value }.toList()
        if (words.isEmpty()) return emptyList()
        val match = words.joinToString(" ") { "$it*" }
        val dao = dao()
        val byForm = dao.sensesByForm(query.trim().lowercase()).map { it.id }
        val ids = (byForm + dao.searchIds(match, limit)).distinct().take(limit)
        val public = senses(ids)
        val overlayIds = sourceDao?.searchIds(match, limit).orEmpty()
        val (reference, overlay) = senses(overlayIds).values.sortedBy { it.lemma.lowercase() }
            .partition { it.id.startsWith(SourceIds.PACKAGE_PREFIX) && !it.practisable }
        val ranked = ids.mapNotNull(public::get).sortedWith(
            compareByDescending<Sense> { it.lemma.equals(query.trim(), ignoreCase = true) }
                .thenByDescending { it.lemma.startsWith(words.first(), ignoreCase = true) },
        )
        // Reference-only package words follow the curriculum, so a large pack cannot bury it.
        return (overlay + ranked + reference).distinctBy { it.id }.take(limit)
    }

    /**
     * Every meaning that can be browsed, personal and package entries first; small enough to filter in memory.
     * A reference pack can hold far more words than that, so those are only searched.
     */
    suspend fun allSenses(): List<Sense> =
        learnerDao.browsableOverlaySenses().map { it.toSense() } + dao().sensePage(Int.MAX_VALUE, 0).map { it.toSense() }

    suspend fun profileSenseIds(profileId: String): Set<String> = dao().candidates(profileId).mapTo(mutableSetOf()) { it.id }

    /** Sense ids for each topic, primary or not. */
    suspend fun topicMembers(): Map<String, Set<String>> =
        dao().allSenseTopics().groupBy({ it.topicId }, { it.senseId }).mapValues { it.value.toSet() }

    suspend fun senseCount(): Int = dao().senseCount()

    private fun SenseRow.toSense() = Sense(
        id = id, revision = revision, lemma = lemma, pos = pos, kind = kind, definition = definition,
        usageNote = usageNote, register = register, band = band, ipa = ipa, arpabet = arpabet,
        forms = strings(forms), variants = strings(variants), overlay = false, sourceLabel = null,
    )

    private fun OverlaySenseEntity.toSense() = Sense(
        id = id, revision = revision, lemma = lemma, pos = pos, kind = kind, definition = definition,
        usageNote = usageNote, register = register, band = null, ipa = null, arpabet = null,
        forms = strings(forms), variants = strings(variants), overlay = true, sourceLabel = sourceLabel,
        practisable = status == "reviewed" || status == "package",
    )

    private fun OverlayExerciseEntity.toExercise(): Exercise? {
        val kind = ExerciseType.of(type) ?: return null
        return Exercise(id, revision, kind, senseId, null, contentFamily.ifEmpty { senseId ?: id }, partition, payload(payload))
    }

    private fun ExerciseEntity.toExercise(): Exercise? {
        val kind = ExerciseType.of(type) ?: return null
        if (payloadVersion > Exercise.PAYLOAD_VERSION) return null
        return Exercise(id, revision, kind, senseId, passageId, contentFamily, partition, payload(payload))
    }

    private fun payload(json: String): ExercisePayload = payloadJson.decodeFromString(ExercisePayload.serializer(), json)

    private fun strings(json: String): List<String> =
        if (json.isBlank()) emptyList() else Json.decodeFromString(ListSerializer(String.serializer()), json)

    private companion object {
        const val OWN_SOURCE = "personal"
        val payloadJson = Json { ignoreUnknownKeys = true }
    }
}
