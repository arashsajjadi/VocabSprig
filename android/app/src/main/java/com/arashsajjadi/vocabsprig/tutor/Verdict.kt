package com.arashsajjadi.vocabsprig.tutor

import com.arashsajjadi.vocabsprig.exercises.Grader

/** What a checked sentence amounts to for the learner. The evaluation and the app's screen share these rules. */
enum class Outcome {
    /** Correct English that does what the task asked. */
    CORRECT,

    /** Correct English, but the word was used as another class, such as a verb instead of a noun. */
    OTHER_CLASS,

    /** Correct English, but the word carries another meaning. */
    OTHER_MEANING,

    /** A real error to correct. */
    NEEDS_CHANGE,

    /** Not sure enough to judge; nothing is marked wrong. */
    UNSURE,
}

object Verdict {
    /** The class a catalogue part of speech asks for, or null when any class will do. */
    fun expectedClass(pos: String?): WordClass? = when (pos) {
        "noun" -> WordClass.NOUN
        "verb", "phrasal verb" -> WordClass.VERB
        "adjective" -> WordClass.ADJECTIVE
        "adverb" -> WordClass.ADVERB
        else -> null
    }

    /** A phrase may be any class, so only a clearly different single class counts. */
    fun otherClass(used: WordClass, expected: WordClass?): Boolean =
        expected != null && used != expected && used != WordClass.UNSURE && used != WordClass.PHRASE

    /** [targeted] is false for free writing, where there is no word, class or meaning to check. */
    fun of(e: Evaluation, expected: WordClass?, targeted: Boolean): Outcome = when {
        e.correctionRequired -> Outcome.NEEDS_CHANGE
        targeted && otherClass(e.usedAs, expected) -> Outcome.OTHER_CLASS
        targeted && e.meaning == SenseMatch.DIFFERENT -> Outcome.OTHER_MEANING
        e.grammar == Judgement.UNCERTAIN || e.wordChoice == Wording.UNSURE -> Outcome.UNSURE
        targeted && (e.meaning == SenseMatch.UNSURE || expected != null && e.usedAs == WordClass.UNSURE) -> Outcome.UNSURE
        else -> Outcome.CORRECT
    }

    /**
     * What a checked sentence says about using the practised word: true when it was used as asked, false
     * when it was not, and null when it shows neither, such as an unsure verdict or a fix elsewhere.
     */
    fun wordUse(e: Evaluation, expected: WordClass?, attempt: String, target: TargetWord): Boolean? =
        when (of(e, expected, targeted = true)) {
            Outcome.CORRECT -> true
            Outcome.OTHER_CLASS, Outcome.OTHER_MEANING -> false
            Outcome.UNSURE -> null
            Outcome.NEEDS_CHANGE -> {
                // With no correction, an unnatural word choice is the word itself not fitting.
                val atFault = otherClass(e.usedAs, expected) || e.meaning == SenseMatch.DIFFERENT ||
                    (e.correctedSentence?.let { changesNear(attempt, it, target) } ?: (e.wordChoice == Wording.UNNATURAL))
                if (atFault) false else null
            }
        }

    /** A collocation or preposition error sits within two words of the word it belongs to. */
    private const val NEAR = 2

    private fun changesNear(attempt: String, corrected: String, target: TargetWord): Boolean {
        val after = Grader.words(corrected)
        // A paragraph's correction is one of its sentences, so it is compared with the closest one.
        val before = if (TutorRouting.sentences(corrected).size > 1) {
            Grader.words(attempt)
        } else {
            TutorRouting.sentences(attempt).map(Grader::words)
                .maxByOrNull { 2.0 * common(it, after)[0][0] / (it.size + after.size) }.orEmpty()
        }
        val touched = touched(before, after)
        return target.positions(before).any { it in touched }
    }

    /** Lengths of the longest common subsequences of each pair of suffixes. */
    private fun common(a: List<String>, b: List<String>): Array<IntArray> {
        val length = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in a.indices.reversed()) {
            for (j in b.indices.reversed()) {
                length[i][j] = if (a[i] == b[j]) length[i + 1][j + 1] + 1 else maxOf(length[i + 1][j], length[i][j + 1])
            }
        }
        return length
    }

    /**
     * Positions in [before] a correction bears on: two words either side of a replaced or removed word, and
     * only the two words around an inserted one, so an added article counts for its own noun.
     */
    private fun touched(before: List<String>, after: List<String>): Set<Int> {
        val length = common(before, after)
        val positions = mutableSetOf<Int>()
        var i = 0
        var j = 0
        while (i < before.size || j < after.size) {
            when {
                i < before.size && j < after.size && before[i] == after[j] -> {
                    i++
                    j++
                }
                j >= after.size || i < before.size && length[i + 1][j] >= length[i][j + 1] -> {
                    positions += i - NEAR..i + NEAR
                    i++
                }
                else -> {
                    positions += listOf(i - 1, i)
                    j++
                }
            }
        }
        return positions
    }
}
