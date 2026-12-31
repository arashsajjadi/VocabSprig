package com.arashsajjadi.vocabsprig.tutor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ContextBuilderTest {
    private val prompts = PromptRegistry(File("src/main/assets/tutor/prompts.json").readText())
    private val builder = ContextBuilder(prompts)
    private val imply = WordFacts(
        "s-imply", "imply", pos = "verb", meaning = "suggest without saying directly",
        example = "Her silence seemed to imply agreement.", collocations = listOf("strongly imply"),
    )

    private fun total(prompt: Prompt, cap: Int) =
        ContextBuilder.tokens(prompt.system) + ContextBuilder.tokens(prompt.message) +
            prompt.history.sumOf { ContextBuilder.tokens(it.text) } + cap

    @Test
    fun theWordAndLearnerTextAreGivenAsContent() {
        val prompt = builder.build(
            TutorRequest(TutorTask.EVALUATE_SENTENCE, "Check this.", listOf(imply), attempt = "He implied it."),
        )
        assertTrue("Selected word: imply (verb)" in prompt.message)
        assertTrue("Meaning: suggest without saying directly" in prompt.message)
        assertTrue("Learner's text: \"He implied it.\"" in prompt.message)
        assertTrue(prompt.message.endsWith("Check this."))
        assertTrue(prompt.history.isEmpty())
    }

    @Test
    fun longWritingReachesTheModelWhole() {
        val writing = "The council should act now. ".repeat(56)
        val prompt = builder.build(
            TutorRequest(
                TutorTask.EVALUATE_PARAGRAPH, "Check this.", listOf(imply), exercise = "Write an email. ".repeat(60),
                attempt = writing,
            ),
        )
        assertTrue(writing in prompt.message)
        assertTrue(prompt.message.endsWith("Check this."))
    }

    @Test
    fun twoWordsAreNumberedForComparison() {
        val infer = WordFacts("s-infer", "infer", meaning = "work out from evidence")
        val message = builder.build(TutorRequest(TutorTask.COMPARE_WORDS, "How are they different?", listOf(imply, infer))).message
        assertTrue("Word 1: imply (verb)" in message)
        assertTrue("Word 2: infer" in message)
    }

    @Test
    fun aLongThreadKeepsItsNewestTurnsAndASummaryOfOlderQuestions() {
        val history = (1..60).flatMap {
            listOf(Turn(true, "Question number $it about words and how to use them properly?"), Turn(false, "An answer. ".repeat(20)))
        }
        val prompt = builder.build(TutorRequest(TutorTask.FOLLOW_UP, "And now?", listOf(imply), history = history))
        assertTrue(total(prompt, TutorTask.FOLLOW_UP.maxOutputTokens) <= ContextBuilder.WINDOW_TOKENS)
        assertTrue(prompt.history.first().fromLearner)
        assertTrue(prompt.history.first().text.startsWith("(Summary of earlier turns, possibly incomplete)"))
        assertTrue(prompt.history.last().text.startsWith("An answer."))
        assertTrue(prompt.history.size < history.size)
    }

    @Test
    fun anOverlongMessageIsClippedToFit() {
        val prompt = builder.build(TutorRequest(TutorTask.CHAT, "word ".repeat(2000)))
        assertTrue(ContextBuilder.tokens(prompt.message) <= 700)
        assertTrue(total(prompt, TutorTask.CHAT.maxOutputTokens) <= ContextBuilder.WINDOW_TOKENS)
        assertEquals(TutorTask.CHAT.maxOutputTokens, prompt.maxOutputTokens)
    }
}
