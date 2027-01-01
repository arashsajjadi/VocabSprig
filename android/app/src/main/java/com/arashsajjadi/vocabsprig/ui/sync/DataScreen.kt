package com.arashsajjadi.vocabsprig.ui.sync

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.reports.ReportText
import com.arashsajjadi.vocabsprig.sync.erase.OwnWord
import com.arashsajjadi.vocabsprig.sync.erase.WordList
import com.arashsajjadi.vocabsprig.sync.format.TransferKind
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.NavRow
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.common.SwitchRow
import com.arashsajjadi.vocabsprig.ui.common.loadOnResume
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class DataContents(
    val lists: List<WordList>,
    val words: List<OwnWord>,
    val chats: List<String>,
    val safetyCopyAt: Long?,
)

/** A deletion waiting for the learner to confirm. */
private class Deletion(val title: String, val message: String, val run: suspend () -> Unit)

/** Back up, restore and delete. Every destructive step is confirmed first. */
@Composable
fun DataScreen(graph: AppGraph, onImport: () -> Unit) {
    var version by remember { mutableIntStateOf(0) }
    val loaded by loadOnResume(version) {
        DataContents(
            graph.sync.data.wordLists(), graph.sync.data.ownWords(),
            graph.sync.data.conversations().map { it.id }, graph.sync.backups.safetyCopyAt(),
        )
    }
    val scope = rememberCoroutineScope()
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    var keyCode by remember { mutableStateOf<String?>(null) }
    var includeChats by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Deletion?>(null) }
    var undoing by remember { mutableStateOf(false) }
    var erasing by remember { mutableStateOf(false) }
    val contents = loaded ?: return LoadingState()

    fun act(action: suspend () -> Unit) {
        scope.launch {
            attempt({ message = it }, action)
            version++
        }
    }

    ScreenColumn {
        message?.let { Panel { Text(it) } }

        SectionTitle("Back up")
        Secondary("Your learning history, your own words and your portable settings, encrypted with your recovery key.")
        SecondaryButton("Show recovery key", {
            act { keyCode = withContext(Dispatchers.IO) { graph.sync.keys.primaryOrCreate().code() } }
        })
        SwitchRow("Include checked sentences", includeChats, { includeChats = it })
        ExportControls(
            graph, TransferKind.BACKUP, suggestedTitle = "VocabSprig backup ${LocalDate.now()}",
            shareLabel = "Share backup",
            write = { output -> graph.sync.backups.create(output, graph.sync.keys.primaryOrCreate(), includeChats) },
            onMessage = { message = it },
        )

        SectionTitle("Restore")
        NavRow("Restore from a backup", onImport, "You'll see what changes before anything is replaced")
        contents.safetyCopyAt?.let {
            NavRow("Undo the last restore", { undoing = true }, "Safety copy from ${dateTime(it)}")
        }

        SectionTitle("Delete")
        Secondary("Deleting here also deletes on your other devices at their next exchange.")
        if (contents.safetyCopyAt != null) {
            Secondary("Deleting also removes the copy kept to undo your last restore.")
        }
        if (contents.chats.isNotEmpty()) {
            NavRow("Delete checked sentences", {
                deleting = Deletion("Delete all checked sentences?", "This can't be undone.") {
                    graph.sync.data.deleteConversations(contents.chats)
                }
            }, ReportText.count(contents.chats.size, "conversation"))
        }
        contents.lists.forEach { list ->
            NavRow("Delete list: ${list.title}", {
                deleting = Deletion("Delete ${list.title}?", "The words you studied keep their history.") {
                    graph.sync.data.deleteWordList(list.id)
                }
            }, ReportText.count(list.words, "word"))
        }
        contents.words.forEach { word ->
            NavRow("Delete your word: ${word.lemma}", {
                deleting = Deletion("Delete ${word.lemma}?", "Its meaning and examples are removed for good.") {
                    graph.sync.data.deleteOwnWords(listOf(word.id))
                }
            })
        }
        if (contents.chats.isEmpty() && contents.lists.isEmpty() && contents.words.isEmpty()) {
            Secondary("No lists, own words or checked sentences yet.")
        }

        SectionTitle("Erase")
        SecondaryButton("Erase all data", { erasing = true })
    }

    keyCode?.let { RecoveryKeyDialog(it) { keyCode = null } }
    deleting?.let { deletion ->
        ConfirmDialog(
            deletion.title, deletion.message, confirm = "Delete",
            onConfirm = { deleting = null; act(deletion.run) },
            onDismiss = { deleting = null },
        )
    }
    if (undoing) {
        ConfirmDialog(
            "Undo the last restore?",
            "Your data and settings from before the restore come back. What you studied, chatted about or " +
                "deleted since the restore is kept.",
            confirm = "Undo restore",
            onConfirm = {
                undoing = false
                act {
                    graph.sync.backups.undoRestore()
                    message = "The restore was undone."
                }
            },
            onDismiss = { undoing = false },
        )
    }
    if (erasing) {
        EraseDialog(onDismiss = { erasing = false }) {
            erasing = false
            act {
                if (!graph.sync.data.eraseEverything()) {
                    message = "Your learning data is erased. To remove installed packs and models too, clear the " +
                        "app's storage in Android's settings."
                }
            }
        }
    }
}

@Composable
private fun EraseDialog(onDismiss: () -> Unit, onErase: () -> Unit) {
    var understood by remember { mutableStateOf(false) }
    ConfirmDialog(
        title = "Erase all data?",
        message = "Deletes your history, lists, own words, conversations, settings, keys, installed word packs and " +
            "models from this device, then closes the app. Files you shared and your other devices keep their " +
            "copies. Without your recovery key, old backups can't be opened.",
        confirm = "Erase",
        onConfirm = onErase,
        onDismiss = onDismiss,
        confirmEnabled = understood,
    ) {
        Row(
            Modifier.toggleable(understood, onValueChange = { understood = it }, role = Role.Checkbox),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = understood, onCheckedChange = null)
            Text("I understand this can't be undone")
        }
    }
}
