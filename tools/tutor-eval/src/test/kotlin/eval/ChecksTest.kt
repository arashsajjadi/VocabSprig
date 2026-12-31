package eval

import com.arashsajjadi.vocabsprig.tutor.Assessment
import com.arashsajjadi.vocabsprig.tutor.Evaluation
import com.arashsajjadi.vocabsprig.tutor.Formality
import com.arashsajjadi.vocabsprig.tutor.Judgement
import com.arashsajjadi.vocabsprig.tutor.Outcome
import com.arashsajjadi.vocabsprig.tutor.SenseMatch
import com.arashsajjadi.vocabsprig.tutor.WordClass
import com.arashsajjadi.vocabsprig.tutor.Wording
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChecksTest {
    @Test
    fun aMissingFinalStopIsNotADifferentCorrection() {
        assertTrue(Checks.sameCorrection("It's fine", "It’s fine."))
        assertTrue(!Checks.sameCorrection("It's fine.", "Its fine."))
    }

    private fun judged(corrected: String? = null, usedAs: WordClass = WordClass.VERB) = Assessment.Judged(
        Evaluation(
            usedAs, SenseMatch.INTENDED, Judgement.CORRECT, Wording.NATURAL, Formality.NEUTRAL,
            correctionRequired = corrected != null, correctedSentence = corrected, meaningPreserved = true,
            explanation = "-", optionalImprovement = null,
        ),
        "model", "prompts",
    )

    @Test
    fun verdictsAreGradedByWhatTheLearnerIsTold() {
        fun grade(expect: Expect, outcome: Outcome, assessment: Assessment = judged()) =
            Checks.grade(expect, assessment, outcome).first

        assertEquals("pass", grade(Expect.NoChange, Outcome.CORRECT))
        assertEquals("fail", grade(Expect.NoChange, Outcome.NEEDS_CHANGE, judged("x")))
        assertEquals("abstain", grade(Expect.NoChange, Outcome.UNSURE))
        assertEquals("pass", grade(Expect.Unclear, Outcome.UNSURE))
        assertEquals("pass", grade(Expect.Usage(correct = false), Outcome.OTHER_MEANING))
        assertEquals("fail", grade(Expect.OtherClass("verb"), Outcome.NEEDS_CHANGE, judged("x")))
        assertEquals("pass", grade(Expect.OtherClass("verb"), Outcome.OTHER_CLASS))
        assertEquals("fail", grade(Expect.OtherClass("noun"), Outcome.OTHER_CLASS))
    }

    @Test
    fun correctionsMustMatchOrGoToReview() {
        val expect = Expect.Correction(listOf("She has filed it."), usedAs = "verb")
        fun grade(assessment: Assessment) = Checks.grade(expect, assessment, Outcome.NEEDS_CHANGE).first

        assertEquals("pass", grade(judged("She has filed it")))
        assertEquals("review", grade(judged("She had filed it.")))
        assertEquals("fail", grade(judged("She has filed it.", usedAs = WordClass.NOUN)))
        assertEquals("fail", Checks.grade(expect, judged(), Outcome.CORRECT).first)
    }

    @Test
    fun aShareCarriesItsInterval() {
        assertEquals("— (n = 0)", Share(0, 0).toString())
        assertEquals("50.0% (5 of 10; 95% CI 23.7%–76.3%)", Share(5, 10).toString())
    }
}
