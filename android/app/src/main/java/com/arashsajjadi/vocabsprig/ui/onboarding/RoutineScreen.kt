package com.arashsajjadi.vocabsprig.ui.onboarding

import android.text.format.DateFormat
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.Settings
import com.arashsajjadi.vocabsprig.ui.common.Heading
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.TimeField
import com.arashsajjadi.vocabsprig.ui.common.formatMinute
import com.arashsajjadi.vocabsprig.ui.settings.ReminderOptIn
import kotlinx.coroutines.launch

/** U04: the learner's usual day. Times may cross midnight. */
@Composable
fun RoutineScreen(graph: AppGraph, onContinue: () -> Unit) {
    val settings by graph.settings.flow.collectAsStateWithLifecycle(Settings())
    val scope = rememberCoroutineScope()
    ScreenColumn {
        Heading("Your day")
        Secondary("Reminders, if you turn them on, stay inside these hours.")
        TimeField("I usually wake up at", settings.wakeMinute) { minute ->
            scope.launch { graph.settings.update { it.copy(wakeMinute = minute) } }
        }
        TimeField("I usually go to sleep at", settings.sleepMinute) { minute ->
            scope.launch { graph.settings.update { it.copy(sleepMinute = minute) } }
        }
        val is24 = DateFormat.is24HourFormat(LocalContext.current)
        val times by produceState(emptyList<Int>(), settings) { value = graph.reminders.times() }
        if (times.isNotEmpty()) {
            val listed = times.joinToString(" and ") { formatMinute(it, is24) }
            Text("Suggested study ${if (times.size == 1) "time" else "times"}: $listed")
            Secondary("Inside your hours. Reminders use these; you can change them in Settings.")
        }
        ReminderOptIn(graph)
        PrimaryButton("Continue", onContinue)
        LinkButton("Set up later", onContinue)
    }
}
