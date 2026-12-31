package com.arashsajjadi.vocabsprig.learning

import org.junit.Assert.assertEquals
import org.junit.Test

class SentencePracticeOrderTest {
    private val now = 30 * 24 * 60 * 60 * 1000L

    private fun studied(id: String) = SenseState(id, instructedAtMs = 0, lifecycle = Lifecycle.CONSOLIDATING, successDays = setOf(1))

    @Test
    fun wordsReadyToUseComeFirstAndUnreadyOnesAreLeftOut() {
        val states = listOf(
            SenseState("new", lifecycle = Lifecycle.LEARNING, instructedAtMs = 0),
            studied("forgotten").copy(lifecycle = Lifecycle.LAPSED),
            SenseState("unstudied", successDays = setOf(1)),
            studied("recognised"),
            studied("recalled").copy(productiveSuccess = true),
            studied("misused").copy(skills = mapOf(Skill.USAGE to SkillTally(successes = 0, attempts = 1))),
            studied("practised").copy(productiveSuccess = true),
        )
        assertEquals(
            listOf("misused", "recalled", "recognised"),
            SentencePractice.order(states, mapOf("practised" to now - 1), now),
        )
        // After resting, a practised word comes back, behind ones never practised in a sentence.
        assertEquals(
            listOf("misused", "recalled", "practised", "recognised"),
            SentencePractice.order(states, mapOf("practised" to now - SentencePractice.REST_MS), now),
        )
    }
}
