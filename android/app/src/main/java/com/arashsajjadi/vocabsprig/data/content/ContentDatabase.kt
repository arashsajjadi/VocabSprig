package com.arashsajjadi.vocabsprig.data.content

import android.annotation.SuppressLint
import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase

/** A sense joined with its lexeme, which is what screens and the planner need. */
data class SenseRow(
    val id: String,
    val lexemeId: String,
    val lemma: String,
    val pos: String,
    val kind: String,
    val definition: String,
    val usageNote: String?,
    val register: String?,
    val band: Int?,
    val dialect: String?,
    val arpabet: String?,
    val ipa: String?,
    val forms: String,
    val variants: String,
    val revision: Int,
    val quality: String,
    val sourceId: String,
    val sortKey: Int,
)

/** Minimal planning columns, cheap enough to load for every sense of a profile. */
data class CandidateRow(val id: String, val band: Int?, val relevance: Int, val sortKey: Int, val kind: String)

data class ScreeningRow(val exerciseId: String, val senseId: String, val lemma: String, val band: Int, val topic: String?)

data class SenseTopicRow(val senseId: String, val topicId: String, val isPrimary: Boolean)

data class CefrRow(val id: String, val cefr: String)
data class SensePairRow(val fromSense: String, val toSense: String)

private const val SENSE_SELECT = """
    SELECT s.id, s.lexemeId, l.lemma, l.pos, l.kind, s.definition, s.usageNote, s.register, s.band,
           l.dialect, l.arpabet, l.ipa, l.forms, l.variants, s.revision, s.quality, s.sourceId, s.sortKey
    FROM sense s JOIN lexeme l ON l.id = s.lexemeId
"""

@Dao
interface ContentDao {
    /** Senses whose source gave a CEFR level; authored entries have none. */
    @Query("SELECT id, cefr FROM sense WHERE cefr IS NOT NULL")
    suspend fun cefrTags(): List<CefrRow>

    @Query("SELECT value FROM meta WHERE `key` = :key")
    suspend fun meta(key: String): String?

    @Query("$SENSE_SELECT WHERE s.id = :id")
    suspend fun sense(id: String): SenseRow?

    @Query("$SENSE_SELECT WHERE s.id IN (:ids)")
    suspend fun senses(ids: List<String>): List<SenseRow>

    @Query("$SENSE_SELECT WHERE l.lookup = :lookup ORDER BY s.sortKey")
    suspend fun sensesByLemma(lookup: String): List<SenseRow>

    @Query(
        "$SENSE_SELECT WHERE s.lexemeId IN (SELECT lexemeId FROM word_form WHERE lookup = :lookup) " +
            "ORDER BY s.sortKey",
    )
    suspend fun sensesByForm(lookup: String): List<SenseRow>

    @Query("$SENSE_SELECT ORDER BY l.lookup, s.sortKey LIMIT :limit OFFSET :offset")
    suspend fun sensePage(limit: Int, offset: Int): List<SenseRow>

    @Query("SELECT * FROM source WHERE id = :id")
    suspend fun source(id: String): SourceEntity?

    @Query("SELECT COUNT(*) FROM sense")
    suspend fun senseCount(): Int

    @Query("SELECT * FROM example WHERE senseId = :senseId ORDER BY role, id")
    suspend fun examples(senseId: String): List<ExampleEntity>

    @Query("SELECT * FROM collocation WHERE senseId = :senseId ORDER BY id")
    suspend fun collocations(senseId: String): List<CollocationEntity>

    @Query("SELECT * FROM relation WHERE fromSense = :senseId")
    suspend fun relations(senseId: String): List<RelationEntity>

    /** Synonyms and other senses of the same spelling: words that would give each other away in one lesson. */
    @Query(
        "SELECT fromSense, toSense FROM relation WHERE type = 'synonym' UNION " +
            "SELECT a.id, b.id FROM sense a JOIN lexeme la ON la.id = a.lexemeId JOIN lexeme lb ON lb.lookup = la.lookup " +
            "JOIN sense b ON b.lexemeId = lb.id AND b.id > a.id",
    )
    suspend fun relatedPairs(): List<SensePairRow>

    @Query("SELECT * FROM topic ORDER BY ordinal")
    suspend fun topics(): List<TopicEntity>

    @Query("SELECT senseId, topicId, isPrimary FROM sense_topic WHERE senseId IN (:senseIds)")
    suspend fun topicsOf(senseIds: List<String>): List<SenseTopicRow>

    @Query("SELECT senseId, topicId, isPrimary FROM sense_topic")
    suspend fun allSenseTopics(): List<SenseTopicRow>

    @Query("SELECT * FROM profile ORDER BY sortKey")
    suspend fun profiles(): List<ProfileEntity>

    @Query("SELECT * FROM profile WHERE id = :id")
    suspend fun profile(id: String): ProfileEntity?

    @Query(
        "SELECT s.id, s.band, p.relevance, s.sortKey, l.kind FROM profile_item p " +
            "JOIN sense s ON s.id = p.senseId JOIN lexeme l ON l.id = s.lexemeId " +
            "WHERE p.profileId = :profileId AND s.quality = 'eligible'",
    )
    suspend fun candidates(profileId: String): List<CandidateRow>

    /** The starting-point check's own items, for every goal alike. */
    @Query(
        "SELECT e.id AS exerciseId, s.id AS senseId, l.lemma AS lemma, s.band AS band, t.topicId AS topic " +
            "FROM exercise e JOIN sense s ON s.id = e.senseId JOIN lexeme l ON l.id = s.lexemeId " +
            "LEFT JOIN sense_topic t ON t.senseId = s.id AND t.isPrimary = 1 " +
            "WHERE e.type = 'E29' AND s.quality = 'eligible' ORDER BY e.id",
    )
    suspend fun screeningItems(): List<ScreeningRow>

    @Query("SELECT * FROM collection ORDER BY title")
    suspend fun collections(): List<CollectionEntity>

    @Query("SELECT * FROM collection_item WHERE collectionId = :collectionId ORDER BY position")
    suspend fun collectionItems(collectionId: String): List<CollectionItemEntity>

    @Query("SELECT * FROM exercise WHERE senseId = :senseId ORDER BY id")
    suspend fun exercisesForSense(senseId: String): List<ExerciseEntity>

    @Query("SELECT * FROM exercise WHERE type = :type AND partition = :partition ORDER BY id LIMIT :limit")
    suspend fun exercisesByType(type: String, partition: String, limit: Int): List<ExerciseEntity>

    @Query("SELECT * FROM exercise WHERE type = :type AND (profileId = :profileId OR profileId IS NULL) ORDER BY id")
    suspend fun tasks(type: String, profileId: String): List<ExerciseEntity>

    @Query("SELECT * FROM exercise WHERE id = :id")
    suspend fun exercise(id: String): ExerciseEntity?

    @Query("SELECT * FROM exercise WHERE passageId IS NOT NULL ORDER BY passageId, id")
    suspend fun passageExercises(): List<ExerciseEntity>

    @Query("SELECT * FROM exercise WHERE type IN ('E23', 'E24', 'E25', 'E26') AND (profileId IS NULL OR profileId = :profileId) ORDER BY id")
    suspend fun productionTasks(profileId: String): List<ExerciseEntity>

    /** Everything written for one exam or communication profile. */
    @Query("SELECT * FROM exercise WHERE profileId = :profileId ORDER BY id")
    suspend fun profileExercises(profileId: String): List<ExerciseEntity>

    @Query("SELECT * FROM exercise WHERE profileId IS NOT NULL ORDER BY id")
    suspend fun allProfileExercises(): List<ExerciseEntity>

    @Query("SELECT * FROM passage ORDER BY id")
    suspend fun allPassages(): List<PassageEntity>

    @Query("SELECT * FROM passage WHERE id = :id")
    suspend fun passage(id: String): PassageEntity?

    @Query("SELECT * FROM source ORDER BY id")
    suspend fun sources(): List<SourceEntity>

    @Query("SELECT senseId FROM search WHERE search MATCH :match LIMIT :limit")
    suspend fun searchIds(match: String, limit: Int): List<String>

    @Query("SELECT newId FROM id_alias WHERE oldId = :oldId")
    suspend fun alias(oldId: String): String?
}

@Database(
    entities = [
        MetaEntity::class, SourceEntity::class, LexemeEntity::class, WordFormEntity::class, SenseEntity::class,
        ExampleEntity::class, CollocationEntity::class, RelationEntity::class, TopicEntity::class,
        SenseTopicEntity::class, ProfileEntity::class, ProfileItemEntity::class, CollectionEntity::class,
        CollectionItemEntity::class, PassageEntity::class, ExerciseEntity::class,
        DifficultyEvidenceEntity::class, SearchEntity::class, IdAliasEntity::class,
    ],
    version = ContentDatabase.SCHEMA_VERSION,
    exportSchema = true,
)
abstract class ContentDatabase : RoomDatabase() {
    abstract fun dao(): ContentDao

    companion object {
        const val SCHEMA_VERSION = 1
        const val ASSET_PATH = "content/content.db"

        /** Written by the builder next to the database: a digest of its logical contents. */
        const val VERSION_PATH = "content/version.txt"
    }
}

/**
 * Installs the packaged catalogue. Each content version gets its own file; the previous generation stays
 * until the new one has been copied and checked, so an interrupted or bad update leaves a working app.
 * Learner data lives in another database and is never touched.
 */
object ContentInstaller {
    private const val JOURNAL = "content_installation"
    private const val ACTIVE = "active_file"

    // The journal is written synchronously, before the previous database file is deleted.
    @SuppressLint("ApplySharedPref", "UseKtx")
    fun open(context: Context, assetPath: String = ContentDatabase.ASSET_PATH, version: String): ContentDatabase {
        val journal = context.getSharedPreferences(JOURNAL, Context.MODE_PRIVATE)
        val active = journal.getString(ACTIVE, null)
        val wanted = "content-${version.filter { it.isLetterOrDigit() }.take(24)}.db"
        if (active == wanted && context.getDatabasePath(wanted).exists()) return build(context, wanted, assetPath)

        context.deleteDatabase(wanted)
        val candidate = build(context, wanted, assetPath)
        val failure = runCatching { verify(candidate) }.exceptionOrNull()
        if (failure != null) {
            candidate.close()
            context.deleteDatabase(wanted)
            if (active != null && context.getDatabasePath(active).exists()) return build(context, active, assetPath)
            throw IllegalStateException("The packaged content failed its integrity check", failure)
        }
        journal.edit().putString(ACTIVE, wanted).commit()
        context.databaseList()
            .filter { it.startsWith("content-") && it.endsWith(".db") && it != wanted }
            .forEach { context.deleteDatabase(it) }
        return candidate
    }

    private fun build(context: Context, name: String, assetPath: String): ContentDatabase =
        Room.databaseBuilder(context, ContentDatabase::class.java, name).createFromAsset(assetPath).build()

    private fun verify(database: ContentDatabase) {
        val db = database.openHelper.readableDatabase // Copies the asset and validates the schema.
        db.query("PRAGMA quick_check").use { check(it.moveToFirst() && it.getString(0) == "ok") { "quick_check" } }
        db.query("SELECT COUNT(*) FROM sense").use { check(it.moveToFirst() && it.getInt(0) > 0) { "no senses" } }
    }
}
