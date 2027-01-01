package com.arashsajjadi.vocabsprig.ui

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.ui.sources.AddSourceScreen
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** U19: naming a new collection, on a real Android runtime because Robolectric cannot lay out the text field. */
@RunWith(AndroidJUnit4::class)
class CreateCollectionTest {
    @get:Rule
    val compose = createComposeRule()

    private val graph = ApplicationProvider.getApplicationContext<VocabSprigApp>().graph

    @Test
    fun aNamedCollectionIsCreatedAndOpened() {
        var opened: String? = null
        compose.setContent { VocabSprigTheme(ThemeMode.LIGHT) { AddSourceScreen(graph, { opened = it }, {}) } }
        // The section title reads the same as its button.
        compose.onNode(hasText("Create a collection") and hasClickAction()).performScrollTo().performClick()
        compose.onNodeWithText("Name").performTextInput("Travel words")
        compose.onNodeWithText("Create").performClick()
        compose.waitUntil(30_000) { opened != null }
        val created = runBlocking { graph.sources.collections() }.single { it.id == opened }
        assertEquals("Travel words", created.title)
    }
}
