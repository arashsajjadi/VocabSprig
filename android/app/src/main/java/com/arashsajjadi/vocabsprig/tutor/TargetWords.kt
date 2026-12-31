package com.arashsajjadi.vocabsprig.tutor

import com.arashsajjadi.vocabsprig.exercises.Grader

/** A word the learner is meant to use, with every spelling that counts as using it. */
data class TargetWord(val lemma: String, val forms: List<String> = emptyList(), val meaning: String? = null) {
    /** True when the text contains the word or one of its forms; a phrase may have up to two words inside it. */
    fun usedIn(text: String): Boolean {
        val words = Grader.words(text)
        if ((listOf(lemma) + forms).any { form -> appears(Grader.words(form), words) }) return true
        // A regular ending the catalogue does not list, such as "congestions", is still an attempt at the word,
        // so the tutor judges it instead of saying the word is missing.
        val single = Grader.words(lemma).singleOrNull() ?: return false
        val endings = regularForms(single)
        return words.any { it in endings }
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
        val SIBILANT = listOf("s", "x", "z", "ch", "sh", "o")
    }
}
