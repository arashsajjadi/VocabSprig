package eval

import com.arashsajjadi.vocabsprig.tutor.TargetWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChecksTest {
    @Test
    fun ideasMatchStemsButShortWordsOnlyWhole() {
        assertTrue(Checks.mentions("You conclude it.", "conclud"))
        assertTrue(Checks.mentions("Use the -ing form: swimming.", "-ing"))
        assertFalse(Checks.mentions("Now it is here.", "no"))
        assertTrue(Checks.mentions("It isn’t possible.", "isn't"))
        assertEquals("b|c", Checks.missingIdea("a only", "a;b|c"))
        assertNull(Checks.missingIdea("anything", "-"))
    }

    @Test
    fun theRightFormMustComeFirst() {
        assertTrue(Checks.rightFirst("Say \"many people\", not \"much people\".", "many people", "much people"))
        assertFalse(Checks.rightFirst("\"Much people\" is fine; many people too.", "many people", "much people"))
        assertTrue(Checks.rightFirst("Use \"didn't use to\".", "didn't use to", "didn't used to"))
        assertTrue(Checks.rightFirst("'Between you and me' is correct.", "between you and me", "between you and I"))
        assertFalse(Checks.rightFirst("The isn't form.", "is", "are"))
    }

    @Test
    fun aMissingFinalStopIsNotADifferentCorrection() {
        assertTrue(Checks.sameCorrection("She’s here", "She's here."))
        assertFalse(Checks.sameCorrection("She was here.", "She is here."))
    }

    @Test
    fun practiceRequestsMustNotGiveTheAnswer() {
        val targets = listOf(TargetWord("allocate", listOf("allocated", "allocates")))
        assertNull(Checks.practiceProblem("Write one sentence using allocate about your week.", targets))
        assertNotNull(Checks.practiceProblem("Write a sentence with allocate. For example, I allocate time.", targets))
        assertNotNull(Checks.practiceProblem("Use allocate in a sentence. The city allocated new funds.", targets))
        assertNotNull(Checks.practiceProblem("Allocate is a useful word.", targets))
        assertNotNull(Checks.practiceProblem("Write a sentence about your day.", targets))
    }

    @Test
    fun answersWithoutAClosingMarkLookCutOff() {
        assertTrue(Checks.cutOff("Lend means to"))
        assertFalse(Checks.cutOff("Yes, both are fine."))
    }

    @Test
    fun aShareCarriesItsInterval() {
        assertEquals("100.0% (4 of 4; 95% CI 51.0%–100.0%)", Share(4, 4).toString())
    }
}
