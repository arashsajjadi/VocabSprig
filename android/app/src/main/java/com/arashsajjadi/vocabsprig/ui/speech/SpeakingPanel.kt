package com.arashsajjadi.vocabsprig.ui.speech

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.speech.AudioProblem
import com.arashsajjadi.vocabsprig.speech.PackKind
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.theme.Spacing

/**
 * Record, listen back and compare. [model] is what the voice says for comparison, or null when the learner is
 * speaking freely. [onTypeInstead] offers the same task in writing.
 */
@Composable
fun SpeakingPanel(
    graph: AppGraph,
    recorder: RecorderViewModel,
    maxSeconds: Int,
    model: String?,
    onTypeInstead: (() -> Unit)? = null,
    /** Sends the learner's corrected transcript to the sentence checker. */
    onCheck: ((String) -> Unit)? = null,
    /** Called while recording, so that time speaking counts as studying. */
    onActive: () -> Unit = {},
) {
    val state by recorder.state.collectAsStateWithLifecycle()
    val canSpeak by graph.speech.canSpeak.collectAsStateWithLifecycle(false)
    val installed by graph.speech.installed.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var muted by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) recorder.start(maxSeconds) else recorder.denied()
    }
    // The microphone is asked for only when the learner taps to speak.
    fun record() {
        muted = false
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            recorder.start(maxSeconds)
        } else {
            permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    fun listen(play: () -> Unit) {
        muted = graph.speech.mediaMuted()
        play()
    }

    Panel {
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)) {
            Secondary("This device has no microphone. Say it aloud, or listen and compare by ear.")
            onTypeInstead?.let { LinkButton("Type your answer instead", it) }
            return@Panel
        }
        when (val current = state) {
            RecordState.Idle -> {
                SecondaryButton("Tap to speak", ::record)
                Secondary("Recording starts only when you tap. It stays on this phone and is deleted when you move on.")
                onTypeInstead?.let { LinkButton("Type your answer instead", it) }
            }
            is RecordState.Recording -> {
                LaunchedEffect(current.elapsedMs / 10_000) { onActive() }
                // Announced once: reading the running time aloud would end up in the recording.
                Text("Recording", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                Text("${clock(current.elapsedMs)} of ${clock(current.maxMs)}")
                LinearProgressIndicator(
                    progress = { current.level },
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Microphone level" },
                    drawStopIndicator = {},
                )
                SecondaryButton("Stop", recorder::stop)
                LinkButton("Delete", recorder::discard)
            }
            is RecordState.Recorded -> {
                Text("Recorded ${"%.1f".format(current.pcm.durationMs / 1000.0)} seconds")
                advice(current)?.let { Secondary(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                if (muted) Secondary("Your media volume is off.")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    LinkButton("Listen to myself", { listen(recorder::playRecording) })
                    if (model != null && canSpeak) {
                        LinkButton("Listen to the model", { listen { graph.speech.speak(model) } })
                        LinkButton("Compare", { listen { recorder.compare(model) } })
                    }
                }
                if (installed.any { it.pack.kind == PackKind.RECOGNISER }) {
                    Transcript(current.heard, recorder::transcribe, onCheck)
                } else {
                    SpeechOffer(graph, PackKind.RECOGNISER)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    LinkButton("Record again", ::record)
                    LinkButton("Delete", recorder::discard)
                }
            }
            RecordState.Denied -> {
                Secondary("VocabSprig can't use the microphone. You can allow it in the phone's settings.")
                LinkButton("Open app settings", {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                    )
                })
                LinkButton("Try again", ::record)
                onTypeInstead?.let { LinkButton("Type your answer instead", it) }
            }
            RecordState.Unavailable -> {
                Secondary("The microphone couldn't be used. Another app or a phone call may be using it.")
                LinkButton("Try again", ::record)
                onTypeInstead?.let { LinkButton("Type your answer instead", it) }
            }
        }
    }
}

@Composable
private fun Transcript(heard: Heard?, onAsk: () -> Unit, onCheck: ((String) -> Unit)?) {
    when (heard) {
        null -> LinkButton("Show what was heard", onAsk)
        Heard.Listening -> Secondary("Listening to your recording…")
        Heard.Failed -> Secondary("This recording couldn't be turned into words.")
        is Heard.Words -> {
            Text(if (heard.text.isBlank()) "No words were heard." else "Heard: “${heard.text}”")
            Secondary(
                "A computer's guess at your words, not a pronunciation score. It can mishear clear speech, " +
                    "especially with an accent, and can guess past real mistakes.",
            )
            if (onCheck != null && heard.text.isNotBlank()) {
                var words by rememberSaveable(heard.text) { mutableStateOf(heard.text) }
                OutlinedTextField(
                    value = words,
                    onValueChange = { words = it },
                    label = { Text("What you said (fix what it misheard)") },
                    modifier = Modifier.fillMaxWidth(),
                )
                LinkButton("Check what I said", { onCheck(words.trim()) })
            }
        }
    }
}

/** The one thing to fix before comparing, if the recording itself has a problem. */
private fun advice(recorded: RecordState.Recorded): String? {
    if (recorded.interrupted) return "Recording stopped because another app or a phone call took the audio."
    return when (recorded.check.problem) {
        AudioProblem.TOO_SHORT -> "That was very short. Tap Stop only after you finish speaking."
        AudioProblem.SILENT -> "No sound was picked up. Check that the microphone isn't muted or covered."
        AudioProblem.TOO_QUIET -> "Your voice is very quiet. Move a little closer to the phone."
        AudioProblem.CLIPPED -> "The sound is distorted. Hold the phone a little further away."
        AudioProblem.NOISY -> "There is a lot of background noise. A quieter place will make it easier to hear yourself."
        null -> null
    }
}

private fun clock(ms: Long): String = "%d:%02d".format(ms / 60_000, ms / 1_000 % 60)
