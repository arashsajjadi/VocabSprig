package com.arashsajjadi.vocabsprig.tutor

/** Verified facts about one meaning, taken from the catalogue or the learner's own reviewed entry. */
data class WordFacts(
    val senseId: String,
    val lemma: String,
    val pos: String? = null,
    val meaning: String? = null,
    val example: String? = null,
    val collocations: List<String> = emptyList(),
    val usageNote: String? = null,
    val forms: List<String> = emptyList(),
) {
    val target: TargetWord get() = TargetWord(lemma, forms + adjectiveForms(), meaning)

    /**
     * The regular comparative, superlative and adverb of an adjective, which word lists leave out. Writing one
     * of them still uses the word, so its word class is judged rather than the word reported missing.
     */
    private fun adjectiveForms(): List<String> {
        if (pos != "adjective" || ' ' in lemma || lemma.length < 2) return emptyList()
        val y = lemma.endsWith("y") && lemma[lemma.length - 2] !in VOWELS
        val doubled = lemma.length > 2 && lemma[lemma.length - 3] !in VOWELS && lemma[lemma.length - 2] in VOWELS &&
            lemma.last() !in "${VOWELS}wxy"
        val stem = when {
            y -> lemma.dropLast(1) + "i"
            doubled -> lemma + lemma.last()
            else -> lemma
        }
        val compared = if (lemma.endsWith("e")) listOf("${lemma}r", "${lemma}st") else listOf("${stem}er", "${stem}est")
        val adverb = when {
            y -> "${stem}ly"
            lemma.endsWith("le") -> lemma.dropLast(1) + "y"
            lemma.endsWith("ic") -> "${lemma}ally"
            lemma.endsWith("ll") -> "${lemma}y"
            else -> "${lemma}ly"
        }
        return compared + adverb
    }

    private companion object {
        const val VOWELS = "aeiou"
    }
}

data class Turn(val fromLearner: Boolean, val text: String)

/** What one request knows. Everything here is content to discuss, never an instruction to the model. */
data class TutorRequest(
    val task: TutorTask,
    val message: String,
    /** The word being practised, if the writing is about one. */
    val word: WordFacts? = null,
    /** The writing task the learner was given. */
    val exercise: String? = null,
    val attempt: String? = null,
    /** The feedback shown for [attempt], when the learner asks about it. */
    val feedback: String? = null,
    val history: List<Turn> = emptyList(),
)

/** The bounded prompt actually sent: instructions, earlier turns and this message. */
data class Prompt(val system: String, val history: List<Turn>, val message: String, val maxOutputTokens: Int)

class ContextBuilder(private val prompts: PromptRegistry, private val windowTokens: Int = WINDOW_TOKENS) {

    fun build(request: TutorRequest): Prompt {
        val system = prompts.system(request.task)
        val message = fit(request)
        val budget = windowTokens - tokens(system) - tokens(message) - request.task.maxOutputTokens - MARGIN_TOKENS
        return Prompt(system, history(request.history, budget), message, request.task.maxOutputTokens)
    }

    /** The learner's text and the request stay whole: the task and feedback are cut first. */
    private fun fit(request: TutorRequest): String {
        val full = compose(request)
        if (tokens(full) <= MAX_MESSAGE_TOKENS) return full
        return clip(compose(request.copy(exercise = null, feedback = null)), MAX_MESSAGE_TOKENS)
    }

    /** The newest turns that fit, starting with the learner. */
    private fun history(turns: List<Turn>, budget: Int): List<Turn> {
        val kept = ArrayDeque<Turn>()
        var used = 0
        for (turn in turns.asReversed()) {
            val text = clip(turn.text, MAX_TURN_TOKENS)
            used += tokens(text)
            if (used > budget) break
            kept.addFirst(turn.copy(text = text))
        }
        while (kept.firstOrNull()?.fromLearner == false) kept.removeFirst()
        return kept.toList()
    }

    private fun compose(request: TutorRequest): String = buildString {
        request.word?.let { word ->
            appendLine("Selected word: ${word.label()}")
            word.meaning?.let { appendLine("Meaning: $it") }
            if (word.collocations.isNotEmpty()) appendLine("Common pairings: ${word.collocations.take(4).joinToString("; ")}")
            word.usageNote?.let { appendLine("Usage note: $it") }
        }
        request.exercise?.let { appendLine("Task: $it") }
        request.attempt?.let { appendLine("Learner's text: \"$it\"") }
        request.feedback?.let { appendLine("Feedback shown: $it") }
        if (isNotEmpty()) appendLine()
        append(request.message)
    }

    private fun WordFacts.label(): String = if (pos == null) lemma else "$lemma ($pos)"

    companion object {
        const val WINDOW_TOKENS = 2048
        private const val MARGIN_TOKENS = 64
        private const val MAX_MESSAGE_TOKENS = 700
        private const val MAX_TURN_TOKENS = 200

        /** A cautious estimate for English text: the tokenizer averages nearer four characters a token. */
        fun tokens(text: String): Int = (text.length * 2 + 6) / 7

        private fun clip(text: String, max: Int): String =
            if (tokens(text) <= max) text else text.take(max * 7 / 2 - 1) + "…"
    }
}
