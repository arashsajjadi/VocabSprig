package com.arashsajjadi.vocabsprig.tutor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TutorRoutingTest {
    private fun task(message: String, inThread: Boolean = false, hasWord: Boolean = false) =
        TutorRouting.taskFor(message, inThread, hasWord)

    @Test
    fun `messages pick the instruction they ask for`() {
        assertEquals(TutorTask.COMPARE_WORDS, task("How are imply and infer different?"))
        assertEquals(TutorTask.SIMPLIFY, task("I still don't understand.", inThread = true))
        assertEquals(TutorTask.PRACTICE, task("Can you test me?", inThread = true))
        assertEquals(TutorTask.EXPLAIN_COLLOCATION, task("What goes with rain?"))
        assertEquals(TutorTask.CHECK_GRAMMAR, task("A grammar question: since or for?"))
        assertEquals(TutorTask.DETAILED, task("Please explain it in detail."))
        assertEquals(TutorTask.SIMPLIFY, task("idk"))
        assertEquals(TutorTask.FOLLOW_UP, task("And the past tense?", inThread = true))
        assertEquals(TutorTask.EXPLAIN_WORD, task("What is this?", hasWord = true))
        assertEquals(TutorTask.CHAT, task("What is a synonym?"))
    }

    @Test
    fun `asking for a different example is not a comparison`() {
        assertEquals(TutorTask.EXPLAIN_DIFFERENTLY, task("Give me a different example.", inThread = true))
        assertEquals(TutorTask.EXPLAIN_DIFFERENTLY, task("Explain it differently.", inThread = true))
        assertEquals(TutorTask.COMPARE_WORDS, task("Is it different from or different than?"))
        assertEquals(TutorTask.COMPARE_WORDS, task("How do economic and economical differ?"))
        assertEquals(TutorTask.COMPARE_WORDS, task("affect vs effect"))
    }

    @Test
    fun `a reply is an attempt unless it asks something or gives up`() {
        assertTrue(TutorRouting.isAttempt("We reached a compromise.", awaitingAnswer = true))
        assertFalse(TutorRouting.isAttempt("We reached a compromise.", awaitingAnswer = false))
        assertFalse(TutorRouting.isAttempt("Can you give a hint?", awaitingAnswer = true))
        assertFalse(TutorRouting.isAttempt("I don't know.", awaitingAnswer = true))
    }

    @Test
    fun `requests made during a task are not judged as the sentence`() {
        val imply = TargetWord("imply", listOf("implies", "implied", "implying"))
        assertFalse(TutorRouting.isAttempt("Please explain it in detail.", awaitingAnswer = true, target = imply))
        assertFalse(TutorRouting.isAttempt("Give me a different example.", awaitingAnswer = true, target = imply))
        assertTrue(TutorRouting.isAttempt("Please stop implying that I am late.", awaitingAnswer = true, target = imply))
        assertTrue(TutorRouting.isAttempt("Her silence implied agreement.", awaitingAnswer = true, target = imply))
    }

    @Test
    fun `help keeps the task open until it is attempted or skipped`() {
        assertTrue(TutorRouting.stillAwaiting(false, TutorTask.PRACTICE, "Test me."))
        assertTrue(TutorRouting.stillAwaiting(true, TutorTask.FOLLOW_UP, "What does incentive mean?"))
        assertTrue(TutorRouting.stillAwaiting(true, TutorTask.SIMPLIFY, "I don't know."))
        assertFalse(TutorRouting.stillAwaiting(true, TutorTask.SIMPLIFY, "Skip."))
        assertFalse(TutorRouting.stillAwaiting(false, TutorTask.FOLLOW_UP, "What does incentive mean?"))
    }

    @Test
    fun `two or more sentences are checked as a paragraph`() {
        assertEquals(TutorTask.EVALUATE_SENTENCE, TutorRouting.checkTask("We live at 3.5 King Street."))
        assertEquals(TutorTask.EVALUATE_PARAGRAPH, TutorRouting.checkTask("We moved. It was hard! Now we are fine."))
    }

    @Test
    fun `compared words are found in either form of the question`() {
        assertEquals(listOf("affect", "effect"), TutorRouting.comparedTerms("What's the difference between affect and effect?"))
        assertEquals(listOf("imply", "infer"), TutorRouting.comparedTerms("How are imply and infer different?"))
        assertEquals(emptyList<String>(), TutorRouting.comparedTerms("What does reluctant mean?"))
    }
}
