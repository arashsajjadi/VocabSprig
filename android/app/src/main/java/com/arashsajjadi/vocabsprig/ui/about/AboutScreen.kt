package com.arashsajjadi.vocabsprig.ui.about

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.BuildConfig
import com.arashsajjadi.vocabsprig.data.content.ContentDatabase
import com.arashsajjadi.vocabsprig.data.learner.LearnerDatabase
import com.arashsajjadi.vocabsprig.speech.VoiceStatus
import com.arashsajjadi.vocabsprig.tutor.Compute
import com.arashsajjadi.vocabsprig.tutor.TutorStatus
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.LogoTile
import com.arashsajjadi.vocabsprig.ui.common.NavRow
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.common.ValueRow
import com.arashsajjadi.vocabsprig.ui.tutor.ModelViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val DEVELOPER_URL = "https://github.com/arashsajjadi"
private const val SOURCE_URL = "https://github.com/arashsajjadi/VocabSprig"
private const val TEMPLATE_REVISION = "exercise-1"

/** What this installation actually has, read when the screen opens. */
private data class Installed(
    val content: String,
    val voice: String,
    val recogniser: String,
    val tutor: String,
    val processor: String?,
)

/** U25. */
@Composable
fun AboutScreen(graph: AppGraph, onDocument: (String) -> Unit, onNotices: () -> Unit) {
    val installed by produceState<Installed?>(null) { value = installed(graph) }
    val shown = installed ?: return LoadingState()
    val uri = LocalUriHandler.current
    fun open(url: String) = runCatching { uri.openUri(url) }

    ScreenColumn {
        LogoTile(72.dp)
        Text("VocabSprig", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        Text("Learn. Recall. Speak.")
        Text("Created by Arash Sajjadi")
        Text("Original concept, product direction and project ownership by Arash Sajjadi.")
        Secondary("© 2026 Arash Sajjadi. Source code under Apache-2.0.")

        SectionTitle("Version")
        ValueRow("App", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        ValueRow("Words and lessons", shown.content)
        ValueRow("Data formats", "content ${ContentDatabase.SCHEMA_VERSION} · history ${LearnerDatabase.SCHEMA_VERSION}")
        ValueRow("Exercise templates", TEMPLATE_REVISION)
        ValueRow("Voice", shown.voice)
        ValueRow("Speech recognition", shown.recogniser)
        ValueRow("Sentence checker model", shown.tutor)
        shown.processor?.let { ValueRow("Checker runs on", it) }
        ValueRow("Checker instructions", graph.tutor.promptVersion)
        Secondary("Runs entirely on this phone. The app has no internet permission.")

        SectionTitle("Links")
        NavRow("Developer", { open(DEVELOPER_URL) }, "github.com/arashsajjadi")
        NavRow("Source code", { open(SOURCE_URL) })
        NavRow("Report a problem", { open("$SOURCE_URL/issues") })
        Secondary("Links open in your browser. Don't put personal data in a public issue.")

        SectionTitle("Documents")
        NavRow("Release notes", { onDocument("CHANGELOG.md") })
        NavRow("Accessibility", { onDocument("accessibility.md") })
        NavRow("Privacy", { onDocument("privacy.md") })
        NavRow("Scientific references", { onDocument("learning.md") })
        NavRow("Third-party notices", onNotices)

        SectionTitle("Independence")
        Secondary(
            "VocabSprig is independent. It is not affiliated with, endorsed by or approved by CELPIP, IELTS, ETS, " +
                "Duolingo, Pearson, Cambridge University Press & Assessment, Oxford University Press or any other " +
                "exam provider. Practice tasks are original and do not reproduce official test material.",
        )
        Secondary("Developed with AI-assisted software engineering using ChatGPT and Claude.")
    }
}

private suspend fun installed(graph: AppGraph): Installed {
    val settings = graph.settings.current()
    val content = graph.content.database().dao().meta("content_version").orEmpty()
    val system = graph.speaker.awaitReady()
    val embedded = graph.speech.voiceFor(settings)
    val voice = when {
        embedded != null -> "${embedded.pack.pack.name} · ${embedded.speaker.name}"
        system == VoiceStatus.READY -> "${graph.speaker.engineName ?: "Phone"} · ${graph.speaker.voiceName ?: "default voice"}"
        else -> "no working offline voice"
    }
    return withContext(Dispatchers.IO) {
        val recogniser = graph.speech.recogniser(settings)?.pack?.name ?: "not installed"
        val (tutor, processor) = when (val status = graph.tutor.service.status()) {
            is TutorStatus.Ready -> "${status.model.spec.name} · revision ${status.model.spec.revision.take(8)}" to
                "set to use the " + ModelViewModel.processor(status.settings.compute) +
                (if (status.tuned) ", chosen by a test on this phone" else ", not yet tested")
            TutorStatus.NoModel -> "no model installed" to null
            TutorStatus.Stopped -> "off after the app closed while loading it" to null
            is TutorStatus.TooLittleMemory -> "${status.model.name}, not used: too little memory" to null
            is TutorStatus.Untested -> "${status.model.name}, not used until it passes the test" to null
            TutorStatus.Unsupported -> "this phone cannot run it" to null
        }
        Installed(content, voice, recogniser, tutor, processor)
    }
}
