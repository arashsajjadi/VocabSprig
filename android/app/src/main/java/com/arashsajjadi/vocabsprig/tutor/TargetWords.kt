package com.arashsajjadi.vocabsprig.tutor

import com.arashsajjadi.vocabsprig.exercises.Grader

/** A word the learner is meant to use, with every spelling that counts as using it. */
data class TargetWord(val lemma: String, val forms: List<String> = emptyList(), val meaning: String? = null) {
    /** True when the text contains the word or one of its forms; a phrase may have up to two words inside it. */
    fun usedIn(text: String): Boolean {
        val words = Grader.words(text)
        return (listOf(lemma) + forms).any { form -> appears(Grader.words(form), words) }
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
    }
}
