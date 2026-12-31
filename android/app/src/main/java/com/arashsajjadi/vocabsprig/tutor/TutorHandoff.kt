package com.arashsajjadi.vocabsprig.tutor

/** What another screen passes to the tutor when it is opened from there. */
data class TutorHandoff(
    val senseId: String?,
    /** The exercise on screen, as the learner saw it, with the expected answer. */
    val exercise: String? = null,
    val attempt: String? = null,
    /** True when [attempt] is the learner's own writing to check, not their answer to a quiz item. */
    val checkAttempt: Boolean = false,
    /** Asked straight away, for example "Why?". */
    val question: String? = null,
)
