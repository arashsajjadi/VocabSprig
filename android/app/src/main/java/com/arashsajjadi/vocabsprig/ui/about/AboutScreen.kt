package com.arashsajjadi.vocabsprig.ui.about

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.arashsajjadi.vocabsprig.BuildConfig
import com.arashsajjadi.vocabsprig.ui.common.LogoTile
import com.arashsajjadi.vocabsprig.ui.common.NavRow
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.common.ValueRow

private const val DEVELOPER_URL = "https://github.com/arashsajjadi"
private const val SOURCE_URL = "https://github.com/arashsajjadi/VocabSprig"

/** Who made the app, its version and documents, and, kept apart at the end, what can be removed. */
@Composable
fun AboutScreen(
    onDocument: (String) -> Unit,
    onNotices: () -> Unit,
    onSpeechDownloads: () -> Unit,
    onDeleteData: () -> Unit,
    onDiagnostics: (() -> Unit)? = null,
) {
    val uri = LocalUriHandler.current
    fun open(url: String) = runCatching { uri.openUri(url) }

    ScreenColumn {
        LogoTile(72.dp)
        Text("VocabSprig", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        Text("Learn. Recall. Speak.")
        Text("Arash Sajjadi: creator, original concept owner and product lead.")
        Secondary("Developed with assistance from ChatGPT and Claude.")
        Secondary("© 2026 Arash Sajjadi. Source code under Apache-2.0.")
        ValueRow("Version", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        Secondary("Your learning stays on this phone. Nothing about you is sent anywhere.")

        SectionTitle("Read")
        NavRow("Privacy", { onDocument("privacy.md") })
        NavRow("Third-party notices", onNotices)
        NavRow("Accessibility", { onDocument("accessibility.md") })
        NavRow("Release notes", { onDocument("CHANGELOG.md") })
        NavRow("How VocabSprig teaches", { onDocument("learning.md") })

        SectionTitle("Online")
        NavRow("Source code", { open(SOURCE_URL) })
        NavRow("Report a problem on GitHub", { open("$SOURCE_URL/issues") })
        NavRow("Developer", { open(DEVELOPER_URL) })
        Secondary("Links open in your browser. Don't put personal data in a public issue.")

        SectionTitle("Independence")
        Secondary(
            "VocabSprig is independent. It is not affiliated with, endorsed by or approved by CELPIP, IELTS, ETS, " +
                "Duolingo, Pearson, Cambridge University Press & Assessment, Oxford University Press or any other " +
                "exam provider. Practice tasks are original and do not reproduce official test material.",
        )

        SectionTitle("Storage and data")
        NavRow("Speech downloads", onSpeechDownloads)
        NavRow("Delete data", onDeleteData)
        onDiagnostics?.let { NavRow("Diagnostics", it, "Debug build only") }
    }
}
