package com.arashsajjadi.vocabsprig.tutor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private val TARGET = listOf(TargetWord("mitigate", listOf("mitigates", "mitigated", "mitigating")))

internal fun record(
    grammar: String = "correct",
    usage: String = "correct",
    required: Boolean = false,
    corrected: String? = null,
    preserved: Boolean = true,
    improvement: String? = null,
    explanation: String = "Clear and natural.",
): String {
    fun text(value: String?) = if (value == null) "null" else "\"$value\""
    return """{"grammar":"$grammar","target_usage":"$usage","naturalness":"natural","register":"neutral",""" +
        """"correction_required":$required,"corrected_sentence":${text(corrected)},"meaning_preserved":$preserved,""" +
        """"optional_improvement":${text(improvement)},"explanation":"$explanation"}"""
}

class EvaluationParserTest {
    private fun parse(raw: String, attempt: String = "Trees mitigate the heat in summer.") =
        EvaluationParser.parse(raw, attempt, TARGET)

    private fun valid(raw: String, attempt: String = "Trees mitigate the heat in summer.") =
        parse(raw, attempt).also { assertTrue("$it", it is Parsed.Valid) }

    private fun invalid(raw: String, attempt: String = "Trees mitigate the heat in summer.") =
        parse(raw, attempt).also { assertTrue("$it", it is Parsed.Invalid) }

    @Test
    fun aCorrectSentenceNeedsNoChange() {
        val result = valid(record()) as Parsed.Valid
        assertEquals(false, result.evaluation.correctionRequired)
        valid("```json\n${record(improvement = "You could write summer heat.")}\n```")
    }

    @Test
    fun aRequiredChangeCarriesTheSmallestCorrection() {
        valid(
            record(grammar = "incorrect", required = true, corrected = "Trees mitigate the heat in summer."),
            attempt = "Trees mitigates the heat in summer.",
        )
        // Capitals and punctuation alone are still corrections.
        valid(
            record(grammar = "incorrect", required = true, corrected = "Trees mitigate the heat, and we enjoy it."),
            attempt = "trees mitigate the heat and we enjoy it",
        )
    }

    @Test
    fun contradictionsAreRejected() {
        invalid(record(required = true, corrected = "Trees mitigate summer heat."))
        invalid(record(grammar = "incorrect"))
        invalid(record(usage = "incorrect"))
        invalid(record(corrected = "Trees mitigate summer heat."))
        invalid(record(grammar = "incorrect", required = true, corrected = null))
        invalid(record(grammar = "incorrect", required = true, corrected = "Trees mitigate the heat in summer."))
    }

    @Test
    fun corrections_mustKeepTheMeaningAndTheWord() {
        val wrong = "Trees mitigates the heat in summer."
        invalid(record(grammar = "incorrect", required = true, corrected = "Trees mitigate heat.", preserved = false), wrong)
        invalid(
            record(grammar = "incorrect", required = true, corrected = "Shade from trees reduces summer temperatures a lot."),
            wrong,
        )
        invalid(record(grammar = "incorrect", required = true, corrected = "Trees reduce the heat in summer."), wrong)
        // Removing a misused word is a legitimate correction.
        valid(
            record(usage = "incorrect", required = true, corrected = "I suggest we leave early."),
            attempt = "I mitigate we leave early.",
        )
    }

    @Test
    fun onlyTheClosedRecordIsAccepted() {
        invalid(record().dropLast(1))
        invalid(record().replaceFirst("{", "{\"score\":9,"))
        invalid(record().replace("\"register\":\"neutral\",", ""))
        invalid(record().replace("\"grammar\":\"correct\"", "\"grammar\":\"perfect\""))
        invalid("Sure! Here is the record: ${record()}")
        invalid("")
    }

    @Test
    fun unsafeOrOverlongTextIsRejected() {
        invalid(record(explanation = "See https://example.com"))
        invalid(record(explanation = "a".repeat(401)))
        invalid(record(explanation = "  "))
        invalid(record(improvement = ""))
    }

    @Test
    fun aParagraphIsCorrectedOneSentenceAtATime() {
        val paragraph = "We moved here in May. The neighbours is friendly. Trees mitigate the heat in our street."
        fun change(corrected: String) = record(grammar = "incorrect", required = true, corrected = corrected)

        valid(change("The neighbours are friendly."), paragraph)
        valid(change("We moved here in May. The neighbours are friendly. Trees mitigate the heat in our street."), paragraph)
        invalid(change("The neighbours is friendly."), paragraph)
        invalid(change("Everyone who lives on this block has been very kind to us."), paragraph)
    }

    @Test
    fun theRuntimeSchemaListsEveryField() {
        listOf(
            "grammar", "target_usage", "naturalness", "register", "correction_required", "corrected_sentence",
            "meaning_preserved", "optional_improvement", "explanation",
        ).forEach { assertTrue(it, "\"$it\"" in EvaluationParser.schema) }
    }
}
