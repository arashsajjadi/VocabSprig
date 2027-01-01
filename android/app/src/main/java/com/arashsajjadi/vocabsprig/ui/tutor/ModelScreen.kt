package com.arashsajjadi.vocabsprig.ui.tutor

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.tutor.Compute
import com.arashsajjadi.vocabsprig.tutor.ModelSpec
import com.arashsajjadi.vocabsprig.tutor.Optimiser
import com.arashsajjadi.vocabsprig.tutor.Tuning
import com.arashsajjadi.vocabsprig.ui.common.AppDialog
import com.arashsajjadi.vocabsprig.ui.common.Heading
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.common.ValueRow
import java.text.DateFormat
import java.util.Date

/** U06 and U24: the optional tutor model, what it needs and how it performs on this phone. */
@Composable
fun ModelScreen(graph: AppGraph) {
    val model: ModelViewModel = viewModel { ModelViewModel(graph) }
    val ui by model.ui.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        model.refresh()
        onPauseOrDispose {}
    }
    val resolver = LocalContext.current.contentResolver
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.install(resolver, uri)
    }
    if (ui.loading) return LoadingState()
    if (ui.busy) KeepScreenOn()
    var removing by rememberSaveable { mutableStateOf<String?>(null) }

    ScreenColumn {
        Heading("Sentence checker")
        Secondary(
            "The checker reads your practice sentences entirely on this phone, using a model file you add " +
                "yourself. It is optional: lessons, reviews and reports work without it.",
        )
        if (!ui.supported) {
            Panel { Secondary("This phone can't run the checker model, which needs a 64-bit processor.") }
            return@ScreenColumn
        }
        ui.message?.let { Secondary(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
        ui.installing?.let { copied ->
            Panel {
                Text("Copying and checking the file", style = MaterialTheme.typography.titleMedium)
                val size = ui.installSize
                if (size != null && size > 0) {
                    LinearProgressIndicator(progress = { (copied.toFloat() / size) }, modifier = Modifier.fillMaxWidth())
                    Secondary("${ModelViewModel.gigabytes(copied)} of ${ModelViewModel.gigabytes(size)}")
                } else {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                LinkButton("Cancel", model::cancel)
            }
        }
        ui.testing?.let { step ->
            Panel {
                Text("Testing on this phone", style = MaterialTheme.typography.titleMedium)
                Secondary("This can take a few minutes. Keep the app open.")
                Secondary("$step…")
                LinearProgressIndicator(Modifier.fillMaxWidth())
                LinkButton("Cancel", model::cancel)
            }
        }

        val installed = ui.installed.firstOrNull()
        val compatibility = ui.models.firstOrNull { it.role == "compatibility" }
        if (installed != null) {
            SectionTitle("Installed")
            Panel {
                Text(installed.spec.name, style = MaterialTheme.typography.titleMedium)
                ValueRow("Size", ModelViewModel.gigabytes(installed.spec.bytes))
                ValueRow("Revision", installed.spec.revision.take(8))
                ui.compute?.let { ValueRow("Set to use", ModelViewModel.processor(it).replaceFirstChar(Char::uppercase)) }
            }
            val spec = installed.spec
            val tuning = ui.tuning?.takeIf { it.modelSha == spec.sha256 }
            if (!spec.fits(ui.totalMemoryMb)) {
                Secondary(
                    "This phone doesn't have enough memory for ${spec.name}, so it isn't used." +
                        compatibility?.let { " Add ${it.name} instead." }.orEmpty(),
                )
            } else if (tuning == null) {
                PrimaryButton("Test on this phone", { model.optimise(retest = false) }, enabled = !ui.busy)
                Secondary("Tries the graphics and main processors with short test sentences and keeps what works best.")
                if (spec.highEnd) Secondary("${spec.name} is used only after it passes this test.")
                if (ui.offerLonger) {
                    SecondaryButton("Test with more time", { model.optimise(retest = false, extended = true) }, enabled = !ui.busy)
                }
            } else {
                Results(tuning)
                if (spec.highEnd && tuning.medianMs > SLOW_ANSWER_MS && compatibility != null) {
                    Secondary("Checks take a while with this model here. ${compatibility.name} is much quicker.")
                }
                if (!tuning.complete) {
                    SecondaryButton("Test again with more time", { model.optimise(retest = true, extended = true) }, enabled = !ui.busy)
                }
                tuning.greeting?.let { greeting ->
                    Panel {
                        Text(greeting)
                        SecondaryButton("Listen", { graph.speech.speak(greeting) })
                    }
                }
                SecondaryButton("Test again", { model.optimise(retest = true) }, enabled = !ui.busy)
            }
            // The main processor is offered only if it worked: a large model also needs it to have been tried.
            val cpu = tuning?.measurements.orEmpty().filter { it.compute == Compute.CPU }
            val cpuWorks = cpu.any { it.usable } || !spec.highEnd && cpu.isEmpty()
            if (ui.preferCpu) {
                LinkButton("Let the app choose the processor", { model.useCpu(false) })
            } else if (ui.compute == Compute.GPU && cpuWorks) {
                LinkButton("Use the main processor instead", { model.useCpu(true) })
            }
            LinkButton("Remove model", { removing = installed.spec.id })
        }

        SectionTitle(if (installed == null) "Add a model" else "Replace the model")
        Secondary("Download a file on any computer or phone, copy it here, then choose it. The app checks it is exact.")
        // The recommended model first, and those this phone can't run last.
        ui.models.sortedWith(compareBy({ it.id != ui.recommended }, { !it.fits(ui.totalMemoryMb) }))
            .forEach { spec -> Accepted(spec, ui.totalMemoryMb, spec.id == ui.recommended) }
        val context = LocalContext.current
        val free = remember(ui.installed) { context.filesDir.usableSpace }
        Secondary("${ModelViewModel.gigabytes(free)} free on this phone.")
        SecondaryButton("Install from file", { pick.launch(arrayOf("*/*")) }, enabled = !ui.busy)
    }

    removing?.let { id ->
        val spec = ui.models.firstOrNull { it.id == id } ?: return@let
        AppDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${spec.name}?") },
            text = { Text("Sentences aren't checked until a model is added again. Your progress is not affected.") },
            confirmButton = {
                TextButton(onClick = {
                    model.remove(spec)
                    removing = null
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Keep") } },
        )
    }
}

@Composable
private fun Accepted(spec: ModelSpec, totalMemoryMb: Long, recommended: Boolean) {
    Panel {
        Text(spec.name + if (recommended) " (recommended for this phone)" else "", style = MaterialTheme.typography.titleMedium)
        ValueRow("Size", ModelViewModel.gigabytes(spec.bytes))
        ValueRow("Licence", spec.licence)
        if (!spec.fits(totalMemoryMb)) {
            Secondary("Needs a phone with ${spec.memoryGb} GB of memory.")
        } else if (totalMemoryMb in 1 until spec.minimumRamMb) {
            Secondary("This phone has about ${"%.0f".format(totalMemoryMb / 1024.0)} GB of memory, which may be too little.")
        }
        SelectionContainer {
            Secondary("File: ${spec.fileName}\nFrom: ${spec.source}\nSHA-256: ${spec.sha256}")
        }
    }
}

@Composable
private fun Results(tuning: Tuning) {
    Panel {
        Text("Last test", style = MaterialTheme.typography.titleMedium)
        ValueRow("Date", DateFormat.getDateInstance().format(Date(tuning.measuredAt)))
        ValueRow("Chosen", ModelViewModel.processor(tuning.compute).replaceFirstChar(Char::uppercase))
        ValueRow("First load", seconds(tuning.coldMs))
        ValueRow("Typical answer", seconds(tuning.medianMs))
        tuning.measurements.forEach { m ->
            // Other failures carry the runtime's own error text, which only the debug diagnostics show.
            val result = when (val failure = m.failure) {
                null -> "${m.correct} of ${m.total} correct, ${seconds(m.medianMs ?: 0)} typical"
                Optimiser.OUT_OF_TIME, Optimiser.SKIPPED_AFTER_CRASH -> failure
                else -> "didn't work on this phone"
            }
            Secondary("${ModelViewModel.processor(m.compute).replaceFirstChar(Char::uppercase)}: $result")
        }
        if (!tuning.complete) Secondary("Testing stopped early, so not every option was tried.")
        Secondary("Measured with short test questions; longer answers take longer.")
    }
}

private fun seconds(ms: Long): String = "%.1f s".format(ms / 1000.0)

/** Above this typical test answer, a high-end model makes a learner wait longer than is comfortable. */
private const val SLOW_ANSWER_MS = 15_000L

@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}
