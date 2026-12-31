package com.arashsajjadi.vocabsprig.data.learner

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert

@Dao
interface SourceDao {
    @Upsert
    suspend fun saveSource(source: LearningSourceEntity)

    @Query("SELECT * FROM learning_source ORDER BY createdAt, collectionId")
    suspend fun sources(): List<LearningSourceEntity>

    @Query("SELECT * FROM learning_source WHERE collectionId = :collectionId")
    suspend fun source(collectionId: String): LearningSourceEntity?

    @Query("DELETE FROM learning_source WHERE collectionId = :collectionId")
    suspend fun deleteSource(collectionId: String)

    @Query("UPDATE learning_source SET originalOrder = :originalOrder WHERE collectionId = :collectionId")
    suspend fun setOrder(collectionId: String, originalOrder: Boolean)

    @Query("DELETE FROM learning_source WHERE packageId = :packageId")
    suspend fun deletePackageSources(packageId: String)

    // Package collections

    @Insert
    suspend fun insertItems(items: List<PackageItemEntity>)

    @Query("SELECT * FROM package_item WHERE collectionId = :collectionId ORDER BY position")
    suspend fun items(collectionId: String): List<PackageItemEntity>

    @Query("SELECT collectionId, COUNT(DISTINCT ref) AS words FROM package_item GROUP BY collectionId")
    suspend fun itemCounts(): List<CollectionSize>

    @Query("DELETE FROM package_item WHERE collectionId = :collectionId")
    suspend fun deleteItems(collectionId: String)

    @Query("DELETE FROM package_item WHERE collectionId IN (SELECT collectionId FROM learning_source WHERE packageId = :packageId)")
    suspend fun deletePackageItems(packageId: String)

    // Rows set aside during an import

    @Upsert
    suspend fun saveDeferred(rows: List<DeferredRowEntity>)

    @Query("SELECT * FROM deferred_row WHERE collectionId = :collectionId ORDER BY position, line")
    suspend fun deferred(collectionId: String): List<DeferredRowEntity>

    @Query("DELETE FROM deferred_row WHERE collectionId = :collectionId AND line = :line")
    suspend fun deleteDeferred(collectionId: String, line: Int)

    @Query("DELETE FROM deferred_row WHERE collectionId = :collectionId")
    suspend fun deleteAllDeferred(collectionId: String)

    // Overlay content

    @Query("SELECT id FROM overlay_sense WHERE packageId = :packageId")
    suspend fun packageSenseIds(packageId: String): List<String>

    @Query("SELECT * FROM overlay_exercise WHERE packageId = :packageId AND senseId IN (:senseIds)")
    suspend fun packageExercises(packageId: String, senseIds: List<String>): List<OverlayExerciseEntity>

    /** Words the learner has been taught, saved or has memory for. */
    @Query(
        "SELECT senseId FROM sense_state WHERE senseId IN (:ids) " +
            "AND (instructedAt IS NOT NULL OR saved = 1 OR senseId IN (SELECT senseId FROM memory))",
    )
    suspend fun studied(ids: List<String>): List<String>

    @Query("SELECT id FROM overlay_sense WHERE packageId IS NULL")
    suspend fun personalSenseIds(): List<String>

    @Query("DELETE FROM overlay_sense WHERE id IN (:ids)")
    suspend fun deleteSenses(ids: List<String>)

    @Query("DELETE FROM overlay_exercise WHERE senseId IN (:ids)")
    suspend fun deleteSenseExercises(ids: List<String>)

    @Insert
    suspend fun insertSearch(rows: List<OverlaySearchEntity>)

    @Query("SELECT senseId FROM overlay_search WHERE overlay_search MATCH :match LIMIT :limit")
    suspend fun searchIds(match: String, limit: Int): List<String>

    @Query("DELETE FROM overlay_search WHERE senseId IN (:ids)")
    suspend fun deleteSearch(ids: List<String>)

    /** One pass over the index, for whole packages. */
    @Query("DELETE FROM overlay_search WHERE senseId LIKE :prefix || '%'")
    suspend fun deleteSearchWithPrefix(prefix: String)
}

data class CollectionSize(val collectionId: String, val words: Int)
