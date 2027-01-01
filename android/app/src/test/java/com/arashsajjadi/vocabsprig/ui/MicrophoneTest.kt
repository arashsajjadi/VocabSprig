package com.arashsajjadi.vocabsprig.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.ui.speech.RecorderViewModel
import com.arashsajjadi.vocabsprig.ui.speech.SpeakingPanel
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** A09, U14: refusing the microphone is a dead end for recording only. */
@RunWith(RobolectricTestRunner::class)
class MicrophoneTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun aDeniedMicrophoneLeavesTypingAndAWayToAllowIt() {
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_MICROPHONE, true)
        val graph = AppGraph(app)
        val recorder = RecorderViewModel(graph)
        var typed = 0
        compose.setContent {
            VocabSprigTheme(ThemeMode.LIGHT) {
                SpeakingPanel(graph, recorder, maxSeconds = 30, model = null, onTypeInstead = { typed++ })
            }
        }

        // Nothing is asked for until the learner taps to speak.
        assertEquals(null, shadowOf(compose.activity).lastRequestedPermission)
        compose.onNodeWithText("Tap to speak").performClick()
        compose.waitForIdle()
        val request = shadowOf(compose.activity).lastRequestedPermission
        assertArrayEquals(arrayOf(Manifest.permission.RECORD_AUDIO), request.requestedPermissions)
        compose.runOnUiThread {
            val refused = intArrayOf(PackageManager.PERMISSION_DENIED)
            compose.activity.onRequestPermissionsResult(request.requestCode, request.requestedPermissions, refused)
        }

        compose.onNodeWithText("VocabSprig can't use the microphone. You can allow it in the phone's settings.")
            .assertExists()
        compose.onNodeWithText("Type your answer instead").performClick()
        assertEquals(1, typed)
        compose.onNodeWithText("Open app settings").performClick()
        compose.waitForIdle()
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, shadowOf(app).nextStartedActivity.action)
    }
}
