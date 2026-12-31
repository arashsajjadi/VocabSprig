package com.arashsajjadi.vocabsprig.ui

import android.app.Application
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.BuildConfig
import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.ui.about.AboutScreen
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** U25: what is installed, the disclosure once, and no stale claims. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp")
class AboutScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val graph = AppGraph(ApplicationProvider.getApplicationContext<Application>())

    @Test
    fun itShowsTheVersionAndWhatIsNotInstalledOnAFreshPhone() {
        compose.setContent { VocabSprigTheme(ThemeMode.LIGHT) { AboutScreen(graph, onDocument = {}, onNotices = {}) } }
        compose.waitUntil(20_000) { compose.onAllNodes(hasText("Speech recognition")).fetchSemanticsNodes().isNotEmpty() }

        compose.onNodeWithText("Original concept, product direction and project ownership by Arash Sajjadi.")
            .performScrollTo()
        compose.onNodeWithText("${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})").performScrollTo()
        compose.onNodeWithText("not installed").performScrollTo()
        assertEquals(0, compose.onAllNodesWithText("not included", substring = true).fetchSemanticsNodes().size)
        assertEquals(
            1,
            compose.onAllNodesWithText("Developed with AI-assisted software engineering using ChatGPT and Claude.")
                .fetchSemanticsNodes().size,
        )
    }
}
