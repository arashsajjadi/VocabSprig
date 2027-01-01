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
        ContextBuilder.tokens(prompt.system) + ContextBuilder.tokens(prompt.message) + cap

    @Test
    fun theWordAndLearnerTextAreGivenAsContent() {
        val prompt = builder.build(
            TutorRequest(TutorTask.EVALUATE_SENTENCE, "Check this.", imply, attempt = "He implied it."),
        )
        assertTrue("Selected word: imply (verb)" in prompt.message)
        assertTrue("Meaning: suggest without saying directly" in prompt.message)
        assertTrue("Learner's text: \"He implied it.\"" in prompt.message)
        assertTrue(prompt.message.endsWith("Check this."))
    }

    @Test
    fun longWritingReachesTheModelWhole() {
        val writing = "The council should act now. ".repeat(56)
        val prompt = builder.build(
            TutorRequest(
                TutorTask.EVALUATE_PARAGRAPH, "Check this.", imply, exercise = "Write an email. ".repeat(60),
                attempt = writing,
            ),
        )
        assertTrue(writing in prompt.message)
        assertTrue(prompt.message.endsWith("Check this."))
    }

    @Test
    fun anOverlongMessageIsClippedToFit() {
        val task = TutorTask.EVALUATE_PARAGRAPH
        val prompt = builder.build(TutorRequest(task, "word ".repeat(2000)))
        assertTrue(ContextBuilder.tokens(prompt.message) <= 700)
        assertTrue(total(prompt, task.maxOutputTokens) <= ContextBuilder.WINDOW_TOKENS)
        assertEquals(task.maxOutputTokens, prompt.maxOutputTokens)
    }
}
