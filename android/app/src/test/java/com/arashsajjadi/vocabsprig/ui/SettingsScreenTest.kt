package com.arashsajjadi.vocabsprig.ui

import android.Manifest
import android.os.Looper
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.data.Settings
import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.download.DownloadProblem
import com.arashsajjadi.vocabsprig.download.Downloads
import com.arashsajjadi.vocabsprig.download.FakeTransfers
import com.arashsajjadi.vocabsprig.download.TransferState
import com.arashsajjadi.vocabsprig.tutor.FakeLoader
import com.arashsajjadi.vocabsprig.tutor.FakeModelFiles
import com.arashsajjadi.vocabsprig.tutor.TutorModule
import com.arashsajjadi.vocabsprig.ui.settings.SettingsScreen
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Settings has six rows; each leads somewhere or changes what it says it changes. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp")
class SettingsScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<VocabSprigApp>()
    private val graph = app.graph

    @Before
    fun defaults() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        runBlocking { graph.settings.update { Settings() } }
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun settle(what: String, condition: () -> Boolean) = compose.waitUntil(what, 30_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun settings() = runBlocking { graph.settings.flow.first() }

    private fun click(text: String, matcher: androidx.compose.ui.test.SemanticsMatcher = hasClickAction()) {
        compose.waitUntil("“$text” is shown", 30_000) {
            compose.onAllNodes(hasText(text) and matcher).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodes(hasText(text) and matcher).onFirst().performScrollTo().performClick()
        compose.waitForIdle()
    }

    private val opened = mutableListOf<String>()

    private fun show() = compose.setContent {
        VocabSprigTheme(ThemeMode.LIGHT) {
            SettingsScreen(graph, { opened += "goal" }, { opened += "feedback" }, { opened += "sync" }, { opened += "about" })
        }
    }

    @Test
    fun aModelOnItsWayIsNamedInTheCheckerRow() {
        val transfers = FakeTransfers()
        graph.tutorFactory = { TutorModule(graph, FakeLoader(), FakeModelFiles.tiers, supported = { true }) }
        graph.downloadsFactory = { Downloads(graph, transfers) }
        fun shows(text: String) = settle("“$text” is shown") {
            compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        show()
        shows("Choose a model")

        transfers.current.value = mapOf("model:light" to TransferState.Running(1))
        shows("Light · Downloading")
        transfers.current.value = mapOf("model:light" to TransferState.Failed(DownloadProblem.NETWORK))
        shows("Light · Download stopped")
        transfers.current.value = emptyMap()
        shows("Choose a model")
    }

    @Test
    fun sixRowsLeadSomewhereOrSwitchSomething() {
        show()
        listOf("My learning goal", "AI sentence checker", "Sync & backup", "About").forEach { click(it) }
        assertEquals(listOf("goal", "feedback", "sync", "about"), opened)

        // Dark mode follows the phone until it is switched here.
        assertEquals(ThemeMode.SYSTEM, settings().theme)
        click("Dark mode", isToggleable())
        settle("the theme is kept") { settings().theme == ThemeMode.DARK }

        compose.onNode(hasText("Time")).assertDoesNotExist()
        click("Daily reminders", isToggleable())
        settle("reminders are on, once a day") { settings().remindersEnabled && settings().remindersPerDay == 1 }
        compose.waitUntil(30_000) { compose.onAllNodes(hasText("Time")).fetchSemanticsNodes().isNotEmpty() }
        click("Daily reminders", isToggleable())
        settle("reminders are off") { !settings().remindersEnabled }
    }
}
