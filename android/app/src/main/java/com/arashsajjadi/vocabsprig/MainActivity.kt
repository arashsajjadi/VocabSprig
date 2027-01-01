package com.arashsajjadi.vocabsprig

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arashsajjadi.vocabsprig.data.Settings
import com.arashsajjadi.vocabsprig.reminders.ReminderNotifier
import com.arashsajjadi.vocabsprig.ui.VocabSprigRoot
import com.arashsajjadi.vocabsprig.ui.common.LocalHinge
import com.arashsajjadi.vocabsprig.ui.common.separatingHinge
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme
import com.arashsajjadi.vocabsprig.ui.theme.isDark
import kotlinx.coroutines.launch

// The scrims Android puts behind a three-button navigation bar.
private val LIGHT_SCRIM = Color.argb(0xe6, 0xff, 0xff, 0xff)
private val DARK_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val graph = (application as VocabSprigApp).graph
        // A recreated activity has already acted on its launch intent.
        if (savedInstanceState == null) handle(intent)
        // Leftovers and expired safety copies go even if no sync screen is ever opened.
        graph.scope.launch { graph.sync.cleanUp() }
        setContent {
            val settings by graph.settings.flow.collectAsStateWithLifecycle(Settings())
            val dark = isDark(settings.theme)
            // The system bar icons follow the app's theme, which can differ from the system's.
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { dark },
                )
                onDispose {}
            }
            VocabSprigTheme(settings.theme) {
                CompositionLocalProvider(LocalHinge provides separatingHinge()) {
                    Surface { VocabSprigRoot(graph) }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onStart() {
        super.onStart()
        (application as VocabSprigApp).graph.appVisible = true
    }

    override fun onStop() {
        val graph = (application as VocabSprigApp).graph
        graph.appVisible = false
        // Nothing runs the model off screen; a rotation is not leaving the screen.
        if (!isChangingConfigurations) {
            graph.feedback.pause()
            graph.releaseModels()
            graph.speech.stop()
            graph.speech.recorder.stop()
        }
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        val graph = (application as VocabSprigApp).graph
        graph.feedback.checkPending()
        graph.scope.launch {
            // A scheduling problem must never stop anyone from studying.
            runCatching {
                graph.reminders.dismiss()
                graph.reminders.refresh()
            }.onFailure { Log.w("Reminders", "Could not plan the next reminder", it) }
        }
    }

    private fun handle(intent: Intent?) {
        if (intent?.action == ReminderNotifier.ACTION_SHORT_REVIEW) {
            (application as VocabSprigApp).graph.shortReviewRequested.value = true
        }
    }

    override fun onDestroy() {
        if (isFinishing) (application as VocabSprigApp).graph.speech.stop()
        super.onDestroy()
    }
}
