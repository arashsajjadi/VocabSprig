package com.arashsajjadi.vocabsprig.ui.sources

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.sources.EntryDraft
import com.arashsajjadi.vocabsprig.learning.PersonalEntrySaved
import com.arashsajjadi.vocabsprig.ui.common.AppDialog
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.NoticeState
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SwitchRow
import kotlinx.coroutines.launch

private class Loaded(val entry: PersonalEntrySaved?)

/** Edit a word the learner added. It is only tested after they confirm that its meaning is right. */
@Composable
fun EntryScreen(graph: AppGraph, entryId: String, onDone: () -> Unit) {
    val data by produceState<Loaded?>(null, entryId) { value = Loaded(graph.sources.entry(entryId)) }
    val loaded = data ?: return LoadingState()
    val entry = loaded.entry
        ?: return NoticeState("Entry not found", "It may have been deleted.", "Back", onDone)

    var lemma by rememberSaveable { mutableStateOf(entry.lemma) }
    var pos by rememberSaveable { mutableStateOf(entry.pos.orEmpty()) }
    var gloss by rememberSaveable { mutableStateOf(entry.gloss.orEmpty()) }
    var example by rememberSaveable { mutableStateOf(entry.example.orEmpty()) }
    var check by rememberSaveable { mutableStateOf(entry.checkExample.orEmpty()) }
    var reviewed by rememberSaveable { mutableStateOf(entry.reviewed) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    val edited = lemma != entry.lemma || pos != entry.pos.orEmpty() || gloss != entry.gloss.orEmpty() ||
        example != entry.example.orEmpty() || check != entry.checkExample.orEmpty() || reviewed != entry.reviewed
    BackHandler(enabled = edited) { confirmLeave = true }

    ScreenColumn {
        entry.source?.let { Secondary("From: $it") }
        OutlinedTextField(lemma, { lemma = it }, label = { Text("Word or phrase") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(pos, { pos = it }, label = { Text("Part of speech (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(gloss, { gloss = it }, label = { Text("Meaning") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(example, { example = it }, label = { Text("Example sentence (optional)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(check, { check = it }, label = { Text("A second sentence (optional)") }, modifier = Modifier.fillMaxWidth())
        Secondary(
            "The second sentence is never used for practice. It is kept for a later memory check, " +
                "which is needed before the word can count as retained.",
        )
        SwitchRow(
            "I checked this meaning", reviewed, { reviewed = it },
            detail = "Only checked entries appear in lessons.", enabled = gloss.isNotBlank(),
        )
        error?.let { Text(it) }
        PrimaryButton("Save", onClick = {
            scope.launch {
                val draft = EntryDraft(
                    lemma, pos, gloss, example, check,
                    reviewed = reviewed && gloss.isNotBlank(),
                )
                try {
                    graph.sources.saveEntry(entryId, draft)
                    onDone()
                } catch (e: IllegalArgumentException) {
                    error = e.message
                }
            }
        })
        LinkButton("Delete this entry", onClick = { confirmDelete = true })
    }

    if (confirmLeave) {
        AppDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Discard your changes?") },
            text = { Text("This entry has not been saved.") },
            confirmButton = { TextButton(onClick = { confirmLeave = false; onDone() }) { Text("Discard") } },
            dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Keep editing") } },
        )
    }
    if (confirmDelete) {
        AppDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete “${entry.lemma}”?") },
            text = { Text("It leaves all your lists. Your past answers stay in your history.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        graph.sources.deleteEntry(entryId)
                        onDone()
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Keep") } },
        )
    }
}
