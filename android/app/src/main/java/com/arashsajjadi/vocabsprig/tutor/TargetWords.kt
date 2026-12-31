package com.arashsajjadi.vocabsprig.tutor

import com.arashsajjadi.vocabsprig.exercises.Grader

/** A word the learner is meant to use, with every spelling that counts as using it. */
data class TargetWord(val lemma: String, val forms: List<String> = emptyList(), val meaning: String? = null) {
    /** True when the text contains the word or one of its forms; a phrase may have up to two words inside it. */
    fun usedIn(text: String): Boolean {
        val words = Grader.words(text)
        if ((listOf(lemma) + forms).any { form -> appears(Grader.words(form), words) }) return true
        // A regular ending that is not listed, such as "congestions" or "chilled out" from an imported list, is
        // still an attempt at the word, so it is judged instead of being reported missing.
        val parts = Grader.words(lemma)
        if (parts.isEmpty() || !parts.drop(1).all { it in PARTICLES }) return false
        return regularForms(parts[0]).any { appears(listOf(it) + parts.drop(1), words) }
    }

    /**
     * The verb of a phrasal verb as written, when the text uses it without its particle, such as "abided"
     * in "abided to the law". Then the learner is told what is missing, not that the word is.
     */
    fun verbWithoutParticle(text: String): String? {
        val parts = Grader.words(lemma)
        if (parts.size < 2 || !parts.drop(1).all { it in PARTICLES }) return null
        val verbs = (listOf(lemma) + forms).mapNotNullTo(regularForms(parts[0]).toMutableSet()) {
            Grader.words(it).firstOrNull()
        }
        return Grader.words(text).firstOrNull { it == parts[0] || it in verbs }
    }

    /** Where the word, or the first word of one of its forms, stands among [words]. */
    fun positions(words: List<String>): Set<Int> {
        val heads = (listOf(lemma) + forms).mapNotNullTo(mutableSetOf()) { Grader.words(it).firstOrNull() }
        Grader.words(lemma).firstOrNull()?.let { heads += regularForms(it) }
        return words.indices.filterTo(mutableSetOf()) { words[it] in heads }
    }

    private fun regularForms(word: String): Set<String> = buildSet {
        add("${word}s")
        add("${word}ed")
        add("${word}ing")
        if (SIBILANT.any(word::endsWith)) add("${word}es")
        if (word.endsWith("e")) addAll(listOf("${word}d", "${word.dropLast(1)}ing"))
        if (word.length > 2 && word.endsWith("y") && word[word.length - 2] !in VOWELS) {
            addAll(listOf("${word.dropLast(1)}ies", "${word.dropLast(1)}ied"))
        }
        // A short vowel doubles the final consonant: stop, stopped.
        val end = word.takeLast(3)
        if (end.length == 3 && end[0] !in VOWELS && end[1] in VOWELS && end[2] !in "${VOWELS}wxy") {
            addAll(listOf("$word${word.last()}ed", "$word${word.last()}ing"))
        }
    }

    private fun appears(parts: List<String>, words: List<String>): Boolean {
        if (parts.isEmpty()) return false
        return words.indices.any { start -> words[start] == parts[0] && follows(parts.drop(1), words, start + 1) }
    }

    private fun follows(parts: List<String>, words: List<String>, from: Int): Boolean {
        if (parts.isEmpty()) return true
        val at = (from until minOf(words.size, from + MAX_GAP + 1)).firstOrNull { words[it] == parts[0] } ?: return false
        return follows(parts.drop(1), words, at + 1)
    }

    private companion object {
        const val MAX_GAP = 2
        const val VOWELS = "aeiou"
        val PARTICLES = setOf(
            "about", "across", "after", "against", "ahead", "along", "apart", "around", "aside", "at", "away",
            "back", "by", "down", "for", "forward", "from", "in", "into", "of", "off", "on", "onto", "out",
            "over", "past", "round", "through", "to", "together", "up", "upon", "with", "without",
        )
        val SIBILANT = listOf("s", "x", "z", "ch", "sh", "o")
    }
}
