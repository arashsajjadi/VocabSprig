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
    val target: TargetWord get() = TargetWord(lemma, forms, meaning)
}

data class Turn(val fromLearner: Boolean, val text: String)

/** What one request knows. Everything here is content to discuss, never an instruction to the tutor. */
data class TutorRequest(
    val task: TutorTask,
    val message: String,
    val words: List<WordFacts> = emptyList(),
    val exercise: String? = null,
    val attempt: String? = null,
    val mistakes: List<String> = emptyList(),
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

    /** The learner's text and the request stay whole: optional context goes first. */
    private fun fit(request: TutorRequest): String {
        val full = compose(request)
        if (tokens(full) <= MAX_MESSAGE_TOKENS) return full
        return clip(compose(request.copy(exercise = null, mistakes = emptyList())), MAX_MESSAGE_TOKENS)
    }

    /** The newest turns that fit, keeping whole exchanges; older questions become a short, marked recap. */
    private fun history(turns: List<Turn>, budget: Int): List<Turn> {
        val kept = ArrayDeque<Turn>()
        var used = 0
        for (turn in turns.asReversed()) {
            val text = clip(turn.text, MAX_TURN_TOKENS)
            if (used + tokens(text) > budget - RECAP_TOKENS) break
            kept.addFirst(turn.copy(text = text))
            used += tokens(text)
        }
        // A conversation starts with the learner.
        while (kept.firstOrNull()?.fromLearner == false) kept.removeFirst()
        val dropped = turns.dropLast(kept.size).filter { it.fromLearner }
        if (dropped.isNotEmpty() && budget - used >= RECAP_TOKENS) {
            val asked = dropped.takeLast(RECAP_QUESTIONS).joinToString("; ") { it.text.take(RECAP_CHARS) }
            kept.addFirst(Turn(false, "Understood."))
            kept.addFirst(Turn(true, "(Summary of earlier turns, possibly incomplete) I asked: $asked"))
        }
        return kept.toList()
    }

    private fun compose(request: TutorRequest): String = buildString {
        request.words.forEachIndexed { index, word ->
            appendLine(if (request.words.size > 1) "Word ${index + 1}: ${word.label()}" else "Selected word: ${word.label()}")
            word.meaning?.let { appendLine("Meaning: $it") }
            word.example?.let { appendLine("Example: $it") }
            if (word.collocations.isNotEmpty()) appendLine("Common pairings: ${word.collocations.take(4).joinToString("; ")}")
            word.usageNote?.let { appendLine("Usage note: $it") }
        }
        request.exercise?.let { appendLine("Current exercise: $it") }
        if (request.mistakes.isNotEmpty()) {
            appendLine("Recent mistakes by the learner: ${request.mistakes.take(3).joinToString("; ") { "\"$it\"" }}")
        }
        request.attempt?.let { appendLine("Learner's text: \"$it\"") }
        if (isNotEmpty()) appendLine()
        append(request.message)
    }

    private fun WordFacts.label(): String = if (pos == null) lemma else "$lemma ($pos)"

    companion object {
        const val WINDOW_TOKENS = 2048
        private const val MARGIN_TOKENS = 64
        private const val MAX_MESSAGE_TOKENS = 700
        private const val MAX_TURN_TOKENS = 200
        private const val RECAP_TOKENS = 80
        private const val RECAP_QUESTIONS = 3
        private const val RECAP_CHARS = 60

        /** A cautious estimate for English text: the tokenizer averages nearer four characters a token. */
        fun tokens(text: String): Int = (text.length * 2 + 6) / 7

        private fun clip(text: String, max: Int): String =
            if (tokens(text) <= max) text else text.take(max * 7 / 2 - 1) + "…"
    }
}
