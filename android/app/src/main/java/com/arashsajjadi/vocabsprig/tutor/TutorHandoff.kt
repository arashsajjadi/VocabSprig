package com.arashsajjadi.vocabsprig.tutor

/** What another screen passes to the tutor when it is opened from there. */
data class TutorHandoff(
    val senseId: String?,
    /** The exercise on screen, as the learner saw it, with the expected answer. */
    val exercise: String? = null,
    val attempt: String? = null,
    /** Asked straight away, for example "Why?". */
    val question: String? = null,
)
