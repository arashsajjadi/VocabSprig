package com.arashsajjadi.vocabsprig.data.learner

import com.arashsajjadi.vocabsprig.data.sources.PersonalExercises
import com.arashsajjadi.vocabsprig.data.sources.Terms
import com.arashsajjadi.vocabsprig.exercises.ExercisePayload
import com.arashsajjadi.vocabsprig.learning.PersonalEntrySaved
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** Keeps the overlay rows for the learner's own entries equal to their latest saved versions. */
internal class PersonalProjection(private val db: LearnerDatabase) {
    private val dao get() = db.dao()
    private val sources get() = db.sources()

    suspend fun save(entry: PersonalEntrySaved) {
        remove(listOf(entry.entryId))
        val examples = listOfNotNull(entry.example)
        dao.saveOverlaySenses(
            listOf(
                OverlaySenseEntity(
                    id = entry.entryId,
                    lemma = entry.lemma,
                    lookup = Terms.lookupKey(entry.lemma),
                    pos = entry.pos,
                    definition = entry.gloss,
                    examples = strings(examples),
                    collocations = strings(emptyList()),
                    topics = strings(emptyList()),
                    sourceLabel = listOfNotNull("Your entry", entry.source).joinToString(" · "),
                    packageId = null,
                    status = if (entry.reviewed) REVIEWED else PROVISIONAL,
                    updatedAt = entry.occurredAtUtcMs,
                ),
            ),
        )
        sources.insertSearch(listOf(OverlaySearchEntity(entry.entryId, entry.lemma, "", entry.gloss.orEmpty(), "")))
        if (!entry.reviewed) return
        val questions = PersonalExercises.of(entry.entryId, entry.lemma, entry.gloss, entry.example, entry.checkExample)
        dao.saveOverlayExercises(
            questions.map {
                OverlayExerciseEntity(
                    id = it.id, revision = 1, type = it.type.code, senseId = entry.entryId,
                    channel = it.type.channel?.name, payload = Json.encodeToString(ExercisePayload.serializer(), it.payload),
                    packageId = LOCAL, partition = it.partition, contentFamily = it.family,
                )
            },
        )
    }

    /** After a full rebuild: exactly the surviving entries, and none that were erased. */
    suspend fun replaceAll(entries: Map<String, PersonalEntrySaved>) {
        remove(sources.personalSenseIds().filter { it !in entries })
        entries.values.forEach { save(it) }
    }

    private suspend fun remove(ids: List<String>) {
        ids.chunked(500).forEach {
            sources.deleteSenses(it)
            sources.deleteSearch(it)
            sources.deleteSenseExercises(it)
        }
    }

    private fun strings(values: List<String>) = Json.encodeToString(ListSerializer(String.serializer()), values)

    companion object {
        const val PROVISIONAL = "provisional"
        const val REVIEWED = "reviewed"

        /** The package id of questions made from the learner's own entries. */
        const val LOCAL = "local"
    }
}
