package com.arashsajjadi.vocabsprig.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.ui.onboarding.RoutineScreen
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.util.ReflectionHelpers

/** U04: wake and sleep times, suggested study times and the reminder opt-in. */
@RunWith(RobolectricTestRunner::class)
class RoutineScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Before
    fun background() = WorkManagerTestInitHelper.initializeTestWorkManager(app)

    private fun exists(text: String) =
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    private fun click(text: String) =
        compose.onNode(hasText(text, substring = true) and hasClickAction()).performScrollTo().performClick()

    private fun answerPermission(granted: Boolean) {
        val request = shadowOf(compose.activity).lastRequestedPermission
        assertArrayEquals(arrayOf(Manifest.permission.POST_NOTIFICATIONS), request.requestedPermissions)
        val result = if (granted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
        if (granted) shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        compose.runOnUiThread {
            // The framework clears this as it delivers an answer. Calling the callback directly doesn't, and a
            // second request would then be cancelled at once.
            ReflectionHelpers.setField(compose.activity, "mHasCurrentPermissionsRequest", false)
            compose.activity.onRequestPermissionsResult(request.requestCode, request.requestedPermissions, intArrayOf(result))
        }
        compose.waitForIdle()
    }

    /** Waits for what the screen does not show, running the main-thread work that brings it about. */
    private fun settle(what: String, condition: () -> Boolean) = compose.waitUntil(what, 30_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    @Test
    fun timesSuggestionsAndTheReminderChoiceAreKept() {
        val graph = AppGraph(app)
        var continued = 0
        compose.setContent { VocabSprigTheme(ThemeMode.LIGHT) { RoutineScreen(graph, onContinue = { continued++ }) } }
        compose.waitUntil(30_000) { exists("Suggested study time") }

        // A bedtime after midnight is accepted.
        click("I usually go to sleep at")
        compose.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement("1")
        compose.onNode(hasText("AM") and hasClickAction()).performClick()
        compose.onNode(hasText("OK") and hasClickAction()).performClick()
        settle("the bedtime is saved") { runBlocking { graph.settings.current() }.sleepMinute / 60 == 1 }
        compose.waitUntil(10_000) { exists("Suggested study time") }

        click("Remind me when study is waiting")
        answerPermission(granted = false)
        compose.waitUntil(10_000) { exists("Notifications are not allowed") }
        assertEquals(false, runBlocking { graph.settings.current() }.remindersEnabled)

        click("Remind me when study is waiting")
        answerPermission(granted = true)
        settle("reminders are on") { runBlocking { graph.settings.current() }.remindersEnabled }

        click("Set up later")
        assertEquals(1, continued)
    }
}
