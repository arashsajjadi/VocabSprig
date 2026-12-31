package com.arashsajjadi.vocabsprig.tutor

/** Decides which instruction a typed message needs. Plain rules, so the same message always goes the same way. */
object TutorRouting {
    /** "between X and Y", "X or Y", "X vs Y". */
    private val pair = Regex(
        "(?i)(?:between\\s+([\\p{L}'-]+)\\s+and\\s+([\\p{L}'-]+))|(?:\\b([\\p{L}'-]+)\\s+(?:and|or|vs\\.?|versus)\\s+([\\p{L}'-]+))",
    )

    private val givingUp = setOf("i don't know", "i do not know", "idk", "skip", "no idea")

    /** How a learner asks for something while a task is waiting, often without a question mark. */
    private val request = Regex(
        "(?i)^(please\\b|can you|could you|would you|explain\\b|give me|show me|tell me|help\\b|compare\\b|another\\b|" +
            "simpler\\b|test me|quiz me|i (still )?(don't|do not) understand|i'm (still )?confused|what\\b|why\\b|how\\b)",
    )

    private val sentenceEnd = Regex("(?<=[.!?])\\s+")

    /** "different" alone is not a comparison: "a different example" asks for another one. */
    private val comparison = Regex(
        "(?i)\\b(differ|differs|difference|compare|versus)\\b|\\bvs\\b|\\bdifferent (from|than)\\b|\\bhow (is|are)\\b.*\\bdifferent\\b",
    )

    fun taskFor(message: String, inThread: Boolean, hasWord: Boolean): TutorTask {
        val text = " ${message.lowercase()} "
        fun says(vararg phrases: String) = phrases.any { it in text }
        return when {
            says("test me", "quiz me", "give me a task") -> TutorTask.PRACTICE
            says("don't understand", "do not understand", "still confused", "not clear", "simpler") -> TutorTask.SIMPLIFY
            says("differently", "different example", "another example", "another way") -> TutorTask.EXPLAIN_DIFFERENTLY
            comparison.containsMatchIn(message) -> TutorTask.COMPARE_WORDS
            says("collocation", "goes with", "go with") -> TutorTask.EXPLAIN_COLLOCATION
            says("grammar") -> TutorTask.CHECK_GRAMMAR
            says("in detail", "explain more", "longer explanation") -> TutorTask.DETAILED
            gaveUp(message) -> TutorTask.SIMPLIFY
            inThread -> TutorTask.FOLLOW_UP
            hasWord -> TutorTask.EXPLAIN_WORD
            else -> TutorTask.CHAT
        }
    }

    fun gaveUp(message: String): Boolean = message.trim().trimEnd('.', '!').lowercase() in givingUp

    /**
     * A reply to a task is checked as an attempt. A question, giving up or a request for help is answered
     * instead, unless a request uses the word being practised and so may be the learner's sentence.
     */
    fun isAttempt(message: String, awaitingAnswer: Boolean, target: TargetWord? = null): Boolean =
        awaitingAnswer && !message.endsWith("?") && !gaveUp(message) &&
            (!request.containsMatchIn(message.trim()) || target?.usedIn(message) == true)

    /** Help given while a task is open leaves it open; only skipping it, or an attempt, closes it. */
    fun stillAwaiting(wasAwaiting: Boolean, task: TutorTask, message: String): Boolean =
        task == TutorTask.PRACTICE || task == TutorTask.CHECK_UNDERSTANDING ||
            (wasAwaiting && message.trim().trimEnd('.', '!').lowercase() != "skip")

    /** The words the message names as a pair, so both can be looked up. */
    fun comparedTerms(message: String): List<String> =
        pair.find(message)?.groupValues?.drop(1)?.filter { it.isNotEmpty() }.orEmpty()

    fun sentences(text: String): List<String> = text.trim().split(sentenceEnd).filter { it.isNotBlank() }

    /** Two or more sentences are checked as a paragraph: one problem at a time. */
    fun checkTask(attempt: String): TutorTask =
        if (sentences(attempt).size > 1) TutorTask.EVALUATE_PARAGRAPH else TutorTask.EVALUATE_SENTENCE
}
