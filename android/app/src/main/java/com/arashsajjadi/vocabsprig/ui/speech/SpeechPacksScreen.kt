package com.arashsajjadi.vocabsprig.ui.speech

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.speech.PackKind
import com.arashsajjadi.vocabsprig.speech.SpeechCheck
import com.arashsajjadi.vocabsprig.speech.SpeechPack
import com.arashsajjadi.vocabsprig.speech.VoiceStatus
import com.arashsajjadi.vocabsprig.ui.common.AppDialog
import com.arashsajjadi.vocabsprig.ui.common.ChoiceRow
import com.arashsajjadi.vocabsprig.ui.common.Heading
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.common.ValueRow
import com.arashsajjadi.vocabsprig.ui.tutor.ModelViewModel

/** Optional embedded voices and offline recognisers, installed from files the learner adds. */
@Composable
fun SpeechPacksScreen(graph: AppGraph) {
    val model: SpeechPacksViewModel = viewModel { SpeechPacksViewModel(graph) }
    val ui by model.ui.collectAsStateWithLifecycle()
    val phoneVoice by graph.speaker.status.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { graph.speaker.start() }
    val resolver = LocalContext.current.contentResolver
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) model.install(resolver, uris)
    }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }

    ScreenColumn {
        Heading("Voices and speech")
        Secondary(
            "Optional. A speech pack is a set of files you download once from the sherpa-onnx project and add " +
                "here; the app checks they are exact. Everything then runs on this phone.",
        )
        val context = LocalContext.current
        val free = remember(ui.message) { context.filesDir.usableSpace }
        Secondary("${ModelViewModel.gigabytes(free)} free on this phone.")
        ui.message?.let { Secondary(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
        ui.installing?.let { name ->
            Panel {
                Text("Copying and checking $name", style = MaterialTheme.typography.titleMedium)
                LinearProgressIndicator()
                LinkButton("Cancel", model::cancelInstall)
            }
        }
        PrimaryButton("Add files", { pick.launch(arrayOf("*/*")) }, enabled = ui.installing == null)
        if (ui.rows.any { it.installed }) {
            if (ui.checking) Secondary("Checking the installed packs on this phone…")
            ui.check?.let { CheckResult(it) }
            LinkButton("Check speech again", { model.check() })
        }

        if (ui.voices.isNotEmpty()) {
            SectionTitle("Voice for lessons")
            val phoneReady = phoneVoice == VoiceStatus.READY
            if (phoneReady) ChoiceRow("The phone's voice", ui.settings.neuralVoice == null, { model.useVoice(null) })
            ui.voices.forEach { choice ->
                ChoiceRow(
                    "${choice.speaker.name} (${choice.pack.pack.name})",
                    ui.settings.neuralVoice == choice.key || !phoneReady && choice == ui.voices.first() && ui.settings.neuralVoice == null,
                    { model.useVoice(choice) },
                )
            }
        }

        SectionTitle("Voices")
        // The check runs the voice in use and the recogniser in use, so only those show a result.
        val inUse = graph.speech.voiceFor(ui.settings)?.pack?.pack?.id ?: ui.voices.firstOrNull()?.pack?.pack?.id
        val threads = graph.speech.threads()
        ui.rows.filter { it.pack.kind == PackKind.VOICE }.forEach { row ->
            val engine = EngineState(ui.check?.voice, ui.check?.voiceTime).takeIf { row.pack.id == inUse }
            PackPanel(row, engine, threads, onRemove = { removing = row.pack.id }, extra = {
                if (row.installed) LinkButton("Play a sample", { model.sample(row.pack) })
            })
        }
        val recognisers = ui.rows.filter { it.pack.kind == PackKind.RECOGNISER }
        if (recognisers.isNotEmpty()) {
            SectionTitle("Speech recognition")
            Secondary("Shows the words heard in your recording. It does not score pronunciation.")
            val active = graph.speech.recogniser(ui.settings)?.pack?.id
            recognisers.forEach { row ->
                val engine = EngineState(ui.check?.recognised, ui.check?.recogniserTime).takeIf { row.pack.id == active }
                PackPanel(row, engine, threads, onRemove = { removing = row.pack.id }, extra = {
                    if (row.installed) ChoiceRow("Use this one", row.pack.id == active, { model.useRecogniser(row.pack) })
                })
            }
        }
    }

    removing?.let { id ->
        val pack: SpeechPack = ui.rows.firstOrNull { it.pack.id == id }?.pack ?: return@let
        AppDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${pack.name}?") },
            text = { Text("Lessons keep working. You can add the files again later.") },
            confirmButton = {
                TextButton(onClick = {
                    model.remove(pack)
                    removing = null
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Keep") } },
        )
    }
}

/** Plain results of the on-device check; the microphone is only ever used when the learner records. */
@Composable
private fun CheckResult(check: SpeechCheck) {
    Panel(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
        check.voice?.let { works ->
            Text(if (works) "Voice: works on this phone." else "Voice: did not work on this phone. Lessons use the phone's voice.")
        }
        when (check.recognised) {
            true -> Text("Speech recognition: heard the test sentence.")
            false -> Text(
                if (check.heard == null) "Speech recognition: did not run on this phone."
                else "Speech recognition: heard “${check.heard}” instead of “${SpeechCheck.SENTENCE}”",
            )
            null -> Unit
        }
    }
}

@Composable
private fun PackPanel(row: PackRow, engine: EngineState?, threads: Int, onRemove: () -> Unit, extra: @Composable () -> Unit) {
    val pack = row.pack
    Panel {
        Text(pack.name, style = MaterialTheme.typography.titleMedium)
        Secondary(pack.summary)
        ValueRow("Licence", pack.licence)
        ValueRow("Space when installed", SpeechPacksViewModel.megabytes(pack.installedBytes))
        ValueRow(
            "Status",
            when {
                row.installed -> "Installed"
                row.missing.size < pack.files.size -> "Needs ${row.missing.joinToString()}"
                else -> "Not installed"
            },
        )
        if (!row.installed) {
            SelectionContainer {
                Secondary(
                    pack.files.filter { it.name in row.missing }.joinToString("\n\n") {
                        "${it.name} (${SpeechPacksViewModel.megabytes(it.bytes)})\n${it.source}"
                    },
                )
            }
        }
        if (row.installed) EngineDetails(pack, engine, threads)
        extra()
        if (row.installed || row.missing.size < pack.files.size) LinkButton("Remove", onRemove)
    }
}

/** The installed files, where the engine runs and what its last check on this phone measured. */
@Composable
internal fun EngineDetails(pack: SpeechPack, engine: EngineState?, threads: Int) {
    Secondary("Installed files: " + pack.files.joinToString { "${it.name} (${it.sha256.take(8)})" })
    ValueRow("Runs on", "Main processor, $threads threads")
    ValueRow(
        "Last check",
        when {
            engine == null -> "Not the one in use"
            engine.works == null -> "Not checked yet"
            engine.works -> "Works"
            else -> "Did not work"
        },
    )
    engine?.time?.let {
        ValueRow("First run, with loading", "${it.coldMs} ms")
        ValueRow("Next run", "${it.warmMs} ms")
    }
}
