package com.arashsajjadi.vocabsprig.ui.onboarding

import android.content.Intent
import android.speech.tts.TextToSpeech
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.speech.VoiceStatus
import com.arashsajjadi.vocabsprig.tutor.TutorStatus
import com.arashsajjadi.vocabsprig.ui.common.Heading
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.tutor.ModelViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val SAMPLE = "The city plans to mitigate the risk of flooding."

/** U06: what works on this phone, checked rather than assumed. */
@Composable
fun DeviceSetupScreen(graph: AppGraph, onTutor: () -> Unit, onSpeech: () -> Unit, onContinue: () -> Unit) {
    val voice by graph.speaker.status.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(Unit) { graph.speaker.start() }
    // Coming back from the voice settings checks again.
    var freeBytes by remember { mutableLongStateOf(context.filesDir.usableSpace) }
    LifecycleResumeEffect(Unit) {
        freeBytes = context.filesDir.usableSpace
        val status = graph.speaker.status.value
        if (status != VoiceStatus.READY && status != VoiceStatus.STARTING) graph.speaker.retry()
        onPauseOrDispose {}
    }
    val checker by produceState<TutorStatus?>(null) {
        value = withContext(Dispatchers.IO) { graph.tutor.service.status() }
    }
    val modelSize by produceState<Long?>(null) {
        value = withContext(Dispatchers.IO) {
            val memory = graph.tutor.conditions.totalMemoryMb()
            graph.tutor.models.recommended(memory).bytes
        }
    }
    ScreenColumn {
        Heading("Your phone")
        Panel {
            Text("Spoken English", style = MaterialTheme.typography.titleMedium)
            when (voice) {
                VoiceStatus.STARTING -> Secondary("Checking the offline voice…")
                VoiceStatus.READY -> {
                    Secondary("An offline voice is ready. Listening exercises work without a connection.")
                    SecondaryButton("Play a sample", onClick = { graph.speaker.speak(SAMPLE) })
                }
                VoiceStatus.NO_OFFLINE_VOICE, VoiceStatus.FAILED -> {
                    Secondary(
                        if (voice == VoiceStatus.FAILED) {
                            "The speech engine couldn't produce audio. Lessons still work; listening parts show text instead."
                        } else {
                            "No offline English voice is installed. Lessons still work; listening parts show text instead."
                        },
                    )
                    SecondaryButton("Get an offline voice", onClick = {
                        runCatching { context.startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)) }
                            .recoverCatching { context.startActivity(Intent("com.android.settings.TTS_SETTINGS")) }
                    })
                    LinkButton("Check again", { graph.speaker.retry() })
                }
                VoiceStatus.NO_ENGINE ->
                    Secondary("This phone has no speech engine. Lessons still work; listening parts show text instead.")
            }
        }
        Panel {
            Text("Voices and speech (optional)", style = MaterialTheme.typography.titleMedium)
            Secondary("Add another offline voice, from about 20 MB. You can also do this later in Settings.")
            SecondaryButton("Add speech packs", onSpeech)
        }
        Panel {
            Text("Words and lessons", style = MaterialTheme.typography.titleMedium)
            Secondary("Everything you need to study is inside the app. Nothing is downloaded and nothing is sent.")
        }
        Panel {
            Text("Sentence checker (optional)", style = MaterialTheme.typography.titleMedium)
            when (checker) {
                null -> Secondary("Checking…")
                is TutorStatus.Ready -> Secondary("A model is installed.")
                TutorStatus.NoModel -> Secondary("Not set up.")
                TutorStatus.Stopped -> Secondary("Off after the app closed while loading it. Test it again to use it.")
                is TutorStatus.TooLittleMemory -> Secondary("The installed model needs more memory than this phone has.")
                is TutorStatus.Untested -> Secondary("A model is installed. Test it once to use it.")
                TutorStatus.Unsupported -> Secondary("This phone can't run it. Everything else works without it.")
            }
            if (checker != TutorStatus.Unsupported) {
                Secondary(
                    "Your practice sentences can be checked on this phone if you add a model file" +
                        (modelSize?.let { " of about ${ModelViewModel.gigabytes(it)}" } ?: "") +
                        ". You can also do this later in Settings.",
                )
                SecondaryButton("Set up the checker", onTutor)
            }
        }
        Panel {
            Text("Storage", style = MaterialTheme.typography.titleMedium)
            Secondary("${ModelViewModel.gigabytes(freeBytes)} free on this phone.")
        }
        PrimaryButton("Continue", onContinue)
    }
}
