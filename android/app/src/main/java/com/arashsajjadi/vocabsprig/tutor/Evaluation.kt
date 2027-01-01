package com.arashsajjadi.vocabsprig.tutor

import com.arashsajjadi.vocabsprig.exercises.Grader
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
enum class Judgement {
    @SerialName("correct") CORRECT,
    @SerialName("incorrect") INCORRECT,
    @SerialName("uncertain") UNCERTAIN,
}

/** The word class the learner gave the practised word. */
@Serializable
enum class WordClass {
    @SerialName("noun") NOUN,
    @SerialName("verb") VERB,
    @SerialName("adjective") ADJECTIVE,
    @SerialName("adverb") ADVERB,
    @SerialName("phrase") PHRASE,
    @SerialName("unsure") UNSURE,
}

/** Whether the practised word carries the meaning being practised. */
@Serializable
enum class SenseMatch {
    @SerialName("intended") INTENDED,
    @SerialName("different") DIFFERENT,
    @SerialName("unsure") UNSURE,
}

@Serializable
enum class Wording {
    @SerialName("natural") NATURAL,
    @SerialName("unnatural") UNNATURAL,
    @SerialName("unsure") UNSURE,
}

@Serializable
enum class Formality {
    @SerialName("formal") FORMAL,
    @SerialName("neutral") NEUTRAL,
    @SerialName("informal") INFORMAL,
}

/** The model's formative judgement of one sentence or paragraph. It never changes review dates. */
@Serializable
data class Evaluation(
    @SerialName("used_as") val usedAs: WordClass,
    val meaning: SenseMatch,
    val grammar: Judgement,
    @SerialName("word_choice") val wordChoice: Wording,
    val register: Formality,
    @SerialName("correction_required") val correctionRequired: Boolean,
    @SerialName("corrected_sentence") val correctedSentence: String?,
    @SerialName("meaning_preserved") val meaningPreserved: Boolean,
    val explanation: String,
    @SerialName("optional_improvement") val optionalImprovement: String?,
) {
    /**
     * The record once the text alone is found acceptable English: the word was only used as another word
     * class, which is off the task and not an error. The dropped correction may show how to use it as asked.
     */
    fun onlyOffTask(): Evaluation = copy(
        grammar = Judgement.CORRECT,
        wordChoice = Wording.NATURAL,
        correctionRequired = false,
        correctedSentence = null,
        meaningPreserved = true,
        optionalImprovement = correctedSentence,
    )

    /** The record when a second look finds the text acceptable after all: unsure, never "wrong". */
    fun disputed(): Evaluation = copy(
        grammar = Judgement.UNCERTAIN,
        wordChoice = if (wordChoice == Wording.UNNATURAL) Wording.UNSURE else wordChoice,
        correctionRequired = false,
        correctedSentence = null,
        meaningPreserved = true,
        optionalImprovement = correctedSentence,
        explanation = "I couldn't confirm this needs changing, so I'm not marking it wrong.",
    )
}

@Serializable
private data class Acceptability(val acceptable: Boolean)

sealed interface Parsed {
    data class Valid(val evaluation: Evaluation) : Parsed
    data class Invalid(val reason: String) : Parsed
}

object EvaluationParser {
    private const val MAX_SENTENCE = 700
    private const val MAX_EXPLANATION = 400

    /** A correction may change about half the words; more than that is a rewrite, not a correction. */
    private const val MIN_ALLOWED_EDITS = 4

    /** "'plant' was used instead of 'plant'": the same word, with the same capitals, quoted on both sides. */
    private val SAME_FOR_SAME =
        Regex("""['"‘“]([^'"‘’“”]{1,40})['"’”][^.!?'"‘’“”]{0,40}\b(?i:instead of)\s+['"‘“]\1['"’”]""")

    // Why a record is rejected, with what the retry asks for instead.
    private const val SHORT = "Keep every value short."
    private val advice = mapOf(
        "a correction without a required change" to "When correction_required is false, corrected_sentence must be null.",
        "an error without a correction" to
            "If grammar is incorrect or word_choice unnatural, set correction_required to true and give corrected_sentence.",
        "a required change without a correction" to "Give corrected_sentence, or set correction_required to false.",
        "a change to a correct sentence" to
            "If grammar is correct and word_choice natural, set correction_required to false.",
        "the correction changes the meaning" to "Keep the learner's meaning in corrected_sentence.",
        "the correction changes nothing" to
            "Your corrected_sentence repeated the learner's words. Change the wrong words, or if nothing is wrong " +
            "set correction_required to false and corrected_sentence to null.",
        "the correction rewrites the sentence" to "Change only the words that are wrong.",
        "the correction drops the word being practised" to "Keep the Selected word in corrected_sentence.",
    )

    fun retryAdvice(rejection: String): String = advice[rejection] ?: SHORT

    private val json = Json { ignoreUnknownKeys = false; isLenient = false }

    /** The record as a closed schema, so decoding can only produce it. The order is the order it is judged in. */
    val schema: String = """
        {"type":"object","additionalProperties":false,
         "required":["used_as","meaning","grammar","word_choice","register","correction_required",
                     "corrected_sentence","meaning_preserved","explanation","optional_improvement"],
         "properties":{
          "used_as":{"type":"string","enum":["noun","verb","adjective","adverb","phrase","unsure"]},
          "meaning":{"type":"string","enum":["intended","different","unsure"]},
          "grammar":{"type":"string","enum":["correct","incorrect","uncertain"]},
          "word_choice":{"type":"string","enum":["natural","unnatural","unsure"]},
          "register":{"type":"string","enum":["formal","neutral","informal"]},
          "correction_required":{"type":"boolean"},
          "corrected_sentence":{"anyOf":[{"type":"string"},{"type":"null"}]},
          "meaning_preserved":{"type":"boolean"},
          "explanation":{"type":"string"},
          "optional_improvement":{"anyOf":[{"type":"string"},{"type":"null"}]}
         }}
    """.trimIndent()

    /** The shape of the second look at a proposed correction. */
    val verdictSchema: String = """
        {"type":"object","additionalProperties":false,"required":["acceptable"],
         "properties":{"acceptable":{"type":"boolean"}}}
    """.trimIndent()

    /** Whether the second look accepts the text as written; null when its answer can't be read. */
    fun acceptable(raw: String): Boolean? =
        runCatching { json.decodeFromString(Acceptability.serializer(), unfence(raw)).acceptable }.getOrNull()

    fun parse(raw: String, attempt: String, targets: List<TargetWord>, expected: WordClass? = null): Parsed {
        val text = unfence(raw)
        val record = runCatching { json.decodeFromString(Evaluation.serializer(), text) }
            .getOrElse { return Parsed.Invalid("not the expected record") }
        val evaluation = settle(record, attempt, targets, expected)
        problem(evaluation, attempt, targets, expected)?.let { return Parsed.Invalid(it) }
        // The correction can be sound when the words about it are not; those are not shown.
        val contradicted = evaluation.correctedSentence != null && SAME_FOR_SAME.containsMatchIn(evaluation.explanation)
        return Parsed.Valid(
            if (contradicted) evaluation.copy(explanation = "Compare the corrected sentence with yours.") else evaluation,
        )
    }

    /**
     * Some "corrections" are not corrections. One only swaps forms standard English allows: it becomes an
     * optional alternative. Another changes a correct sentence to fit the task, when the word was used in
     * another class or meaning, or repeats such a sentence unchanged: the sentence stands, and the verdict
     * reports the mismatch.
     */
    private fun settle(e: Evaluation, attempt: String, targets: List<TargetWord>, expected: WordClass?): Evaluation {
        if (!e.correctionRequired) return e
        val correction = e.correctedSentence?.takeIf { it.isNotBlank() } ?: return e
        // Grammatical English in another word class, or well worded in another meaning, is not wrong. Nor is an
        // off-task sentence the model could not change, whatever its other fields say.
        val correctButOffTask = e.grammar != Judgement.INCORRECT &&
            (Verdict.otherClass(e.usedAs, expected) || e.meaning == SenseMatch.DIFFERENT && e.wordChoice != Wording.UNNATURAL) ||
            offTask(e, expected) && spaced(correction) == spaced(corrected(attempt, correction))
        if (correctButOffTask) {
            // A "correction" to the class asked for is no fix, but may show how to use the word that way.
            val rewrite = correction.takeIf {
                Verdict.otherClass(e.usedAs, expected) && spaced(it) != spaced(corrected(attempt, it))
            }
            return e.copy(
                grammar = e.grammar.takeUnless { it == Judgement.INCORRECT } ?: Judgement.CORRECT,
                wordChoice = Wording.NATURAL, correctionRequired = false, correctedSentence = null, meaningPreserved = true,
                optionalImprovement = rewrite ?: e.optionalImprovement,
            )
        }
        // The practised word is wrong, or confused with another, and the fix offered says something else: keep
        // the verdict, not the fix.
        if (!e.meaningPreserved && e.wordChoice == Wording.UNNATURAL &&
            (e.grammar == Judgement.INCORRECT || e.meaning == SenseMatch.DIFFERENT) &&
            targets.any { it.usedIn(attempt) && !it.usedIn(correction) }
        ) {
            return e.copy(correctedSentence = null)
        }
        if (e.meaning == SenseMatch.DIFFERENT || e.wordChoice == Wording.UNNATURAL) return e
        val variations = Variants.only(corrected(attempt, correction), correction) ?: return e
        return e.copy(
            grammar = Judgement.CORRECT,
            correctionRequired = false,
            correctedSentence = null,
            meaningPreserved = true,
            optionalImprovement = e.optionalImprovement ?: correction,
            explanation = "Your sentence is fine. The only difference is " +
                "${variations.joinToString(", and ") { it.wording }}, which standard English allows either way.",
        )
    }

    /** The sentence uses the word in another meaning, or as another class than the task asks for. */
    private fun offTask(e: Evaluation, expected: WordClass?): Boolean =
        e.meaning == SenseMatch.DIFFERENT || Verdict.otherClass(e.usedAs, expected)

    private fun problem(e: Evaluation, attempt: String, targets: List<TargetWord>, expected: WordClass?): String? {
        val texts = listOfNotNull(e.correctedSentence, e.optionalImprovement, e.explanation)
        if (texts.any { OutputGuard.clean(it) == null }) return "unsafe or malformed text"
        if (e.explanation.isBlank() || e.explanation.length > MAX_EXPLANATION) return "explanation missing or too long"
        if (texts.any { it.length > MAX_SENTENCE }) return "text too long"
        if (e.optionalImprovement != null && e.optionalImprovement.isBlank()) return "empty improvement"
        if (!e.correctionRequired) {
            if (e.correctedSentence != null) return "a correction without a required change"
            if (e.grammar == Judgement.INCORRECT) return "an error without a correction"
            if (e.wordChoice == Wording.UNNATURAL && !offTask(e, expected)) return "an error without a correction"
            return null
        }
        val wrong = e.grammar == Judgement.INCORRECT || e.wordChoice == Wording.UNNATURAL
        val corrected = e.correctedSentence?.takeIf { it.isNotBlank() }
            // A fault may go uncorrected only when any fix would change what was said.
            ?: return if (wrong && !e.meaningPreserved) null else "a required change without a correction"
        if (!wrong) return "a change to a correct sentence"
        if (!e.meaningPreserved) return "the correction changes the meaning"
        val original = corrected(attempt, corrected)
        // Capitals and punctuation are real corrections, so only an identical text counts as no change.
        if (spaced(corrected) == spaced(original)) return "the correction changes nothing"
        val before = Grader.words(original)
        val after = Grader.words(corrected)
        if (wordEdits(before, after) > maxOf(MIN_ALLOWED_EDITS, before.size / 2)) return "the correction rewrites the sentence"
        val mayDrop = e.wordChoice == Wording.UNNATURAL || offTask(e, expected)
        if (!mayDrop && targets.any { it.usedIn(original) && !it.usedIn(corrected) }) {
            return "the correction drops the word being practised"
        }
        return null
    }

    /** The text a correction replaces: a paragraph is corrected one sentence at a time, or as a whole. */
    private fun corrected(attempt: String, correction: String): String {
        val after = Grader.words(correction)
        return (TutorRouting.sentences(attempt) + attempt).minBy { wordEdits(Grader.words(it), after) }
    }

    private fun wordEdits(a: List<String>, b: List<String>): Int {
        var previous = IntArray(b.size + 1) { it }
        for (i in 1..a.size) {
            val row = IntArray(b.size + 1)
            row[0] = i
            for (j in 1..b.size) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                row[j] = minOf(previous[j] + 1, row[j - 1] + 1, previous[j - 1] + cost)
            }
            previous = row
        }
        return previous[b.size]
    }

    private fun spaced(text: String) = text.trim().replace(Regex("\\s+"), " ")

    /** A model may wrap the record in a code fence; anything else around it is rejected. */
    private fun unfence(raw: String): String = raw.trim()
        .removePrefix("```json").removePrefix("```")
        .removeSuffix("```")
        .trim()
}
