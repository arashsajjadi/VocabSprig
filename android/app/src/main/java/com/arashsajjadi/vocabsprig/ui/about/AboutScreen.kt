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
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.speech.VoiceStatus
import com.arashsajjadi.vocabsprig.BuildConfig
import com.arashsajjadi.vocabsprig.data.content.ContentDatabase
import com.arashsajjadi.vocabsprig.data.learner.LearnerDatabase
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.NavRow
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.common.ValueRow

private const val DEVELOPER_URL = "https://github.com/arashsajjadi"
private const val SOURCE_URL = "https://github.com/arashsajjadi/VocabSprig"
private const val DOCS = "$SOURCE_URL/blob/main"
private const val TEMPLATE_REVISION = "exercise-1"

private data class Versions(val content: String, val voice: String)

/** U25. */
@Composable
fun AboutScreen(graph: AppGraph, onNotices: () -> Unit) {
    val versions by produceState<Versions?>(null) {
        val content = graph.content.database().dao().meta("content_version").orEmpty()
        val voice = graph.speaker.awaitReady()
        val engine = graph.speaker.engineName ?: "system"
        val name = graph.speaker.voiceName.takeIf { voice == VoiceStatus.READY }
        value = Versions(content, name?.let { "$engine · $it" } ?: "no working offline voice")
    }
    val shown = versions ?: return LoadingState()
    val uri = LocalUriHandler.current
    fun open(url: String) = runCatching { uri.openUri(url) }

    ScreenColumn {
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
        ValueRow("Speech recognition", "not included")
        ValueRow("On-device tutor", "not included")
        Secondary("Runs entirely on this phone. The app has no internet permission.")

        SectionTitle("Links")
        NavRow("Developer", { open(DEVELOPER_URL) }, "github.com/arashsajjadi")
        NavRow("Source code", { open(SOURCE_URL) })
        NavRow("Release notes", { open("$DOCS/CHANGELOG.md") })
        NavRow("Accessibility", { open("$DOCS/docs/accessibility.md") })
        NavRow("Privacy", { open("$DOCS/docs/privacy.md") })
        NavRow("Scientific references", { open("$DOCS/docs/learning.md") })
        NavRow("Third-party notices", onNotices)
        Secondary("Links open in your browser.")

        SectionTitle("Independence")
        Secondary(
            "VocabSprig is independent. It is not affiliated with, endorsed by or approved by CELPIP, IELTS, ETS, " +
                "Duolingo, Pearson, Cambridge University Press & Assessment, Oxford University Press or any other " +
                "exam provider. Practice tasks are original and do not reproduce official test material.",
        )
        Secondary("Developed with AI-assisted software engineering using ChatGPT and Claude.")
    }
}
