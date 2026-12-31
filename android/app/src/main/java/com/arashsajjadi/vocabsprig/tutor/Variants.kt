package com.arashsajjadi.vocabsprig.tutor

/** A difference that standard English allows either way, so it is never a mistake. */
enum class Variation(val wording: String) {
    CONTRACTION("a full or a short form"),
    SPELLING("British or American spelling"),
    AGREEMENT("British or American agreement with a group noun"),
    SUBJUNCTIVE("'was' or 'were' after 'wish' or 'if'"),
    THAT("an optional 'that'"),
    SYNONYM("'-one' or '-body'"),
}

/**
 * Checks a proposed correction against what standard English already allows. A small model often
 * "corrects" a short form, a British spelling or "the team are"; calling those mistakes would teach the
 * learner something false. It only recognises differences it can name, and anything else stays an error.
 */
object Variants {
    /** What [corrected] changes, when every change is a [Variation]; null when anything else differs. */
    fun only(original: String, corrected: String): Set<Variation>? {
        val found = mutableSetOf<Variation>()
        val before = tokens(original)
        val after = tokens(corrected)
        var i = 0
        var j = 0
        while (i < before.size || j < after.size) {
            val a = before.getOrNull(i)
            val b = after.getOrNull(j)
            when {
                a != null && b != null && same(before, i, after, j, found) -> {
                    i++
                    j++
                }
                b?.key == "that" && optionalThat(after, j) -> {
                    found += Variation.THAT
                    j++
                }
                a?.key == "that" && optionalThat(before, i) -> {
                    found += Variation.THAT
                    i++
                }
                a != null && b != null && agreement(a, b) && collectiveBefore(before, i) -> {
                    found += Variation.AGREEMENT
                    i++
                    j++
                }
                a != null && b != null && setOf(a.key, b.key) == setOf("was", "were") && hypothetical(before, i) -> {
                    found += Variation.SUBJUNCTIVE
                    i++
                    j++
                }
                else -> return null
            }
        }
        return found.takeIf { it.isNotEmpty() }
    }

    /** A word or mark; [key] is its lower-case standard spelling and [short] marks part of a short form. */
    private data class Token(val text: String, val key: String, val capital: Boolean, val short: Boolean)

    private val pattern = Regex("[\\p{L}\\p{N}]+(?:['-][\\p{L}\\p{N}]+)*|[^\\s\\p{L}\\p{N}]")

    private fun tokens(sentence: String): List<Token> =
        pattern.findAll(sentence.replace('’', '\'')).flatMap { expand(it.value) }.toList()

    private fun token(text: String, short: Boolean): Token {
        val lower = text.lowercase()
        return Token(text, SPELLINGS[lower] ?: SYNONYMS[lower] ?: lower, text.first().isUpperCase(), short)
    }

    /** Short forms become their words; "'s" and "'d" stay marked, as they can stand for two words. */
    private fun expand(word: String): List<Token> {
        val lower = word.lowercase()
        if (lower == "cannot") return listOf(token(word.take(3), false), token("not", false))
        IRREGULAR[lower]?.let { (first, second) ->
            val opening = if (word.first().isUpperCase()) first.replaceFirstChar(Char::uppercase) else first
            return listOf(token(opening, true), token(second, true))
        }
        for ((suffix, meaning) in SUFFIXES) {
            if (lower.endsWith(suffix) && lower.length > suffix.length) {
                return listOf(token(word.dropLast(suffix.length), true), token(meaning, true))
            }
        }
        return listOf(token(word, false))
    }

    private fun same(a: List<Token>, i: Int, b: List<Token>, j: Int, found: MutableSet<Variation>): Boolean {
        val x = a[i]
        val y = b[j]
        if (x.key == y.key && x.capital == y.capital) {
            when {
                x.short != y.short -> found += Variation.CONTRACTION
                x.text.equals(y.text, ignoreCase = true) -> Unit
                x.text.lowercase() in SYNONYMS || y.text.lowercase() in SYNONYMS -> found += Variation.SYNONYM
                else -> found += Variation.SPELLING
            }
            return true
        }
        // "'s" is "is" or "has" only where it cannot be a possessive.
        fun stands(mark: List<Token>, at: Int, word: String): Boolean {
            if (word == "would" || word == "had") return mark[at].key == D
            if (mark[at].key != S || (word != "is" && word != "has")) return false
            val subject = mark.getOrNull(at - 1)?.key
            val next = mark.getOrNull(at + 1)?.key.orEmpty()
            return subject in PRONOUN_SUBJECTS || next.endsWith("ing") || next == "been" || next == "not"
        }
        val matched = stands(a, i, y.key) || stands(b, j, x.key)
        if (matched) found += Variation.CONTRACTION
        return matched
    }

    private fun agreement(a: Token, b: Token) = setOf(a.key, b.key) in AGREEMENT_PAIRS

    /**
     * The verb's subject, allowing one adverb before it, is a noun that takes either number. The noun must
     * head its phrase: in "members of the team", the verb agrees with "members".
     */
    private fun collectiveBefore(words: List<Token>, at: Int): Boolean {
        var noun = at - 1
        if (words.getOrNull(noun)?.key in ADVERBS) noun--
        if (words.getOrNull(noun)?.key !in COLLECTIVE) return false
        // The determiner or possessive that opens the phrase, past at most two describing words.
        var opener = (noun - 1 downTo maxOf(0, noun - 3)).firstOrNull {
            words[it].key in DETERMINERS || words[it].key == S
        } ?: return false
        if (words[opener].key == S) opener--
        return words.getOrNull(opener - 1)?.key !in PREPOSITIONS
    }

    private fun hypothetical(words: List<Token>, at: Int): Boolean {
        val subject = words.getOrNull(at - 1)?.key ?: return false
        val earlier = words.subList(maxOf(0, at - 6), at).map { it.key }
        val singular = subject in SINGULAR_SUBJECTS || (
            words.getOrNull(at - 2)?.key in DETERMINERS && !subject.endsWith("s") &&
                subject !in IRREGULAR_PLURALS && "and" !in earlier
            )
        val condition = "wish" in earlier || "wishes" in earlier || "if" in earlier ||
            earlier.zipWithNext().any { (first, second) -> first == "as" && second == "though" }
        return singular && condition
    }

    /** "that" may be left out before a new subject ("said he would") and after a reporting verb. */
    private fun optionalThat(words: List<Token>, at: Int): Boolean {
        val previous = words.getOrNull(at - 1)?.key ?: return false
        if (previous in REPORTING || words.getOrNull(at + 1)?.key in SUBJECT_PRONOUNS) return true
        return previous in OBJECTS && words.getOrNull(at - 2)?.key in TELLING
    }

    private const val S = "'s"
    private const val D = "'d"

    private val SUFFIXES = listOf(
        "n't" to "not", "'m" to "am", "'re" to "are", "'ve" to "have", "'ll" to "will", "'s" to S, "'d" to D,
    )
    private val IRREGULAR = mapOf(
        "can't" to ("can" to "not"), "won't" to ("will" to "not"), "shan't" to ("shall" to "not"),
        "let's" to ("let" to "us"),
    )
    private val SINGULAR_SUBJECTS = setOf("i", "he", "she", "it", "there", "this", "that")
    private val SUBJECT_PRONOUNS = setOf("i", "you", "he", "she", "it", "we", "they", "there")
    private val IRREGULAR_PLURALS = setOf(
        "people", "children", "men", "women", "police", "cattle", "feet", "teeth", "mice", "geese",
        "criteria", "phenomena", "bacteria", "alumni", "media",
    )
    private val PREPOSITIONS = setOf("of", "in", "for", "with", "from", "at", "on", "by", "to", "among", "behind")
    private val PRONOUN_SUBJECTS = setOf("it", "he", "she", "that", "there", "here", "what", "who", "how", "where")
    private val SYNONYMS = mapOf(
        "somebody" to "someone", "anybody" to "anyone", "everybody" to "everyone",
    )
    private val AGREEMENT_PAIRS =
        listOf("is" to "are", "was" to "were", "has" to "have", "does" to "do").map { setOf(it.first, it.second) }
    private val COLLECTIVE = setOf(
        "team", "government", "committee", "family", "staff", "company", "council", "board", "public", "audience",
        "band", "class", "crowd", "jury", "department", "ministry", "faculty", "crew", "choir", "orchestra", "cast",
        "club", "group", "union", "party", "firm", "management", "opposition", "senate", "parliament", "cabinet",
        "university", "school", "association", "society", "agency", "bank", "corporation", "community", "couple",
        "majority", "data",
    )
    private val ADVERBS = setOf("also", "still", "now", "not", "currently", "really", "just", "always")
    private val DETERMINERS = setOf("the", "a", "an", "my", "your", "his", "her", "its", "our", "their")
    private val REPORTING = setOf(
        "think", "thinks", "thought", "say", "says", "said", "know", "knows", "knew", "believe", "believes",
        "believed", "hope", "hopes", "hoped", "feel", "feels", "felt", "realise", "realised", "realize",
        "realized", "claim", "claims", "claimed", "suggest", "suggests", "suggested", "assume", "guess",
        "suppose", "agree", "agreed", "found", "heard",
    )
    private val TELLING = setOf("tell", "tells", "told", "show", "shows", "showed", "promised", "warned")
    private val OBJECTS = setOf("me", "you", "him", "her", "us", "them")

    /** British and American spellings, and the two past forms of a few verbs, mapped to one of each pair. */
    private val SPELLINGS: Map<String, String> = buildMap {
        fun pair(british: String, american: String, vararg endings: String) {
            for (ending in listOf("") + endings) put(british + ending, american + ending)
        }
        for (word in (
            "colour favour honour labour neighbour behaviour humour flavour harbour rumour vapour savour tumour " +
                "armour odour vigour rigour candour splendour endeavour fervour valour"
            ).split(" ")) {
            pair(word, word.replace("our", "or"), "s", "ed", "ing", "able", "al", "ful", "ite", "ites", "hood")
        }
        for (word in "centre metre litre theatre fibre calibre meagre sombre spectre lustre kilometre centimetre millimetre".split(" ")) {
            pair(word, word.dropLast(2) + "er", "s")
        }
        pair("centred", "centered")
        pair("centring", "centering")
        for (stem in (
            "organ real recogn apolog critic emphas summar priorit author character civil colon custom final " +
                "general global harmon hospital legal maxim memor minim mobil modern normal optim popular privat " +
                "public revolution social special stabil standard symbol util visual categor capital central " +
                "familiar item personal sympath theor"
            ).split(" ")) {
            for (ending in listOf("e", "es", "ed", "ing", "ation", "ations", "er", "ers")) {
                put("${stem}is$ending", "${stem}iz$ending")
            }
        }
        for (stem in "anal paral catal".split(" ")) {
            for (ending in listOf("e", "es", "ed", "ing")) put("${stem}ys$ending", "${stem}yz$ending")
        }
        for (word in "travel cancel label model signal fuel level".split(" ")) {
            for (ending in listOf("ed", "ing", "er", "ers")) put("${word}l$ending", "$word$ending")
        }
        pair("counsellor", "counselor", "s")
        pair("jewellery", "jewelry")
        for ((british, american) in listOf(
            "enrol" to "enroll", "enrolment" to "enrollment", "fulfil" to "fulfill", "fulfilment" to "fulfillment",
            "instalment" to "installment", "skilful" to "skillful", "wilful" to "willful", "distil" to "distill",
            "instil" to "instill", "defence" to "defense", "offence" to "offense", "pretence" to "pretense",
            "paediatric" to "pediatric", "encyclopaedia" to "encyclopedia", "anaemia" to "anemia",
            "manoeuvre" to "maneuver", "programme" to "program", "catalogue" to "catalog", "dialogue" to "dialog",
            "grey" to "gray", "tyre" to "tire", "kerb" to "curb", "pyjamas" to "pajamas", "cosy" to "cozy",
            "sceptical" to "skeptical", "sceptic" to "skeptic", "ageing" to "aging", "judgement" to "judgment",
            "acknowledgement" to "acknowledgment", "plough" to "plow", "mould" to "mold",
            "moustache" to "mustache", "aeroplane" to "airplane", "aluminium" to "aluminum",
            "yoghurt" to "yogurt", "doughnut" to "donut", "maths" to "math", "towards" to "toward",
            "amongst" to "among", "whilst" to "while", "learnt" to "learned", "burnt" to "burned",
            "dreamt" to "dreamed", "spelt" to "spelled", "smelt" to "smelled", "spoilt" to "spoiled",
            "leapt" to "leaped", "knelt" to "kneeled", "spilt" to "spilled",
        )) {
            pair(british, american, "s")
        }
    }
}
