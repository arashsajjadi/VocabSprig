package com.arashsajjadi.vocabsprig.tutor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VerdictTest {
    private fun correction(corrected: String, usedAs: WordClass = WordClass.VERB) = Evaluation(
        usedAs, SenseMatch.INTENDED, Judgement.INCORRECT, Wording.NATURAL, Formality.NEUTRAL,
        correctionRequired = true, correctedSentence = corrected, meaningPreserved = true,
        explanation = "-", optionalImprovement = null,
    )

    private fun use(word: String, attempt: String, corrected: String, forms: List<String> = emptyList()) =
        Verdict.wordUse(correction(corrected), null, attempt, TargetWord(word, forms))

    @Test
    fun aFixToTheWordOrItsNeighboursCountsAgainstIt() {
        assertEquals(false, use("discuss", "We discussed about the issue.", "We discussed the issue.", listOf("discussed")))
        assertEquals(false, use("complaint", "She have done a complaint.", "She has filed a complaint."))
        assertEquals(false, use("interested", "He is interested the topic.", "He is interested in the topic."))
        assertEquals(false, use("equipment", "We bought three new equipments.", "We bought three new pieces of equipment."))
    }

    @Test
    fun aFixElsewhereSaysNothingAboutTheWord() {
        assertNull(use("complaint", "Yesterday I goed to the shop and filed a complaint.",
            "Yesterday I went to the shop and filed a complaint."))
        assertNull(use("complaint", "She filed a complaint to manager.", "She filed a complaint to the manager."))
    }

    @Test
    fun aParagraphFixIsComparedWithItsOwnSentence() {
        val paragraph = "We must mitigate the risk. The results was clear to everyone."
        assertNull(use("mitigate", paragraph, "The results were clear to everyone."))
        assertEquals(false, use("result", paragraph, "The results were clear to everyone.", listOf("results")))
    }

    @Test
    fun theWrongClassOrMeaningCountsAgainstItWhateverTheFix() {
        val noun = correction("We had filed an appeal.", usedAs = WordClass.VERB)
        assertEquals(false, Verdict.wordUse(noun, WordClass.NOUN, "We have appealed it yesterday.", TargetWord("appeal")))
    }
}
