package com.arashsajjadi.vocabsprig.tutor

/** Plain rules for how a learner's text is checked, so the same text always goes the same way. */
object TutorRouting {
    private val sentenceEnd = Regex("(?<=[.!?])\\s+")

    fun sentences(text: String): List<String> = text.trim().split(sentenceEnd).filter { it.isNotBlank() }

    /** Two or more sentences are checked as a paragraph: one problem at a time. */
    fun checkTask(attempt: String): TutorTask =
        if (sentences(attempt).size > 1) TutorTask.EVALUATE_PARAGRAPH else TutorTask.EVALUATE_SENTENCE
}
