package com.arashsajjadi.vocabsprig.ui

import android.app.Application
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.compose.runtime.CompositionLocalProvider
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

    private fun show(
        documents: MutableList<String> = mutableListOf(),
        actions: MutableList<String> = mutableListOf(),
    ) = compose.setContent {
        VocabSprigTheme(ThemeMode.LIGHT) {
            AboutScreen(
                onDocument = { documents += it },
                onNotices = { actions += "notices" },
                onSpeechDownloads = { actions += "speech" },
                onDeleteData = { actions += "delete" },
            )
        }
    }

    @Test
    fun itCreditsTheOwnerNamesTheHelpOnceAndShowsTheVersion() {
        show()
        compose.onNodeWithText("Arash Sajjadi: creator, original concept owner and product lead.").performScrollTo()
        compose.onNodeWithText("${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})").performScrollTo()
        assertEquals(1, compose.onAllNodesWithText("ChatGPT and Claude", substring = true).fetchSemanticsNodes().size)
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
        val actions = mutableListOf<String>()
        val browser = object : UriHandler {
            override fun openUri(uri: String) {
                opened += uri
            }
        }
        compose.setContent {
            CompositionLocalProvider(LocalUriHandler provides browser) {
                VocabSprigTheme(ThemeMode.LIGHT) {
                    AboutScreen(
                        onDocument = { documents += it },
                        onNotices = { actions += "notices" },
                        onSpeechDownloads = { actions += "speech" },
                        onDeleteData = { actions += "delete" },
                    )
                }
            }
        }

        for (row in listOf("Source code", "Report a problem on GitHub", "Developer", "Privacy", "Third-party notices",
            "Accessibility", "Release notes", "How VocabSprig teaches", "Speech downloads", "Delete data")) {
            compose.onNodeWithText(row).performScrollTo().performClick()
        }
        assertEquals(
            listOf(
                "https://github.com/arashsajjadi/VocabSprig",
                "https://github.com/arashsajjadi/VocabSprig/issues",
                "https://github.com/arashsajjadi",
            ),
            opened,
        )
        assertEquals(listOf("privacy.md", "accessibility.md", "CHANGELOG.md", "learning.md"), documents)
        assertEquals(listOf("notices", "speech", "delete"), actions)
        // Every document the page offers is bundled with the app.
        for (name in documents) assertTrue(name, graph.app.assets.list("docs").orEmpty().contains(name))
    }
}
