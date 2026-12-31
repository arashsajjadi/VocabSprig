package com.arashsajjadi.vocabsprig.data.learner

import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Index
import androidx.room.PrimaryKey

/*
 * Learning sources the learner added: their lists and collections, installed packages and the words they
 * set aside while importing. Membership of personal lists comes from events; package membership is
 * package content and is replaced with the package.
 */

/** How a collection is presented and ordered. */
@Entity(tableName = "learning_source", indices = [Index("packageId")])
data class LearningSourceEntity(
    @PrimaryKey val collectionId: String,
    val title: String,
    /** word_list, manual or package. */
    val kind: String,
    val packageId: String?,
    /** Original order follows the source; adaptive lets the planner choose. */
    val originalOrder: Boolean,
    val createdAt: Long,
    val description: String?,
)

@Entity(tableName = "package_item", primaryKeys = ["collectionId", "position"], indices = [Index("ref")])
data class PackageItemEntity(
    val collectionId: String,
    val position: Int,
    val ref: String,
    val chapter: String?,
    val originalLine: Int?,
)

/** A row the learner chose to decide later; nothing about it is studied until they do. */
@Entity(tableName = "deferred_row", primaryKeys = ["collectionId", "line"])
data class DeferredRowEntity(
    val collectionId: String,
    val line: Int,
    val term: String,
    val pos: String?,
    val hint: String?,
    val chapter: String?,
    val position: Int,
)

/** Full-text index over personal and package words, matching the catalogue's search. */
@Fts4(tokenizer = FtsOptions.TOKENIZER_UNICODE61, notIndexed = ["senseId"])
@Entity(tableName = "overlay_search")
data class OverlaySearchEntity(
    val senseId: String,
    val term: String,
    val variants: String,
    val definition: String,
    val collocations: String,
)
