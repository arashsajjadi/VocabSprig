package com.arashsajjadi.vocabsprig.data.sources

/**
 * The central limits for learning sources. Packages are data only and bounded here; signed model files are
 * installed by a different path with their own limits. Tests pass smaller values.
 */
data class FormatPolicy(
    val maxArchiveBytes: Long = 256L * 1024 * 1024,
    val maxExpandedBytes: Long = 1024L * 1024 * 1024,
    val maxMembers: Int = 4096,
    /** One JSONL line. */
    val maxRecordBytes: Int = 1024 * 1024,
    /** manifest.json, collections.json, sources.json and each licence text. */
    val maxDocumentBytes: Int = 16 * 1024 * 1024,
    val maxEntries: Int = 250_000,
    val maxExercises: Int = 500_000,
    val maxCollectionItems: Int = 500_000,
    val maxListBytes: Int = 2 * 1024 * 1024,
    val maxListRows: Int = 10_000,
    val maxTermChars: Int = 80,
    val maxHintChars: Int = 300,
)

object PackFormat {
    const val NAME = "vocabsprig.lexpack"
    const val SCHEMA = 1

    /** The content schema range a package may ask for; this build speaks exactly this one. */
    const val APP_SCHEMA = 1

    /** Optional behaviour a package may require. Anything not listed here is refused. */
    val KNOWN_FEATURES: Set<String> = emptySet()
}
