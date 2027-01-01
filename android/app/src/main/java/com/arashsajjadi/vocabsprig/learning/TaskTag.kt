package com.arashsajjadi.vocabsprig.learning

import com.arashsajjadi.vocabsprig.exercises.ExerciseType
import com.arashsajjadi.vocabsprig.exercises.Interaction

/** The goal for an exam or purpose the app does not model. */
const val CUSTOM_PROFILE = "custom"

/** Kinds of task a custom goal can ask for, across every exam's practice. No official mapping is claimed. */
enum class TaskTag(val id: String, val title: String) {
    SPEAKING("speaking", "Speaking"),
    WRITING("writing", "Writing"),
    READING("reading", "Reading"),
    LISTENING("listening", "Listening"),
    WORDS("words", "Words in context");

    companion object {
        private val WORD_ITEMS = setOf(
            ExerciseType.WORD_RECOGNITION, ExerciseType.WORD_FORMATION, ExerciseType.CLOZE, ExerciseType.COLLOCATION,
        )

        fun fromId(id: String): TaskTag? = entries.firstOrNull { it.id == id }

        /** The kind of one catalogue item from its type, how it is presented and, for passages, the skill. */
        fun of(type: ExerciseType, modality: String, skill: String?): TaskTag? = when {
            modality == "speech" -> SPEAKING
            modality == "audio" -> LISTENING
            skill == "reading" || type == ExerciseType.LISTEN_AND_SUMMARISE -> READING
            type.interaction == Interaction.WRITE -> WRITING
            type in WORD_ITEMS -> WORDS
            else -> null
        }
    }
}
