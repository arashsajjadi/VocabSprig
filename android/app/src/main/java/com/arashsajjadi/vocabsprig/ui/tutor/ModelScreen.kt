package com.arashsajjadi.vocabsprig.ui.tutor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.download.DownloadProblem
import com.arashsajjadi.vocabsprig.tutor.ModelSpec
import com.arashsajjadi.vocabsprig.tutor.TierRow
import com.arashsajjadi.vocabsprig.tutor.TierState
import com.arashsajjadi.vocabsprig.tutor.Unfit
import com.arashsajjadi.vocabsprig.ui.common.AppDialog
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.common.formatSize
import com.arashsajjadi.vocabsprig.ui.theme.Spacing
import java.util.Locale

/** The AI sentence checker: three optional models, one recommended, and a way to try it. */
@Composable
fun ModelScreen(graph: AppGraph, onTryIt: () -> Unit) {
    val model: ModelViewModel = viewModel { ModelViewModel(graph) }
    val ui by model.ui.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        model.refresh()
        onPauseOrDispose {}
    }
    if (ui.loading) return LoadingState()
    if (ui.rows.any { it.state == TierState.Checking }) KeepScreenOn()
    // The id of the model waiting for "use mobile data?", and of the one waiting for "remove?".
    var metered by rememberSaveable { mutableStateOf<String?>(null) }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    fun download(spec: ModelSpec) {
        if (model.metered()) metered = spec.id else model.download(spec)
    }

    ScreenColumn {
        Secondary("An optional AI model checks sentences you write, on this phone. Nothing you write leaves it.")
        if (ui.ready) {
            Panel {
                Text(
                    "The AI sentence checker is ready",
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                )
                PrimaryButton("Try it now", onTryIt)
            }
        }
        ui.problem?.let { Secondary(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
        if (ui.unsupported) {
            Secondary("This phone can't run it. Lessons, reviews and sentence building work without it.")
        }
        // One primary button: the recommended download while nothing is ready or on the way.
        val suggest = !ui.ready && ui.rows.none { it.state.busy }
        ui.rows.forEach { row ->
            TierPanel(
                row,
                primary = suggest && row.recommended,
                online = remember(row.state) { model.online() },
                onDownload = { download(row.spec) },
                onStop = { model.stop(row) },
                onDiscard = { model.discard(row.spec) },
                onUse = { model.use(row.spec) },
                onCheckAgain = { model.checkAgain(row.spec) },
                onRemove = { removing = row.spec.id },
            )
        }
        Secondary("Downloaded from their publisher on Hugging Face. Licences are under About, Third-party notices.")
    }

    metered?.let { id ->
        val row = ui.rows.firstOrNull { it.spec.id == id } ?: return@let
        AppDialog(
            onDismissRequest = { metered = null },
            title = { Text("Use mobile data?") },
            text = { Text("This download is ${formatSize(row.spec.bytes)}. Waiting for Wi-Fi may save you money.") },
            confirmButton = {
                TextButton(onClick = {
                    model.download(row.spec)
                    metered = null
                }) { Text("Download") }
            },
            dismissButton = { TextButton(onClick = { metered = null }) { Text("Not now") } },
        )
    }
    removing?.let { id ->
        val row = ui.rows.firstOrNull { it.spec.id == id } ?: return@let
        AppDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${row.tier.label}?") },
            text = { Text("You can download it again. Your progress is not affected.") },
            confirmButton = {
                TextButton(onClick = {
                    model.remove(row.spec)
                    removing = null
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Keep") } },
        )
    }
}

private val TierState.busy: Boolean
    get() = this is TierState.Downloading || this is TierState.Waiting || this == TierState.Checking

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TierPanel(
    row: TierRow,
    primary: Boolean,
    online: Boolean,
    onDownload: () -> Unit,
    onStop: () -> Unit,
    onDiscard: () -> Unit,
    onUse: () -> Unit,
    onCheckAgain: () -> Unit,
    onRemove: () -> Unit,
) {
    val size = row.spec.bytes
    val name = row.tier.label
    Panel {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(name, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            if (row.recommended) {
                Text("Recommended", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
        Secondary("${formatSize(size)} download. ${row.tier.summary}")
        status(row.state, size, online)?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
        when (val state = row.state) {
            is TierState.Downloading -> Bar(state.done, size)
            is TierState.Partial -> Bar(state.done, size)
            TierState.Checking -> LinearProgressIndicator(Modifier.fillMaxWidth())
            else -> Unit
        }
        val action: @Composable (String, () -> Unit) -> Unit = { label, onClick ->
            if (primary) PrimaryButton(label, onClick) else SecondaryButton(label, onClick)
        }
        when (val state = row.state) {
            is TierState.Unsupported -> if (state.installed) LinkButton("Remove $name", onRemove)
            is TierState.NoSpace -> Unit
            // The size is on the button, since one tap starts the download on Wi-Fi.
            TierState.NotDownloaded -> action("Download $name · ${formatSize(size)}", onDownload)
            is TierState.Partial -> {
                action("Resume $name", onDownload)
                LinkButton("Delete partial download", onDiscard)
            }
            is TierState.Waiting, is TierState.Downloading -> SecondaryButton("Cancel", onStop)
            is TierState.Failed -> {
                action("Try again", onDownload)
                if (state.done > 0) LinkButton("Delete partial download", onDiscard)
            }
            TierState.Checking -> SecondaryButton("Cancel", onStop)
            TierState.Downloaded, TierState.Ready -> {
                SecondaryButton("Use $name", onUse)
                LinkButton("Remove $name", onRemove)
            }
            TierState.InUse -> {
                // The way out when the checker in use stops starting.
                LinkButton("Test $name again", onCheckAgain)
                LinkButton("Remove $name", onRemove)
            }
            TierState.CheckFailed -> {
                SecondaryButton("Test again", onCheckAgain)
                LinkButton("Remove $name", onRemove)
            }
        }
    }
}

@Composable
private fun Bar(done: Long, total: Long) {
    LinearProgressIndicator(
        progress = { (done.toFloat() / total).coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth(),
        drawStopIndicator = {},
    )
}

private fun status(state: TierState, size: Long, online: Boolean): String? = when (state) {
    is TierState.Unsupported -> when (val reason = state.reason) {
        Unfit.Processor -> "This phone's processor can't run it."
        Unfit.LowMemoryDevice -> "Not offered: Android marks this phone as low on memory."
        is Unfit.Memory -> "Needs about ${gigabytes(reason.neededMb.toLong())} of memory. This phone has ${gigabytes(reason.hasMb)}."
        Unfit.NotReleased -> "Not offered yet: it hasn't been tried on a physical phone."
    }
    is TierState.NoSpace -> "Not enough storage. It needs ${formatSize(state.needed)} free."
    TierState.NotDownloaded -> null
    is TierState.Partial -> "${formatSize(state.done)} of ${formatSize(size)} downloaded"
    // Queued work also shows as waiting, so the connection is only named when there is none.
    is TierState.Waiting -> when {
        !online -> "Waiting for a connection"
        state.retrying -> "The download was interrupted. Trying again shortly"
        else -> "Starting the download"
    } +
        if (state.done > 0) ". ${formatSize(state.done)} of ${formatSize(size)} downloaded" else ""
    is TierState.Downloading ->
        "${formatSize(state.done)} of ${formatSize(size)} downloaded, ${formatSize((size - state.done).coerceAtLeast(0))} left"
    is TierState.Failed -> when (state.problem) {
        DownloadProblem.NETWORK -> "The download stopped. Check your connection."
        DownloadProblem.UNAVAILABLE -> "The publisher's file isn't available right now."
        DownloadProblem.CORRUPT -> "The file arrived damaged, so it was deleted."
        DownloadProblem.NO_SPACE -> "Not enough storage."
        DownloadProblem.OTHER -> "The download stopped."
    }
    TierState.Downloaded, TierState.Ready -> "Downloaded"
    TierState.Checking -> "Testing that it works on this phone. This can take a few minutes."
    TierState.InUse -> "In use"
    TierState.CheckFailed -> "It didn't pass the test on this phone."
}

private fun gigabytes(mb: Long): String = "%.1f GB".format(Locale.US, mb / 1024.0)

@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}
