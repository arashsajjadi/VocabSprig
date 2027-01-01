package com.arashsajjadi.vocabsprig.ui.sync

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.reports.ReportText
import com.arashsajjadi.vocabsprig.sync.ExportOptions
import com.arashsajjadi.vocabsprig.sync.ImportPreview
import com.arashsajjadi.vocabsprig.sync.ImportResult
import com.arashsajjadi.vocabsprig.sync.Relation
import com.arashsajjadi.vocabsprig.sync.backup.BackupPreview
import com.arashsajjadi.vocabsprig.sync.format.TransferKind
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.common.SwitchRow
import com.arashsajjadi.vocabsprig.ui.common.ValueRow

/** Anything more than this between the clocks is worth pointing out before importing. */
private const val CLOCK_WARNING_MS = 10 * 60_000L

/**
 * Imports a progress or backup file from the system picker or another app's share. [onDone] runs after
 * something was imported, [onClose] when the learner leaves without changes.
 */
@Composable
fun ImportScreen(graph: AppGraph, onDone: () -> Unit, onClose: () -> Unit) {
    val model: ImportViewModel = viewModel { ImportViewModel(graph) }
    val step by model.step.collectAsStateWithLifecycle()
    val incoming by graph.sync.incoming.pending.collectAsStateWithLifecycle()
    // Any type: providers often label these files "octet-stream" or rename them; the contents decide.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(model::open)
    }
    // A file that arrives while another is being read waits its turn.
    LaunchedEffect(incoming, step) {
        if (incoming != null && step !is ImportStep.Working) graph.sync.incoming.take()?.let(model::open)
    }
    // Once data has changed, going back continues from it rather than returning to the screen before.
    BackHandler(enabled = step is ImportStep.Imported || step is ImportStep.Restored) { onDone() }

    ScreenColumn {
        when (val current = step) {
            ImportStep.Choose -> {
                Secondary("Choose a progress file (.lexsync) or a backup (.lexbackup). Nothing changes until you confirm.")
                PrimaryButton("Choose a file", { picker.launch(arrayOf("*/*")) })
            }
            ImportStep.Working -> {
                Text("Working on the file…")
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            is ImportStep.NeedsKey -> AskForKey(current, model::unlock, model::startOver)
            is ImportStep.ReviewSync -> ReviewSync(current.preview, model::importSync, model::startOver)
            is ImportStep.ReviewBackup -> ReviewBackup(current.preview, model::restore, model::startOver)
            is ImportStep.Imported -> Imported(graph, current.result, model, onDone)
            is ImportStep.Restored -> {
                Panel {
                    Text("Restored ${ReportText.count(current.result.words, "word")} and ${ReportText.count(current.result.events, "record")}.")
                    Secondary("This device now writes as a new device. Pair your other devices again before syncing nearby.")
                    if (current.result.askAboutReminders) {
                        Secondary("Reminders were on in the backup. Turn them on in Settings if you want them here.")
                    }
                }
                PrimaryButton("Continue", onDone)
                SecondaryButton("Undo this restore", model::undoRestore)
            }
            ImportStep.Undone -> {
                Panel { Text("The restore was undone. Your data is as it was before, with what you did since.") }
                PrimaryButton("Done", onClose)
            }
            is ImportStep.Failed -> {
                Panel { Text(current.message) }
                PrimaryButton("Choose another file", model::startOver)
                SecondaryButton("Close", onClose)
            }
        }
    }
}

@Composable
private fun AskForKey(step: ImportStep.NeedsKey, onUnlock: (String) -> Unit, onCancel: () -> Unit) {
    var typed by rememberSaveable { mutableStateOf("") }
    Text("This file needs the recovery key of the device that made it.")
    Secondary("On that device, open Sync & backup, then Show recovery key. Without the key the file can't be opened.")
    OutlinedTextField(
        value = typed,
        onValueChange = { typed = it.take(60) },
        label = { Text("Recovery key") },
        isError = step.message != null,
        supportingText = step.message?.let { { Text(it) } },
        modifier = Modifier.fillMaxWidth(),
    )
    PrimaryButton("Open the file", { onUnlock(typed) }, enabled = typed.isNotBlank())
    SecondaryButton("Cancel", onCancel)
}

@Composable
private fun ReviewSync(preview: ImportPreview, onImport: (combine: Boolean) -> Unit, onCancel: () -> Unit) {
    var combine by remember { mutableStateOf(false) }
    Panel {
        Text("Progress from ${preview.alias}")
        ValueRow("Made", dateTime(preview.createdAt))
        ValueRow("Records", preview.events.toString())
        ValueRow("New here", preview.newEvents.toString())
        ValueRow("New words", preview.newWords.toString())
        if (preview.conversations > 0) ValueRow("Words with practice sentences", preview.conversations.toString())
    }
    if (preview.ownFile) Secondary("This device made this file.")
    if (preview.newEvents == 0 && preview.relation != Relation.SEPARATE) {
        Secondary("Everything in it is already here.")
    }
    if (preview.conflicts > 0) {
        Secondary(ReportText.count(preview.conflicts, "record disagrees", "records disagree") + " with what's here and will be set aside, not applied.")
    }
    if (preview.clockAheadMs > CLOCK_WARNING_MS) {
        Secondary("The sending device's clock looks ahead of this one. Check the date and time on both.")
    }
    if (preview.missingPackages.isNotEmpty()) {
        Secondary("Word packs on that device that aren't here: " + preview.missingPackages.joinToString { it.title })
    }
    if (preview.unknownWords > 0) {
        Secondary(ReportText.count(preview.unknownWords, "word") + " can't be shown yet; the history is kept.")
    }
    if (preview.fromRemovedDevice) Secondary("You removed this device. Importing its file doesn't trust it again.")
    if (preview.relation == Relation.SEPARATE) {
        Panel {
            Text("These two histories were started separately.")
            Secondary(
                "Here: ${ReportText.count(preview.localWords, "word")}, ${ReportText.count(preview.localEvents, "record")}. In the file: " +
                    "${ReportText.count(preview.words, "word")}, ${ReportText.count(preview.events, "record")}. Combining keeps both.",
            )
            SwitchRow("Both are mine; combine them", combine, { combine = it })
        }
    }
    PrimaryButton(
        if (preview.relation == Relation.SEPARATE) "Combine" else "Import",
        { onImport(combine) },
        enabled = preview.relation != Relation.SEPARATE || combine,
    )
    SecondaryButton("Cancel", onCancel)
}

@Composable
private fun Imported(graph: AppGraph, result: ImportResult, model: ImportViewModel, onDone: () -> Unit) {
    var sendBack by rememberSaveable { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    Panel {
        Text(
            if (result.added == 0) {
                "Nothing new: it was already here."
            } else {
                "Imported ${ReportText.count(result.added, "new record")} from ${result.alias}."
            },
        )
        if (result.newWords > 0) Secondary(ReportText.count(result.newWords, "new word") + " added.")
        if (result.joined) Secondary("Reminders stay on ${result.alias}. You can turn them on here in Settings.")
        if (result.conflicts > 0) Secondary(ReportText.count(result.conflicts, "record") + " set aside for review.")
        if (result.goalChoices > 1) Secondary("Your devices had different goals. Choose one under Sync & backup.")
        if (result.peerId != null) {
            Secondary("That was one way. To give ${result.alias} your progress too, send updates back.")
        }
    }
    message?.let { Secondary(it) }
    result.peerId?.let { peerId ->
        SecondaryButton("Share updates back", { sendBack = !sendBack })
        if (sendBack) {
            ExportControls(
                graph, TransferKind.SYNC, suggestedTitle = "VocabSprig updates", shareLabel = "Share updates",
                write = { output ->
                    val key = graph.sync.keys.replyKey(model.fileKey)
                    graph.sync.engine.export(output, key, ExportOptions(peerId, result.senderHolds))
                },
                onMessage = { message = it },
            )
        }
    }
    PrimaryButton("Done", onDone)
}

@Composable
private fun ReviewBackup(preview: BackupPreview, onRestore: (keepDeletions: Boolean) -> Unit, onCancel: () -> Unit) {
    var keepDeletions by remember { mutableStateOf(true) }
    var confirming by remember { mutableStateOf(false) }
    Panel {
        Text("Backup from ${preview.alias}")
        ValueRow("Made", dateTime(preview.createdAt))
        ValueRow("Words", preview.words.toString())
        ValueRow("Records", preview.events.toString())
        preview.lastEventAt?.let { ValueRow("Latest study", dateTime(it)) }
        ValueRow("Words with practice sentences", preview.conversations?.toString() ?: "Not included")
    }
    if (preview.localEvents > 0) Secondary("Restoring replaces this device's learning data with the backup.")
    if (preview.differentHistory) Secondary("This backup is from a different history than the one on this device.")
    if (preview.onlyHere > 0) {
        Secondary(
            ReportText.count(preview.onlyHere, "record made on this device isn't", "records made on this device aren't") +
                " in the backup and will be removed " +
                "here. Share your progress first to keep it on another device.",
        )
    }
    if (preview.removedPackages.isNotEmpty()) {
        Secondary(
            "Restoring removes these word packs, which aren't in the backup: " + preview.removedPackages.joinToString(),
        )
    }
    if (preview.unknownWords > 0) {
        Secondary(ReportText.count(preview.unknownWords, "word needs", "words need") + " a word pack or app version this device doesn't have.")
    }
    if (preview.deletedSince > 0) {
        SwitchRow(
            "Keep later deletions", keepDeletions, { keepDeletions = it },
            detail = ReportText.count(preview.deletedSince, "item deleted after this backup stays", "items deleted after this backup stay") +
                " deleted",
        )
    }
    PrimaryButton("Restore", { confirming = true })
    SecondaryButton("Cancel", onCancel)
    if (confirming) {
        ConfirmDialog(
            title = "Restore this backup?",
            message = "A safety copy of what's here is kept for a week, so you can undo it.",
            confirm = "Restore",
            onConfirm = { confirming = false; onRestore(keepDeletions) },
            onDismiss = { confirming = false },
        )
    }
}
