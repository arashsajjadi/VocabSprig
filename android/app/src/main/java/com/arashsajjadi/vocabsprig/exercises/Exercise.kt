package com.arashsajjadi.vocabsprig.exercises

import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.Skill
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** How the learner answers. Each interaction has one renderer and one grading rule. */
enum class Interaction {
    /** Pick one option. */
    CHOICE,
    /** Type a word or phrase. */
    TYPED,
    /** Put sentence parts in order. */
    ORDER,
    /** Match words to meanings. */
    MATCH,
    /** Fix a sentence or say it needs no change. */
    CORRECTION,
    /** Type the sentence that was played. */
    DICTATION,
    /** Write freely; formative feedback only. */
    WRITE,
    /** Speak; recorded and compared, formative unless a validated scorer is present. */
    SPEAK,
    /** A short, bounded conversation. */
    DIALOGUE,
}

/** The 29 exercise modes. [seconds] is a cold-start time estimate, replaced by measured medians. */
enum class ExerciseType(
    val code: String,
    val title: String,
    val interaction: Interaction,
    val channel: Channel?,
    val skill: Skill?,
    val seconds: Int,
) {
    WORD_RECOGNITION("E01", "Real word", Interaction.CHOICE, Channel.RECEPTIVE, null, 10),
    MEANING_IN_CONTEXT("E02", "Meaning in context", Interaction.CHOICE, Channel.RECEPTIVE, null, 20),
    DEFINITION_RECALL("E03", "Recall the word", Interaction.TYPED, Channel.PRODUCTIVE, null, 25),
    MATCHING("E04", "Match meanings", Interaction.MATCH, Channel.RECEPTIVE, null, 40),
    WORD_FORMATION("E05", "Word forms", Interaction.TYPED, null, Skill.WORD_FORMATION, 25),
    CLOZE("E06", "Fill the gap", Interaction.TYPED, Channel.PRODUCTIVE, null, 25),
    SENTENCE_BUILDING("E07", "Build the sentence", Interaction.ORDER, null, Skill.USAGE, 35),
    ERROR_CORRECTION("E08", "Correct the sentence", Interaction.CORRECTION, null, Skill.USAGE, 40),
    PARAPHRASE("E09", "Paraphrase", Interaction.WRITE, null, Skill.USAGE, 90),
    COLLOCATION("E10", "Collocation", Interaction.CHOICE, null, Skill.COLLOCATION, 20),
    DICTATION("E11", "Dictation", Interaction.DICTATION, null, Skill.SPELLING, 45),
    LISTEN_AND_CHOOSE("E12", "Listen and choose", Interaction.CHOICE, Channel.RECEPTIVE, Skill.LISTENING, 25),
    LISTEN_AND_COMPLETE("E13", "Listen and complete", Interaction.TYPED, null, Skill.LISTENING, 35),
    LISTEN_AND_SUMMARISE("E14", "Summarise what you heard", Interaction.WRITE, null, Skill.LISTENING, 150),
    READING_COMPREHENSION("E15", "Comprehension", Interaction.CHOICE, null, Skill.READING, 45),
    INFER_MEANING("E16", "Infer the meaning", Interaction.CHOICE, Channel.RECEPTIVE, Skill.READING, 40),
    READ_ALOUD("E17", "Read aloud", Interaction.SPEAK, null, Skill.PRONUNCIATION, 30),
    REPEAT_AFTER_MODEL("E18", "Listen and repeat", Interaction.SPEAK, null, Skill.PRONUNCIATION, 30),
    SHADOWING("E19", "Shadowing", Interaction.SPEAK, null, Skill.PRONUNCIATION, 30),
    MINIMAL_PAIRS("E20", "Which sound?", Interaction.CHOICE, null, Skill.PRONUNCIATION, 15),
    ORIGINAL_SENTENCE("E21", "Your own sentence", Interaction.WRITE, null, Skill.USAGE, 60),
    SPOKEN_SENTENCE("E22", "Say your own sentence", Interaction.SPEAK, null, Skill.USAGE, 60),
    SITUATIONAL_RESPONSE("E23", "Respond to a situation", Interaction.WRITE, null, Skill.REGISTER, 300),
    CONVERSATION("E24", "Conversation", Interaction.DIALOGUE, null, Skill.REGISTER, 240),
    PARAGRAPH("E25", "Write a paragraph", Interaction.WRITE, null, Skill.REGISTER, 420),
    PRESENTATION("E26", "Short talk", Interaction.SPEAK, null, Skill.REGISTER, 180),
    DELAYED_RECALL("E27", "Recall after a break", Interaction.TYPED, Channel.PRODUCTIVE, null, 30),
    /** One definition and four words: how a word not yet taught is first asked about. */
    WORD_CHOICE("E28", "Which word?", Interaction.CHOICE, Channel.RECEPTIVE, null, 12),
    /** The starting-point check only: comparable single words, never used in a lesson. */
    SCREEN_CHOICE("E29", "Which word?", Interaction.CHOICE, Channel.RECEPTIVE, null, 12),
    ;

    companion object {
        private val byCode = entries.associateBy { it.code }
        fun of(code: String): ExerciseType? = byCode[code]
    }
}

/** Version 1 of the exercise payload written by the dataset builder and lexpack authors. */
@Serializable
data class ExercisePayload(
    val prompt: String = "",
    val title: String? = null,
    val text: String? = null,
    val options: List<String> = emptyList(),
    val correct: Int? = null,
    val explanation: String? = null,
    val targets: List<String> = emptyList(),
    val accepted: List<String> = emptyList(),
    /** Other words for the meaning. Typing one asks for another try instead of counting as a miss. */
    val synonyms: List<String> = emptyList(),
    val hint: String? = null,
    /** Text to speak with the local voice. */
    val audio: String? = null,
    val term: String? = null,
    val definition: String? = null,
    val parts: List<String> = emptyList(),
    val orders: List<List<Int>> = emptyList(),
    val unchanged: Boolean = false,
    val reference: String? = null,
    val points: List<String> = emptyList(),
    val speakSeconds: Int? = null,
    val prepSeconds: Int? = null,
    val minutes: Int? = null,
    val turns: Int? = null,
    val opening: String? = null,
    /** A dialogue partner's later lines, one before each further reply. */
    val followUps: List<String> = emptyList(),
    val partner: String? = null,
    val scene: String? = null,
    val sceneDescription: String? = null,
    /** Pictures for a description task, by drawable name; [sceneDescription] says them in words. */
    val images: List<String> = emptyList(),
    val chart: ChartSpec? = null,
    val skill: String? = null,
    val questionType: String? = null,
    val task: String? = null,
)

/** A chart or process diagram shown with a task. A process has labels (its steps) and no values. */
@Serializable
data class ChartSpec(
    val kind: ChartKind,
    val title: String,
    val labels: List<String>,
    val values: List<Double> = emptyList(),
    val unit: String = "",
)

@Serializable
enum class ChartKind {
    @SerialName("pie") PIE,
    @SerialName("bar") BAR,
    @SerialName("line") LINE,
    @SerialName("process") PROCESS,
}

/** A playable exercise with a stable identity. */
data class Exercise(
    val id: String,
    val revision: Int,
    val type: ExerciseType,
    val senseId: String?,
    val passageId: String?,
    /** Items in one content family are too similar to count as independent evidence. */
    val family: String,
    val partition: String,
    val payload: ExercisePayload,
) {
    val channel: Channel? get() = if (type == ExerciseType.INFER_MEANING && senseId == null) null else type.channel

    companion object {
        const val PAYLOAD_VERSION = 1
    }
}
