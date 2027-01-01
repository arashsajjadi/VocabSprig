package com.arashsajjadi.vocabsprig.ui

import android.Manifest
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.data.Settings
import com.arashsajjadi.vocabsprig.data.ThemeMode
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

/** U23: every entry leads somewhere and every control changes what it says it changes. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h4000dp", shadows = [WorkingTextToSpeech::class])
class SettingsScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<VocabSprigApp>()
    private val graph = app.graph

    @Before
    fun defaults() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        runBlocking { graph.settings.update { Settings() } }
        addOfflineVoice()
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

    @Test
    fun everyEntryLeadsSomewhereAndEveryControlIsKept() {
        val opened = mutableListOf<String>()
        compose.setContent {
            VocabSprigTheme(ThemeMode.LIGHT) {
                SettingsScreen(
                    graph, { opened += "goal" }, { opened += "phone" }, { opened += "checker" }, { opened += "speech" },
                    { opened += "about" }, { opened += "notices" }, { opened += "devices" }, { opened += "data" },
                    { opened += it },
                )
            }
        }
        val rows = listOf(
            "Goal and plan", "Devices and sync", "Backup and erase", "Voices and speech", "Check your phone",
            "Checker model", "About VocabSprig", "Privacy", "Accessibility", "Third-party notices",
        )
        rows.forEach { click(it) }
        assertEquals(
            listOf("goal", "devices", "data", "speech", "phone", "checker", "about", "privacy.md", "accessibility.md", "notices"),
            opened,
        )

        click("Dark", isSelectable())
        settle("the theme is kept") { settings().theme == ThemeMode.DARK }
        compose.onNode(hasContentDescription("Speech speed")).performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(1.2f) }
        settle("the speed is kept") { kotlin.math.abs(settings().speechRate - 1.2f) < 0.01f }
        click("Play audio automatically", isToggleable())
        settle("autoplay is off") { !settings().autoPlayAudio }
        click("Keep checked sentences", isToggleable())
        settle("sentences are not kept") { !settings().tutorHistory }

        click("Remind me when study is waiting", isToggleable())
        settle("reminders are on") { settings().remindersEnabled }
        click("One a day", isSelectable())
        settle("one reminder a day is kept") { settings().remindersPerDay == 1 }

        click("English (Canada) · ca-test", isSelectable())
        settle("the voice is chosen") { settings().voiceName == "en-ca-test" }
        settle("it says how it sounds") { spokenAloud().lastOrNull() == "This is how I sound." }
    }
}
