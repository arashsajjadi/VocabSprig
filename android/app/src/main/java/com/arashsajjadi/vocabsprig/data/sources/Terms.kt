package com.arashsajjadi.vocabsprig.data.sources

import java.text.Normalizer
import java.util.Locale

/** Text comparison shared by matching, validation and generated questions. */
object Terms {
    private val APOSTROPHES = Regex("[\u2018\u2019\u201B\u02BC\u2032]")
    private val HYPHENS = Regex("[\u2010\u2011]")
    private val SPACES = Regex("\\s+")

    /** NFC with single spaces and one apostrophe and hyphen style; spelling and case are kept. */
    fun clean(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFC)
            .replace(APOSTROPHES, "'")
            .replace(HYPHENS, "-")
            .replace(SPACES, " ")
            .trim()

    /** The case-folded key the catalogue's lookup columns use. */
    fun lookupKey(value: String): String = clean(value).lowercase(Locale.ROOT)

    private fun wordPattern(word: String) =
        Regex("(?<![\\p{L}\\p{N}_-])${Regex.escape(word)}(?![\\p{L}\\p{N}_-])", RegexOption.IGNORE_CASE)

    fun containsWord(text: String, word: String): Boolean =
        word.isNotEmpty() && text.contains(word, ignoreCase = true) && wordPattern(word).containsMatchIn(text)

    /** Replaces every whole-word occurrence of any of [words] with a gap. */
    fun mask(text: String, words: Collection<String>): String =
        words.filter { it.isNotEmpty() }.sortedByDescending { it.length }
            .fold(text) { result, word -> result.replace(wordPattern(word), GAP) }

    /** Replaces the first occurrence of [word] with a gap, returning the gap sentence and the form found. */
    fun blank(sentence: String, word: String): Pair<String, String>? {
        val found = wordPattern(word).find(sentence) ?: return null
        return sentence.replaceRange(found.range, GAP) to found.value
    }

    /** Sentences are compared without case, spacing or final punctuation. */
    fun sentenceKey(value: String): String = lookupKey(value).trimEnd('.', '!', '?', ' ')

    const val GAP = "_____"
}
