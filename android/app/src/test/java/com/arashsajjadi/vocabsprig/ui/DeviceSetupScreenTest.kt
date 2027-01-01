package com.arashsajjadi.vocabsprig.ui

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.tutor.FakeLoader
import com.arashsajjadi.vocabsprig.tutor.TutorModule
import com.arashsajjadi.vocabsprig.ui.onboarding.DeviceSetupScreen
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** U06: what is ready now, the optional packs and their size, free space and the ways on. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp")
class DeviceSetupScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val graph = ApplicationProvider.getApplicationContext<VocabSprigApp>().graph

    @Before
    fun processor() {
        // The real catalogue, on a phone whose processor can run it.
        graph.tutorFactory = { TutorModule(graph, FakeLoader(), null, supported = { true }) }
    }

    private fun await(text: String) = compose.waitUntil("“$text” is shown", 30_000) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun click(text: String) {
        await(text)
        compose.onNode(hasText(text) and hasClickAction()).performScrollTo().performClick()
        compose.waitForIdle()
    }

    @Test
    fun itSaysWhatIsReadyWhatIsOptionalAndOffersEachStep() {
        val calls = mutableListOf<String>()
        compose.setContent {
            VocabSprigTheme(ThemeMode.LIGHT) {
                DeviceSetupScreen(graph, onTutor = { calls += "checker" }, onSpeech = { calls += "speech" }, onContinue = { calls += "continue" })
            }
        }
        await("Everything you need to study is inside the app")
        await("Spoken English")
        await("Lessons still work; listening parts show text instead.")
        await("from about 20 MB")
        await("Not set up.")
        await("of about")
        await("free on this phone")
        click("Add speech packs")
        click("Set up the checker")
        click("Continue")
        assertEquals(listOf("speech", "checker", "continue"), calls)
    }
}
