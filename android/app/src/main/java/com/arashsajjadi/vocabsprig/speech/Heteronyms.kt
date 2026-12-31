package com.arashsajjadi.vocabsprig.speech

/**
 * Words whose sense is pronounced differently from their spelling's default ("a permit", "to permit"). The
 * embedded voices read each spelling one way, so their lexicon holds a token for the other reading.
 */
class Heteronyms(lines: List<String>) {
    private val tokens: Map<Pair<String, String>, String> = lines.map { it.split('\t') }
        .filter { it.size == 3 }
        .associate { (it[0] to it[1]) to it[2] }

    /** [text] with each whole use of the lemma written as its sense's token. */
    fun apply(text: String, lemma: String?, pos: String?): String {
        val token = tokens[(lemma?.lowercase() ?: return text) to (pos ?: return text)] ?: return text
        return Regex("(?<![\\p{L}'-])${Regex.escape(lemma)}(?![\\p{L}'-])", RegexOption.IGNORE_CASE).replace(text, token)
    }
}
