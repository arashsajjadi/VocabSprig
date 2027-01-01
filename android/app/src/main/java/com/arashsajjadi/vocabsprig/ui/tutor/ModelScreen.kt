package com.arashsajjadi.vocabsprig.ui.tutor

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import com.arashsajjadi.vocabsprig.tutor.InstalledModel
import com.arashsajjadi.vocabsprig.tutor.ModelSpec
import com.arashsajjadi.vocabsprig.tutor.Optimiser
import com.arashsajjadi.vocabsprig.tutor.Speculative
import com.arashsajjadi.vocabsprig.tutor.Tuning
import com.arashsajjadi.vocabsprig.ui.common.AppDialog
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.common.ValueRow
import com.arashsajjadi.vocabsprig.ui.theme.Spacing
import java.text.DateFormat
import java.util.Date

/** U06 and U24: the optional checker model: which to add, what it needs, and how it does on this phone. */
@Composable
fun ModelScreen(graph: AppGraph) {
    val model: ModelViewModel = viewModel { ModelViewModel(graph) }
    val ui by model.ui.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        model.refresh()
        onPauseOrDispose {}
    }
    val context = LocalContext.current
    val resolver = context.contentResolver
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.install(resolver, uri)
    }
    // The browser downloads the file: the app itself has no internet permission.
    fun download(spec: ModelSpec) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(spec.downloadUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            model.say("Your browser downloads the file. When it has finished, come back and choose it.")
        } catch (none: ActivityNotFoundException) {
            model.say("No app here can open the download. The address is under Details.")
        }
    }
    if (ui.loading) return LoadingState()
    if (ui.busy) KeepScreenOn()
    // The id of the model to remove, or EVERY for all of them.
    var removing by rememberSaveable { mutableStateOf<String?>(null) }

    ScreenColumn {
        Secondary(
            "An optional model checks the sentences you write, on this phone. Lessons, reviews and reports work " +
                "without it.",
        )
        if (!ui.supported) {
            Panel {
                Secondary("This phone can't run a checker model, which needs a 64-bit processor. Everything else works.")
            }
            return@ScreenColumn
        }
        ui.message?.let { Secondary(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
        ui.installing?.let { copied -> Copying(copied, ui.installSize, model::cancel) }
        ui.testing?.let { step -> Testing(step, model::cancel) }

        ui.current?.let { current -> Current(graph, model, ui, current, onRemove = { removing = current.spec.id }) }
        ui.waiting?.let { waiting ->
            SectionTitle("Added, not tested yet")
            Panel {
                Text(waiting.spec.name, style = MaterialTheme.typography.titleMedium)
                ui.current?.let { Secondary("${it.spec.name} stays in use until this one passes a test on this phone.") }
                PrimaryButton("Test ${waiting.spec.name}", { model.optimise(waiting, retest = false) }, enabled = !ui.busy)
                LongerTest(ui, waiting, model)
                LinkButton("Remove ${waiting.spec.name}", { removing = waiting.spec.id })
            }
        }

        SectionTitle("Add a model")
        Secondary("Download one below, then choose the file. It is kept only if every byte matches.")
        SecondaryButton("Choose the downloaded file", { pick.launch(arrayOf("*/*")) }, enabled = !ui.busy)
        Panel {
            Text("This phone", style = MaterialTheme.typography.titleMedium)
            if (ui.totalMemoryMb > 0) {
                val free = ui.availableMemoryMb.takeIf { it > 0 }?.let { ", ${memory(it)} free now" }.orEmpty()
                ValueRow("Memory (RAM)", memory(ui.totalMemoryMb) + free)
            }
            ValueRow("Storage free", ModelViewModel.gigabytes(ui.freeBytes))
        }
        ui.models.forEach { spec -> Choice(spec, ui, onDownload = { download(spec) }) }
        Panel {
            Text("No model", style = MaterialTheme.typography.titleMedium)
            Secondary("Lighter learning: every lesson, review, test and report. Only checking your own sentences is off.")
            if (ui.installed.isEmpty()) {
                Secondary("In use now")
            } else {
                SecondaryButton("Use no model", { removing = EVERY }, enabled = !ui.busy)
            }
        }
        Secondary("Accuracy was measured on a computer with these exact files; speed is measured here when you test.")
    }

    removing?.let { id ->
        val specs = ui.installed.map { it.spec }.filter { id == EVERY || it.id == id }
        if (specs.isEmpty()) return@let
        val name = specs.joinToString(" and ") { it.name }
        val left = ui.installed.map { it.spec } - specs.toSet()
        val after = when {
            ui.current?.spec in left -> "${ui.current?.spec?.name} stays in use."
            left.isNotEmpty() -> "${left.joinToString(" and ") { it.name }} stays installed."
            else -> "Sentences aren't checked until a model is added again."
        }
        AppDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove $name?") },
            text = { Text("$after Your progress is not affected.") },
            confirmButton = {
                TextButton(onClick = {
                    model.remove(specs)
                    removing = null
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Keep") } },
        )
    }
}

@Composable
private fun Copying(copied: Long, size: Long?, onCancel: () -> Unit) {
    Panel {
        Text("Copying and checking the file", style = MaterialTheme.typography.titleMedium)
        if (size != null && size > 0) {
            LinearProgressIndicator(progress = { (copied.toFloat() / size) }, modifier = Modifier.fillMaxWidth())
            Secondary("${ModelViewModel.gigabytes(copied)} of ${ModelViewModel.gigabytes(size)}")
        } else {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        LinkButton("Cancel", onCancel)
    }
}

@Composable
private fun Testing(step: String, onCancel: () -> Unit) {
    Panel {
        Text("Testing on this phone", style = MaterialTheme.typography.titleMedium)
        Secondary("This can take several minutes. Keep the app open.")
        Secondary("$step…", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        LinearProgressIndicator(Modifier.fillMaxWidth())
        LinkButton("Cancel", onCancel)
    }
}

@Composable
private fun Current(graph: AppGraph, model: ModelViewModel, ui: ModelUi, current: InstalledModel, onRemove: () -> Unit) {
    val spec = current.spec
    val tuning = ui.tuning?.takeIf { it.modelSha == spec.sha256 }
    SectionTitle(if (tuning != null) "In use" else "Installed")
    Panel {
        Text(spec.name, style = MaterialTheme.typography.titleMedium)
        ValueRow("Size", ModelViewModel.gigabytes(spec.bytes))
        ValueRow("Revision", spec.revision.take(8))
        ui.compute?.let { ValueRow("Set to use", ModelViewModel.processor(it).replaceFirstChar(Char::uppercase)) }
    }
    val compatibility = ui.models.firstOrNull { it.role == "compatibility" && it != spec }
    if (!spec.fits(ui.totalMemoryMb)) {
        Secondary(
            "This phone doesn't have enough memory for ${spec.name}, so it isn't used." +
                compatibility?.let { " Add ${it.name} instead." }.orEmpty(),
        )
    } else if (tuning == null) {
        PrimaryButton("Test on this phone", { model.optimise(current, retest = false) }, enabled = !ui.busy)
        Secondary(
            if (spec.highEnd) {
                "Tries the graphics processor with short test sentences. ${spec.name} is used only if it passes."
            } else {
                "Tries the graphics and main processors with short test sentences and keeps what works best."
            },
        )
        LongerTest(ui, current, model)
    } else {
        Results(tuning)
        if (spec.highEnd && tuning.medianMs > SLOW_ANSWER_MS && compatibility != null) {
            Secondary("Checks take a while with this model here. ${compatibility.name} is much quicker.")
        }
        if (!tuning.complete) {
            SecondaryButton(
                "Test again with more time", { model.optimise(current, retest = true, extended = true) }, enabled = !ui.busy,
            )
        }
        tuning.greeting?.let { greeting ->
            Panel {
                Text(greeting)
                SecondaryButton("Listen", { graph.speech.speak(greeting) })
            }
        }
        SecondaryButton("Test again", { model.optimise(current, retest = true) }, enabled = !ui.busy)
    }
    // The main processor is offered only if it worked: a large model also needs it to have been tried.
    val cpu = tuning?.measurements.orEmpty().filter { it.compute == Compute.CPU }
    val cpuWorks = cpu.any { it.usable } || !spec.highEnd && cpu.isEmpty()
    if (ui.preferCpu) {
        LinkButton("Let the app choose the processor", { model.useCpu(false) })
    } else if (ui.compute == Compute.GPU && cpuWorks) {
        LinkButton("Use the main processor instead", { model.useCpu(true) })
    }
    LinkButton("Remove model", onRemove)
}

@Composable
private fun LongerTest(ui: ModelUi, installed: InstalledModel, model: ModelViewModel) {
    if (ui.offerLonger != installed.spec.id) return
    SecondaryButton(
        "Test with more time", { model.optimise(installed, retest = false, extended = true) }, enabled = !ui.busy,
    )
}

/** One model the app accepts: what it is for, how it did in our tests, and whether this phone suits it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choice(spec: ModelSpec, ui: ModelUi, onDownload: () -> Unit) {
    var details by rememberSaveable(spec.id) { mutableStateOf(false) }
    val installed = ui.installed.any { it.spec == spec }
    Panel {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(spec.name, style = MaterialTheme.typography.titleMedium)
            if (spec.id == ui.recommended) {
                Text("Recommended", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
        kind(spec.role)?.let { Secondary(it) }
        spec.testedRight?.let { ValueRow("Judged right in our tests", percent(it)) }
        spec.testedWrong?.let { ValueRow("Verdicts that were wrong", percent(it)) }
        ValueRow("Size", ModelViewModel.gigabytes(spec.bytes))
        Secondary(suits(spec, ui.totalMemoryMb))
        if (installed) {
            Secondary("Installed")
        } else if (spec.fits(ui.totalMemoryMb)) {
            // The browser keeps its copy while the app copies it in, so both need room at once.
            if (ui.freeBytes < 2 * spec.bytes) {
                Secondary("Downloading and adding it needs about ${ModelViewModel.gigabytes(2 * spec.bytes)} free.")
            }
            if (spec.id == ui.recommended && ui.installed.isEmpty()) {
                PrimaryButton("Download ${spec.name}", onDownload, enabled = !ui.busy)
            } else {
                SecondaryButton("Download ${spec.name}", onDownload, enabled = !ui.busy)
            }
        }
        LinkButton(if (details) "Hide details" else "Details", { details = !details })
        if (details) {
            SelectionContainer {
                Secondary(
                    "File: ${spec.fileName}\nRevision: ${spec.revision}\nSHA-256: ${spec.sha256}\n" +
                        "Licence: ${spec.licence}\nFrom: ${spec.source}",
                )
            }
        }
    }
}

private fun kind(role: String): String? = when (role) {
    "primary" -> "Most accurate"
    "compatibility" -> "Balanced"
    "smaller" -> "Lightest"
    else -> null
}

private fun suits(spec: ModelSpec, totalMemoryMb: Long): String = when {
    !spec.fits(totalMemoryMb) -> "Needs a phone with ${spec.minimumGb} GB of memory."
    totalMemoryMb in 1 until spec.recommendedRamMb ->
        "This phone's memory may be too little for it" +
            if (spec.highEnd) ", so it is used only if it passes a test here." else "."
    spec.highEnd -> "Not yet tried on a physical phone, so it is used only if it passes a test here."
    else -> "Suits this phone's memory."
}

private fun percent(value: Double): String = "%.0f%%".format(value)

private fun memory(mb: Long): String = "%.1f GB".format(mb / 1024.0)

@Composable
private fun Results(tuning: Tuning) {
    Panel {
        Text("Last test", style = MaterialTheme.typography.titleMedium)
        ValueRow("Date", DateFormat.getDateInstance().format(Date(tuning.measuredAt)))
        ValueRow("Chosen", setup(tuning.compute, tuning.speculative))
        ValueRow("First load", seconds(tuning.coldMs))
        ValueRow("Typical answer", seconds(tuning.medianMs))
        tuning.measurements.firstOrNull { it.usable && it.compute == tuning.compute && it.speculative == tuning.speculative }
            ?.memoryMb?.let { ValueRow("App memory while loaded", memory(it.toLong())) }
        tuning.measurements.forEach { m ->
            // Other failures carry the runtime's own error text, which only the debug diagnostics show.
            val result = when (val failure = m.failure) {
                null -> "${m.correct} of ${m.total} correct, ${seconds(m.medianMs ?: 0)} typical"
                Optimiser.OUT_OF_TIME, Optimiser.SKIPPED_AFTER_CRASH -> failure
                else -> "didn't work on this phone"
            }
            Secondary("${setup(m.compute, m.speculative)}: $result")
        }
        if (tuning.warmed) Secondary("The phone got warm during the test, so checks may slow down after a while.")
        if (!tuning.complete) Secondary("Testing stopped early, so not every option was tried.")
        Secondary("Measured with short test questions; longer answers take longer.")
    }
}

/** The processor, and whether answers were drafted ahead (speculative decoding). */
private fun setup(compute: Compute, speculative: Speculative): String {
    val processor = ModelViewModel.processor(compute).replaceFirstChar(Char::uppercase)
    return when (speculative) {
        Speculative.OFF -> processor
        Speculative.ON -> "$processor, drafting ahead"
        Speculative.ADAPTIVE -> "$processor, drafting when it helps"
    }
}

private fun seconds(ms: Long): String = "%.1f s".format(ms / 1000.0)

/** Above this typical test answer, a high-end model makes a learner wait longer than is comfortable. */
private const val SLOW_ANSWER_MS = 15_000L

private const val EVERY = "every"

@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}
