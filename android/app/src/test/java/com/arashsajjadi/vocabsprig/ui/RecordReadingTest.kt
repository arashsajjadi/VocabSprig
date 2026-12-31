package com.arashsajjadi.vocabsprig.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.ui.common.RecordReading
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RecordReadingTest {
    @get:Rule
    val compose = createComposeRule()

    private val graph = ApplicationProvider.getApplicationContext<VocabSprigApp>().graph

    private fun exposedAt(sense: String) = runBlocking { graph.store.senseState(sense).exposedAtMs }

    @Test
    fun aMeaningReadCountsButOneScrolledPastDoesNot() {
        val words = runBlocking { graph.content.database().dao().allSenseTopics().map { it.senseId }.distinct() }
        val (read, passed) = words[0] to words[1]
        var shown by mutableStateOf(listOf(read, passed))
        compose.mainClock.autoAdvance = false
        compose.setContent { shown.forEach { RecordReading(graph, it) } }
        compose.mainClock.advanceTimeBy(500)
        shown = listOf(read)
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitUntil(20_000) { exposedAt(read) != null }
        assertNull(exposedAt(passed))
    }
}
