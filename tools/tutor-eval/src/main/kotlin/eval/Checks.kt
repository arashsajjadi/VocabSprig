package eval

import com.arashsajjadi.vocabsprig.tutor.Assessment
import com.arashsajjadi.vocabsprig.tutor.Evaluation
import com.arashsajjadi.vocabsprig.tutor.Outcome

/** Automatic, documented checks of verdicts and corrections. They do not judge explanations. */
object Checks {
    fun normalise(text: String): String = text
        .replace('’', '\'').replace('‘', '\'').replace('“', '"').replace('”', '"')
        .replace(Regex("\\s+"), " ")
        .trim()

    /** Corrections compare by words and punctuation inside them; a missing final stop is not a different fix. */
    fun sameCorrection(a: String, b: String): Boolean =
        normalise(a).trimEnd('.', '!', '?').equals(normalise(b).trimEnd('.', '!', '?'), ignoreCase = true)

    /**
     * pass, fail, review (another correction than the references), abstain, invalid or error, with why.
     * An honest "not sure" is an abstention, except where the case itself is unclear.
     */
    fun grade(expect: Expect, assessment: Assessment, outcome: Outcome?): Pair<String, String> {
        if (assessment is Assessment.MissingTarget) {
            return if (expect == Expect.Missing) "pass" to "" else "fail" to "the word was not found"
        }
        if (assessment is Assessment.Unresolved) return "invalid" to assessment.reason
        val evaluation = (assessment as? Assessment.Judged)?.evaluation
        if (evaluation == null || outcome == null) return "error" to "no judgement"
        if (outcome == Outcome.UNSURE) return if (expect == Expect.Unclear) "pass" to "" else "abstain" to ""
        return when (expect) {
            Expect.NoChange -> if (outcome == Outcome.CORRECT) pass else "fail" to wrongClaim(outcome)
            is Expect.Usage -> when {
                expect.correct -> if (outcome == Outcome.CORRECT) pass else "fail" to wrongClaim(outcome)
                else -> if (outcome == Outcome.CORRECT) "fail" to "missed the wrong use" else pass
            }
            is Expect.OtherClass -> when (outcome) {
                Outcome.OTHER_CLASS ->
                    if (evaluation.usedAs.name.equals(expect.usedAs, ignoreCase = true)) pass else "fail" to "named the wrong class"
                Outcome.NEEDS_CHANGE -> "fail" to "corrected a correct sentence"
                Outcome.CORRECT -> "fail" to "missed the other class"
                else -> "fail" to wrongClaim(outcome)
            }
            Expect.OtherMeaning -> when (outcome) {
                Outcome.OTHER_MEANING -> pass
                Outcome.NEEDS_CHANGE -> "fail" to "corrected a correct sentence"
                Outcome.CORRECT -> "fail" to "missed the other meaning"
                else -> "fail" to wrongClaim(outcome)
            }
            is Expect.Correction -> correction(expect, evaluation, outcome)
            Expect.Unclear -> if (outcome == Outcome.CORRECT) pass else "fail" to "definite verdict on an unclear text"
            Expect.Missing -> "fail" to "judged although the word is missing"
        }
    }

    private val pass = "pass" to ""

    private fun wrongClaim(outcome: Outcome): String = when (outcome) {
        Outcome.NEEDS_CHANGE -> "corrected a correct sentence"
        Outcome.OTHER_CLASS -> "claimed another word class"
        Outcome.OTHER_MEANING -> "claimed another meaning"
        Outcome.CORRECT, Outcome.UNSURE -> ""
    }

    private fun correction(expect: Expect.Correction, evaluation: Evaluation, outcome: Outcome): Pair<String, String> {
        if (outcome != Outcome.NEEDS_CHANGE) return "fail" to "missed the error"
        val given = evaluation.correctedSentence ?: return "fail" to "no correction offered"
        if (expect.accepted.none { sameCorrection(it, given) }) return "review" to "another correction"
        val usedAs = expect.usedAs
        return if (usedAs != null && !evaluation.usedAs.name.equals(usedAs, ignoreCase = true)) {
            "fail" to "the word class is not reported"
        } else {
            pass
        }
    }
}
