package com.arashsajjadi.vocabsprig.tutor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val TARGET = listOf(TargetWord("mitigate", listOf("mitigates", "mitigated", "mitigating")))

internal fun record(
    grammar: String = "correct",
    wording: String = "natural",
    required: Boolean = false,
    corrected: String? = null,
    preserved: Boolean = true,
    improvement: String? = null,
    explanation: String = "Clear and natural.",
    usedAs: String = "verb",
    meaning: String = "intended",
): String {
    fun text(value: String?) = if (value == null) "null" else "\"$value\""
    return """{"used_as":"$usedAs","meaning":"$meaning","grammar":"$grammar","word_choice":"$wording",""" +
        """"register":"neutral","correction_required":$required,"corrected_sentence":${text(corrected)},""" +
        """"meaning_preserved":$preserved,"explanation":"$explanation","optional_improvement":${text(improvement)}}"""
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
    fun anExplanationThatSwapsAWordForItselfIsNotShown() {
        val attempt = "Trees mitigates the heat in summer."
        fun explained(explanation: String) = (
            valid(
                record(
                    grammar = "incorrect", required = true, corrected = "Trees mitigate the heat in summer.",
                    explanation = explanation,
                ),
                attempt,
            ) as Parsed.Valid
            ).evaluation.explanation
        assertEquals(
            "Compare the corrected sentence with yours.",
            explained("The verb 'mitigate' was used instead of 'mitigate' to fit the subject."),
        )
        // Two different words, or the same word with other capitals, say something.
        listOf(
            "'mitigates' was used instead of 'mitigate'.",
            "Write 'Trees' instead of 'trees' at the start.",
        ).forEach { assertEquals(it, explained(it)) }
    }

    @Test
    fun contradictionsAreRejected() {
        invalid(record(required = true, corrected = "Trees mitigate summer heat."))
        invalid(record(grammar = "incorrect"))
        invalid(record(wording = "unnatural"))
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
            record(wording = "unnatural", required = true, corrected = "I suggest we leave early."),
            attempt = "I mitigate we leave early.",
        )
    }

    private fun appeal(raw: String, attempt: String) = EvaluationParser.parse(
        raw, attempt, listOf(TargetWord("appeal", listOf("appeals", "appealed"))), WordClass.NOUN,
    ).let { (it as Parsed.Valid).evaluation }

    @Test
    fun aCorrectSentenceInAnotherWordClassIsNotCalledWrong() {
        val e = appeal(
            record(
                wording = "unnatural", required = true, usedAs = "verb",
                corrected = "We filed an appeal against the decision.",
            ),
            "We appealed the decision.",
        )
        assertEquals(false, e.correctionRequired)
        assertNull(e.correctedSentence)
        assertEquals("We filed an appeal against the decision.", e.optionalImprovement)
        assertEquals(Outcome.OTHER_CLASS, Verdict.of(e, WordClass.NOUN, targeted = true))
    }

    @Test
    fun aMisusedWordWhoseOnlyFixSaysSomethingElseIsReportedWithoutTheFix() {
        val attempt = "The nurse mitigated him from his chair."
        val evaluation = (
            valid(
                record(
                    grammar = "incorrect", wording = "unnatural", required = true, preserved = false,
                    corrected = "The nurse helped him out of his chair.",
                ),
                attempt,
            ) as Parsed.Valid
            ).evaluation
        assertNull(evaluation.correctedSentence)
        assertEquals(Outcome.NEEDS_CHANGE, Verdict.of(evaluation, WordClass.VERB, targeted = true))
        assertEquals(false, Verdict.wordUse(evaluation, WordClass.VERB, attempt, TARGET.single()))
        // A confused word: grammatical, in another meaning, and the fix swaps in the word the learner meant.
        val confused = (
            valid(
                record(
                    wording = "unnatural", meaning = "different", required = true, preserved = false,
                    corrected = "Many birds migrate south in winter.",
                ),
                "Many birds mitigate south in winter.",
            ) as Parsed.Valid
            ).evaluation
        assertNull(confused.correctedSentence)
        assertEquals(Outcome.NEEDS_CHANGE, Verdict.of(confused, WordClass.VERB, targeted = true))
        // Not for grammatical text in the intended meaning, nor when the fix keeps the word.
        invalid(record(wording = "unnatural", required = true, preserved = false, corrected = "Trees cool summers."))
        invalid(
            record(
                grammar = "incorrect", wording = "unnatural", required = true, preserved = false,
                corrected = "Trees mitigate heat.",
            ),
            "Trees mitigates the heat in summer.",
        )
    }

    @Test
    fun anUnchangedCorrectionOfAnOffTaskSentenceMeansItStands() {
        val e = appeal(
            record(
                grammar = "incorrect", wording = "unnatural", required = true, usedAs = "noun", meaning = "different",
                corrected = "The film has a wide appeal.",
            ),
            "The film has a wide appeal.",
        )
        assertEquals(false, e.correctionRequired)
        assertNull(e.correctedSentence)
        assertEquals(Outcome.OTHER_MEANING, Verdict.of(e, WordClass.NOUN, targeted = true))
    }

    @Test
    fun aRealErrorStaysAnErrorInAnyWordClass() {
        val e = appeal(
            record(grammar = "incorrect", required = true, usedAs = "verb", corrected = "We appealed the decision."),
            "We appealed to the decision.",
        )
        assertEquals("We appealed the decision.", e.correctedSentence)
        assertEquals(Outcome.NEEDS_CHANGE, Verdict.of(e, WordClass.NOUN, targeted = true))
    }

    @Test
    fun anotherMeaningKeepsACorrectionOnlyWhenTheWordingIsWrong() {
        val fine = appeal(
            record(usedAs = "noun", meaning = "different", required = true, corrected = "The film has a broad appeal."),
            "The film has a wide appeal.",
        )
        assertEquals(Outcome.OTHER_MEANING, Verdict.of(fine, WordClass.NOUN, targeted = true))
        val wrong = appeal(
            record(
                usedAs = "noun", meaning = "different", wording = "unnatural", required = true,
                corrected = "The appeal of the city is obvious.",
            ),
            "The appeal to the city is obvious.",
        )
        assertEquals(Outcome.NEEDS_CHANGE, Verdict.of(wrong, WordClass.NOUN, targeted = true))
    }

    @Test
    fun doubtIsNeverReportedAsAnError() {
        fun outcome(raw: String, expected: WordClass? = WordClass.VERB, targeted: Boolean = true) =
            Verdict.of((parse(raw) as Parsed.Valid).evaluation, expected, targeted)

        assertEquals(Outcome.CORRECT, outcome(record()))
        assertEquals(Outcome.UNSURE, outcome(record(grammar = "uncertain")))
        assertEquals(Outcome.UNSURE, outcome(record(meaning = "unsure")))
        assertEquals(Outcome.UNSURE, outcome(record(usedAs = "unsure")))
        // Free writing has no word to check, so only its English is judged.
        assertEquals(Outcome.CORRECT, outcome(record(usedAs = "unsure", meaning = "unsure"), null, targeted = false))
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
            "used_as", "meaning", "grammar", "word_choice", "register", "correction_required", "corrected_sentence",
            "meaning_preserved", "explanation", "optional_improvement",
        ).forEach { assertTrue(it, "\"$it\"" in EvaluationParser.schema) }
    }
}
