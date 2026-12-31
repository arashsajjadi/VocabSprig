package com.arashsajjadi.vocabsprig.tutor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VariantsTest {
    private fun variant(original: String, corrected: String, vararg expected: Variation) =
        assertEquals("$original => $corrected", expected.toSet(), Variants.only(original, corrected))

    private fun error(original: String, corrected: String) =
        assertNull("$original => $corrected", Variants.only(original, corrected))

    @Test
    fun shortAndFullFormsAreTheSame() {
        variant("In June, I'll have been here.", "In June, I will have been here.", Variation.CONTRACTION)
        variant("She doesn't agree.", "She does not agree.", Variation.CONTRACTION)
        variant("I can't stay.", "I cannot stay.", Variation.CONTRACTION)
        variant("It's raining.", "It is raining.", Variation.CONTRACTION)
        variant("I'd go.", "I would go.", Variation.CONTRACTION)
        variant("John's going now.", "John is going now.", Variation.CONTRACTION)
    }

    @Test
    fun bothSpellingsAreRight() {
        variant("The colour was organised.", "The color was organized.", Variation.SPELLING)
        variant("She's learnt a lot.", "She has learned a lot.", Variation.SPELLING, Variation.CONTRACTION)
        variant("Somebody left.", "Someone left.", Variation.SYNONYM)
    }

    @Test
    fun aGroupNounTakesEitherNumber() {
        variant("The team are playing well.", "The team is playing well.", Variation.AGREEMENT)
        variant("The government have announced it.", "The government has announced it.", Variation.AGREEMENT)
        variant("Our staff still are waiting.", "Our staff still is waiting.", Variation.AGREEMENT)
        variant("Tom's family don't mind.", "Tom's family doesn't mind.", Variation.AGREEMENT)
    }

    @Test
    fun wishAndIfAllowWas() {
        variant("I wish I was taller.", "I wish I were taller.", Variation.SUBJUNCTIVE)
        variant("If the plan was mine, I'd start now.", "If the plan were mine, I'd start now.", Variation.SUBJUNCTIVE)
    }

    @Test
    fun aDroppedThatIsFine() {
        variant("He said on Monday he would.", "He said on Monday that he would.", Variation.THAT)
        variant("I think that the plan works.", "I think the plan works.", Variation.THAT)
        variant("She told me that it was over.", "She told me it was over.", Variation.THAT)
    }

    @Test
    fun realMistakesStay() {
        error("She go to work.", "She goes to work.")
        error("The members of the team is here.", "The members of the team are here.")
        error("The coach of the national team are tired.", "The coach of the national team is tired.")
        error("Each team are ready.", "Each team is ready.")
        error("I wish the children was quieter.", "I wish the children were quieter.")
        error("If the boy and the girl was here.", "If the boy and the girl were here.")
        error("Yesterday the report were late.", "Yesterday the report was late.")
        error("I dont know.", "I don't know.")
        error("Its going to rain.", "It's going to rain.")
        error("Your welcome.", "You're welcome.")
        error("I know the man lives here.", "I know the man who lives here.")
        error("she left.", "She left.")
        error("We met on monday.", "We met on Monday.")
        error("Hello , you.", "Hello, you.")
        error("The colour are red.", "The colour is red.")
        error("I can not go.", "I cannot go.")
    }

    @Test
    fun anAllowedVariationBecomesAnOptionalAlternative() {
        val parsed = EvaluationParser.parse(
            record(grammar = "incorrect", required = true, corrected = "The team is playing well."),
            "The team are playing well.",
            emptyList(),
        ) as Parsed.Valid
        val e = parsed.evaluation
        assertEquals(Judgement.CORRECT, e.grammar)
        assertEquals(false, e.correctionRequired)
        assertNull(e.correctedSentence)
        assertEquals("The team is playing well.", e.optionalImprovement)
    }

    @Test
    fun aMisusedTargetKeepsItsVerdict() {
        val parsed = EvaluationParser.parse(
            record(wording = "unnatural", required = true, corrected = "I realize the colour."),
            "I realise the colour.",
            listOf(TargetWord("realise", listOf("realize"))),
        ) as Parsed.Valid
        assertEquals(true, parsed.evaluation.correctionRequired)
    }
}
