package com.arashsajjadi.vocabsprig.ui.settings

import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.Settings
import com.arashsajjadi.vocabsprig.data.ThemeMode
import com.arashsajjadi.vocabsprig.speech.VoiceStatus
import com.arashsajjadi.vocabsprig.ui.common.ChoiceRow
import com.arashsajjadi.vocabsprig.ui.common.NavRow
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.common.SwitchRow
import com.arashsajjadi.vocabsprig.ui.common.TimeField
import kotlinx.coroutines.launch

private const val MAX_VOICES_SHOWN = 6

/** U23. Every setting here changes something that exists. */
@Composable
fun SettingsScreen(
    graph: AppGraph,
    onGoal: () -> Unit,
    onDevice: () -> Unit,
    onTutorModel: () -> Unit,
    onSpeech: () -> Unit,
    onAbout: () -> Unit,
    onNotices: () -> Unit,
    onDevices: () -> Unit,
    onData: () -> Unit,
    onDocument: (String) -> Unit,
    onDiagnostics: (() -> Unit)? = null,
) {
    val settings by graph.settings.flow.collectAsStateWithLifecycle(Settings())
    val voice by graph.speaker.status.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    fun update(change: (Settings) -> Settings) {
        scope.launch { graph.settings.update(change) }
    }
    LaunchedEffect(Unit) { graph.speaker.start() }

    ScreenColumn {
        SectionTitle("Goal")
        NavRow("Goal and plan", onGoal, "Target, date, daily minutes and study days")

        SectionTitle("Devices and data")
        NavRow("Devices and sync", onDevices, "Use more than one device, and share progress")
        NavRow("Backup and erase", onData, "Back up, restore or delete your data")

        SectionTitle("Appearance")
        ChoiceRow("Follow system", settings.theme == ThemeMode.SYSTEM, { update { it.copy(theme = ThemeMode.SYSTEM) } })
        ChoiceRow("Light", settings.theme == ThemeMode.LIGHT, { update { it.copy(theme = ThemeMode.LIGHT) } })
        ChoiceRow("Dark", settings.theme == ThemeMode.DARK, { update { it.copy(theme = ThemeMode.DARK) } })

        SectionTitle("Sound")
        var rate by remember(settings.speechRate) { mutableFloatStateOf(settings.speechRate) }
        Text("Speech speed ${"%.2f".format(rate)}×")
        Slider(
            value = rate,
            onValueChange = { rate = it },
            onValueChangeFinished = { update { it.copy(speechRate = rate) } },
            valueRange = 0.6f..1.4f,
            steps = 7,
            modifier = Modifier.semantics { contentDescription = "Speech speed" },
        )
        SwitchRow("Play audio automatically", settings.autoPlayAudio, { on -> update { it.copy(autoPlayAudio = on) } })
        if (voice == VoiceStatus.READY) {
            val voices = graph.speaker.offlineVoices().take(MAX_VOICES_SHOWN)
            val phone = settings.neuralVoice == null
            ChoiceRow(
                "Best voice for your dialect", phone && settings.voiceName == null,
                { update { it.copy(voiceName = null, neuralVoice = null) } },
            )
            voices.forEach { option ->
                ChoiceRow(
                    "${option.locale.displayName} · ${option.name.substringAfter('-')}",
                    phone && settings.voiceName == option.name,
                    {
                        update { it.copy(voiceName = option.name, neuralVoice = null) }
                        graph.speaker.selectVoice(option.name)
                        graph.speaker.speak("This is how I sound.", settings.speechRate)
                    },
                )
            }
        }
        if (voice != VoiceStatus.READY && voice != VoiceStatus.STARTING) {
            Secondary("No working offline voice. Check your phone below.")
        }
        if (settings.neuralVoice != null) Secondary("Lessons use a voice you added. Change it under Voices and speech.")
        NavRow("Voices and speech", onSpeech, "Optional embedded voices and offline recognition")
        Secondary("Your recordings stay in memory and are never saved or shared.")
        NavRow("Check your phone", onDevice, "Offline voice")

        SectionTitle("Sentence checker")
        NavRow("Checker model", onTutorModel, "Add, test or remove the optional on-device model")
        SwitchRow(
            "Keep checked sentences", settings.tutorHistory, { on -> update { it.copy(tutorHistory = on) } },
            detail = "When off, your sentences and feedback are forgotten when you leave.",
        )

        SectionTitle("Your day")
        TimeField("Wake-up time", settings.wakeMinute) { minute -> update { it.copy(wakeMinute = minute) } }
        TimeField("Bedtime", settings.sleepMinute) { minute -> update { it.copy(sleepMinute = minute) } }

        RemindersSection(graph)

        SectionTitle("About")
        NavRow("About VocabSprig", onAbout)
        NavRow("Privacy", { onDocument("privacy.md") }, "What is stored on this phone, and what is never sent")
        NavRow("Accessibility", { onDocument("accessibility.md") }, "What the app does and how it was checked")
        NavRow("Third-party notices", onNotices)
        onDiagnostics?.let { NavRow("Diagnostics", it, "Debug build only") }
        Secondary("Your learning history stays on this phone.")
    }
}
