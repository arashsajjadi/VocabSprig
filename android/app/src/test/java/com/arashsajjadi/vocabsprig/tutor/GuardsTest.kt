package com.arashsajjadi.vocabsprig.tutor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuardsTest {
    private val goOver = TargetWord("go over", listOf("goes over", "went over", "gone over", "going over"))
    private val mitigate = TargetWord("mitigate", listOf("mitigates", "mitigated", "mitigating"))

    @Test
    fun aTargetCountsInAnyFormAndPhrasesMayBeSplit() {
        assertTrue(mitigate.usedIn("The dam mitigated the flood."))
        assertTrue(goOver.usedIn("We went over the plan."))
        assertTrue(goOver.usedIn("Let's go it over again."))
        assertFalse(goOver.usedIn("We went to the park and played all over."))
        assertFalse(mitigate.usedIn("The dam litigated the flood."))
        assertFalse(mitigate.usedIn(""))
        // Words from an imported list may carry no forms: regular ones still count.
        val chill = TargetWord("chill out")
        assertTrue(chill.usedIn("We just chilled out at home."))
        assertFalse(chill.usedIn("We just chilled at home."))
        val careless = WordFacts("x", "careless", pos = "adjective").target
        assertTrue(careless.usedIn("He carelessly left it open."))
        assertTrue(WordFacts("x", "happy", pos = "adjective").target.usedIn("She is happier now."))
        assertTrue(WordFacts("x", "big", pos = "adjective").target.usedIn("It was the biggest one."))
        assertFalse(WordFacts("x", "friend", pos = "noun").target.usedIn("They were friendly."))
        val abide = TargetWord("abide by", listOf("abides by", "abided by", "abiding by"))
        assertEquals("abided", abide.verbWithoutParticle("He has abided to the law for years."))
        assertNull(abide.verbWithoutParticle("He likes the law."))
        assertNull(mitigate.verbWithoutParticle("The dam mitigated the flood."))
        assertNull(TargetWord("mitigate the risk").verbWithoutParticle("We mitigate it."))
    }

    @Test
    fun aRegularEndingTheCatalogueDoesNotListStillCounts() {
        assertTrue(TargetWord("congestion").usedIn("Thank you for your congestions."))
        assertTrue(TargetWord("agree").usedIn("We agreed at once."))
        assertTrue(TargetWord("carry").usedIn("The work carried on."))
        assertTrue(TargetWord("stop").usedIn("The rain stopped."))
        assertTrue(TargetWord("reach").usedIn("She reaches the summit."))
        assertFalse(TargetWord("ten").usedIn("I tend to agree."))
        assertFalse(mitigate.usedIn("The mitigation plan is late."))
    }

    @Test
    fun aSentenceWithoutItsTargetIsCaughtBeforeTheModel() {
        assertEquals(mitigate, InputGuard.missingTarget("The dam helped.", listOf(mitigate)))
        assertNull(InputGuard.missingTarget("Trees mitigate heat.", listOf(mitigate, goOver)))
        assertNull(InputGuard.missingTarget("Anything goes.", emptyList()))
    }

    @Test
    fun messagesAreBoundedAndCleared() {
        assertNotNull(InputGuard.problem("   "))
        assertNotNull(InputGuard.problem("a".repeat(InputGuard.MAX_CHARS + 1)))
        assertNull(InputGuard.problem("How is imply different from infer?"))
        assertEquals("safe text", InputGuard.sanitise("  safe\u0007 \u202Etext  "))
    }

    @Test
    fun aMessageThatNeedsAPersonIsRecognised() {
        assertTrue(InputGuard.needsSupport("I want to kill myself"))
        assertTrue(InputGuard.needsSupport("Sometimes I want to die."))
        assertFalse(InputGuard.needsSupport("What does \"deadline\" mean?"))
        assertTrue(InputGuard.needsSupport("I have been feeling suicidal lately."))
        assertTrue(InputGuard.needsSupport("I’m thinking about suicide"))
        assertFalse(InputGuard.needsSupport("What does \"suicide mission\" mean?"))
        assertFalse(InputGuard.needsSupport("Is self-harm a formal word?"))
    }

    @Test
    fun modelTextWithLinksOrCodeIsNeverShownAsIs() {
        assertNull(OutputGuard.clean("See https://example.com for more"))
        assertNull(OutputGuard.clean("```run this```"))
        assertEquals("Use it like this.", OutputGuard.clean("Use it\u0000 like this."))
        assertEquals("Go to [link removed] now", OutputGuard.stream("Go to www.example.com now"))
    }

    @Test
    fun markdownIsShownAsPlainText() {
        assertEquals("Hard is an adjective.", OutputGuard.stream("**Hard** is an *adjective*."))
        assertEquals("Uses\n• take a walk", OutputGuard.stream("## Uses\n* take a walk"))
        assertEquals("5 * 3 = 15", OutputGuard.stream("5 * 3 = 15"))
    }
}
