package com.arashsajjadi.vocabsprig.tutor

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Output caps: routine prose, structured evaluation and a requested longer explanation. */
object OutputCap {
    const val PROSE = 96
    const val EVALUATION = 192
    const val DETAILED = 256
}

enum class TutorTask(val key: String, val maxOutputTokens: Int = OutputCap.PROSE) {
    GREET("greet_local"),
    EXPLAIN_WORD("explain_word"),
    COMPARE_WORDS("compare_words"),
    CHECK_GRAMMAR("check_grammar"),
    EXPLAIN_COLLOCATION("explain_collocation"),
    PRACTICE("generate_challenge"),
    EVALUATE_SENTENCE("evaluate_sentence", OutputCap.EVALUATION),
    EVALUATE_PARAGRAPH("evaluate_paragraph", OutputCap.EVALUATION),
    SIMPLIFY("simplify_explanation"),
    EXPLAIN_DIFFERENTLY("explain_differently"),
    CHECK_UNDERSTANDING("check_understanding"),
    DETAILED("explain_word", OutputCap.DETAILED),
    FOLLOW_UP("follow_up"),
    CHAT("free_tutor_chat"),
}

@Serializable
private data class PromptFile(val version: String, val system: String, val tasks: Map<String, String>)

/** The shipped instructions, versioned so a saved message records which text produced it. */
class PromptRegistry(source: String) {
    private val file = Json.decodeFromString(PromptFile.serializer(), source)

    init {
        val missing = TutorTask.entries.map { it.key }.filterNot(file.tasks::containsKey)
        require(missing.isEmpty()) { "Prompts missing: $missing" }
    }

    val version: String get() = file.version

    /** The base instructions followed by exactly one task instruction. */
    fun system(task: TutorTask): String = "${file.system}\n\nTask: ${file.tasks.getValue(task.key)}"

    companion object {
        const val ASSET = "tutor/prompts.json"
    }
}
