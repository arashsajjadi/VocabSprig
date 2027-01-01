package com.arashsajjadi.vocabsprig.ui.speech

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.download.DownloadProblem
import com.arashsajjadi.vocabsprig.download.Downloads
import com.arashsajjadi.vocabsprig.download.TransferState
import com.arashsajjadi.vocabsprig.speech.PackKind
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.MeteredDialog
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.common.formatSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Offers a voice or speech recognition where it is first needed, with its size, and shows its download. Nothing
 * is shown once one is installed. "Later" keeps only a small link for the rest of this visit to the app.
 */
@Composable
fun SpeechOffer(graph: AppGraph, kind: PackKind) {
    val installed by graph.speech.installed.collectAsStateWithLifecycle()
    if (installed.any { it.pack.kind == kind }) return
    val pack = remember(kind) { graph.speech.suggested(kind, graph.tutor.conditions.totalMemoryMb()) } ?: return
    val id = Downloads.SPEECH_PREFIX + pack.id
    val transfers by remember { graph.downloads.transfers.states() }.collectAsState(emptyMap())
    val download = remember(pack) { graph.speech.download(pack.id) } ?: return
    var done by remember { mutableLongStateOf(0L) }
    var later by rememberSaveable(kind) { mutableStateOf(kind in graph.speech.declined) }
    var metered by rememberSaveable(kind) { mutableStateOf(false) }
    val transfer = transfers[id]
    LaunchedEffect(transfer) { done = withContext(Dispatchers.IO) { graph.downloads.job.done(download) } }
    fun start() = graph.downloads.transfers.start(id)
    fun download() {
        if (graph.downloads.metered()) metered = true else start()
    }
    val size = formatSize(download.totalBytes)
    val name = if (kind == PackKind.VOICE) "an offline voice" else "speech recognition"

    when (transfer) {
        is TransferState.Running -> {
            val bytes = if (transfer.done >= 0) transfer.done else done
            Text("Downloading $name: ${formatSize(bytes)} of $size", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            LinearProgressIndicator(
                progress = { bytes.toFloat() / download.totalBytes },
                modifier = Modifier.fillMaxWidth(),
                drawStopIndicator = {},
            )
            LinkButton("Cancel download", { graph.downloads.transfers.cancel(id) })
        }
        is TransferState.Waiting -> {
            Secondary(
                when {
                    !graph.downloads.online() -> "The download of $name is waiting for a connection."
                    transfer.retrying -> "The download of $name was interrupted. Trying again shortly."
                    else -> "Starting the download of $name."
                },
            )
            LinkButton("Cancel download", { graph.downloads.transfers.cancel(id) })
        }
        is TransferState.Failed -> {
            Secondary(
                if (transfer.problem == DownloadProblem.NO_SPACE) "Not enough storage for $name."
                else "The download of $name stopped.",
            )
            LinkButton("Try again", ::download)
        }
        null -> if (later) {
            LinkButton("Add $name ($size download)", ::download)
        } else {
            Secondary(
                if (kind == PackKind.VOICE) {
                    "This phone has no offline voice. Add one to hear words and sentences ($size download)."
                } else {
                    "To see what was heard, add speech recognition ($size download). It runs on this phone."
                },
            )
            SecondaryButton("Download $name", ::download)
            LinkButton("Later", {
                later = true
                graph.speech.declined += kind
            })
        }
    }
    if (metered) {
        MeteredDialog(download.totalBytes, graph.downloads.connected(), onDownload = {
            start()
            metered = false
        }, onDismiss = { metered = false })
    }
}
