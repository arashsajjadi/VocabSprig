package com.arashsajjadi.vocabsprig.tutor

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Output caps: routine prose, structured evaluation and a requested longer explanation. */
object OutputCap {
    const val PROSE = 96
    const val EVALUATION = 192
    const val DETAILED = 256
}

enum class TutorTask(val key: String, val maxOutputTokens: Int = OutputCap.PROSE, val format: String = "prose") {
    GREET("greet_local"),
    EXPLAIN_WORD("explain_word"),
    COMPARE_WORDS("compare_words"),
    CHECK_GRAMMAR("check_grammar"),
    EXPLAIN_COLLOCATION("explain_collocation"),
    PRACTICE("generate_challenge"),
    EVALUATE_SENTENCE("evaluate_sentence", OutputCap.EVALUATION, "sentence_record"),
    EVALUATE_PARAGRAPH("evaluate_paragraph", OutputCap.EVALUATION, "paragraph_record"),
    VERIFY_CORRECTION("verify_correction", OutputCap.PROSE, "verdict_record"),
    SIMPLIFY("simplify_explanation"),
    EXPLAIN_DIFFERENTLY("explain_differently"),
    CHECK_UNDERSTANDING("check_understanding"),
    DETAILED("explain_word", OutputCap.DETAILED, "detailed"),
    FOLLOW_UP("follow_up"),
    CHAT("free_tutor_chat"),
}

@Serializable
private data class PromptFile(
    val version: String,
    val system: String,
    val tasks: Map<String, String>,
    /** How each kind of reply is laid out, including the fields of a checked record. */
    val formats: Map<String, String>,
)

/** The shipped instructions, versioned so a saved message records which text produced it. */
class PromptRegistry(source: String) {
    private val file = Json.decodeFromString(PromptFile.serializer(), source)

    init {
        val missing = TutorTask.entries.map { it.key }.filterNot(file.tasks::containsKey) +
            TutorTask.entries.map { it.format }.filterNot(file.formats::containsKey)
        require(missing.isEmpty()) { "Prompts missing: ${missing.distinct()}" }
    }

    val version: String get() = file.version

    /** The base instructions, exactly one task instruction and the layout of the reply. */
    fun system(task: TutorTask): String =
        "${file.system}\n\nTask: ${file.tasks.getValue(task.key)}\n\n${file.formats.getValue(task.format)}"

    companion object {
        const val ASSET = "tutor/prompts.json"
    }
}
