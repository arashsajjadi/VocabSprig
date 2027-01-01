package com.arashsajjadi.vocabsprig.ui

import android.app.Application
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.BuildConfig
import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.ui.about.AboutScreen
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    @Test
    fun theInstalledAppCarriesItsVersionAndAnAdaptiveIcon() {
        val manager = graph.app.packageManager
        assertEquals(BuildConfig.VERSION_NAME, manager.getPackageInfo(graph.app.packageName, 0).versionName)
        assertTrue(graph.app.getDrawable(graph.app.applicationInfo.icon) is AdaptiveIconDrawable)
    }

    @Test
    fun theLinksOpenTheProjectPagesAndDocumentsOpenInTheApp() {
        val opened = mutableListOf<String>()
        val documents = mutableListOf<String>()
        var notices = 0
        val browser = object : UriHandler {
            override fun openUri(uri: String) {
                opened += uri
            }
        }
        compose.setContent {
            CompositionLocalProvider(LocalUriHandler provides browser) {
                VocabSprigTheme(ThemeMode.LIGHT) { AboutScreen(graph, onDocument = { documents += it }, onNotices = { notices++ }) }
            }
        }
        compose.waitUntil(20_000) { compose.onAllNodes(hasText("Speech recognition")).fetchSemanticsNodes().isNotEmpty() }

        for (row in listOf("Developer", "Source code", "Report a problem", "Release notes", "Accessibility", "Privacy",
            "Scientific references", "Third-party notices")) {
            compose.onNodeWithText(row).performScrollTo().performClick()
        }
        assertEquals(
            listOf(
                "https://github.com/arashsajjadi",
                "https://github.com/arashsajjadi/VocabSprig",
                "https://github.com/arashsajjadi/VocabSprig/issues",
            ),
            opened,
        )
        assertEquals(listOf("CHANGELOG.md", "accessibility.md", "privacy.md", "learning.md"), documents)
        assertEquals(1, notices)
        // Every document the page offers is bundled with the app.
        for (name in documents) assertTrue(name, graph.app.assets.list("docs").orEmpty().contains(name))
    }
}
