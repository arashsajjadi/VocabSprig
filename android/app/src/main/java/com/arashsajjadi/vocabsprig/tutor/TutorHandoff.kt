package com.arashsajjadi.vocabsprig.tutor

/** What another screen passes to sentence practice. */
data class TutorHandoff(
    val senseId: String?,
    /** The writing task the learner was given. */
    val task: String? = null,
    /** The learner's own writing, to check straight away. */
    val attempt: String? = null,
)
