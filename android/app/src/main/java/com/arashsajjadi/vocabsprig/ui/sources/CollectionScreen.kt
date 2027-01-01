package com.arashsajjadi.vocabsprig.ui.sources

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.content.Sense
import com.arashsajjadi.vocabsprig.data.learner.DeferredRowEntity
import com.arashsajjadi.vocabsprig.data.sources.Candidate
import com.arashsajjadi.vocabsprig.data.sources.Choice
import com.arashsajjadi.vocabsprig.data.sources.SourceCollection
import com.arashsajjadi.vocabsprig.data.sources.SourceIds
import com.arashsajjadi.vocabsprig.data.sources.Terms
import com.arashsajjadi.vocabsprig.data.sources.WordLists
import com.arashsajjadi.vocabsprig.ui.common.AppDialog
import com.arashsajjadi.vocabsprig.ui.common.ChoiceRow
import com.arashsajjadi.vocabsprig.ui.common.Heading
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.NoticeState
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.common.loadOnResume
import com.arashsajjadi.vocabsprig.ui.common.screenMargin
import com.arashsajjadi.vocabsprig.ui.theme.Spacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class CollectionData(
    val collection: SourceCollection?,
    val words: List<Sense>,
    val deferred: List<DeferredRowEntity>,
)

/** One list: its words, rows still to decide, its order and how to change it. */
@Composable
fun CollectionScreen(
    graph: AppGraph,
    collectionId: String,
    onOpenWord: (String) -> Unit,
    onEditEntry: (String) -> Unit,
    onStartLesson: (String) -> Unit,
    onRemoved: () -> Unit,
) {
    var version by remember { mutableIntStateOf(0) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    var deciding by remember { mutableStateOf<DeferredRowEntity?>(null) }
    val scope = rememberCoroutineScope()
    val data by loadOnResume(collectionId, version) {
        CollectionData(
            graph.sources.collections().firstOrNull { it.id == collectionId },
            graph.sources.words(collectionId),
            graph.sources.deferred(collectionId),
        )
    }
    val loaded = data ?: return LoadingState()
    val list = loaded.collection
        ?: return NoticeState("List not found", "It may have been removed.", "Back", onRemoved)
    val ownList = list.packageId == null
    val ready = loaded.words.count { it.practisable }

    fun change(block: suspend () -> Unit) {
        scope.launch {
            block()
            version++
        }
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = screenMargin(), vertical = Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Heading(list.title)
                Secondary(
                    when {
                        loaded.words.isEmpty() -> "No words yet."
                        ready == loaded.words.size -> counted(ready, "word")
                        else -> "${counted(loaded.words.size, "word")}, $ready ready for lessons"
                    },
                )
                PrimaryButton("Start lesson", onClick = { onStartLesson(collectionId) }, enabled = ready > 0)
                if (ready == 0 && loaded.words.isNotEmpty()) {
                    Secondary("Add a meaning and mark an entry as checked before it can be tested.")
                }
                ChoiceRow(
                    "Original order", list.originalOrder, { change { graph.sources.setOrder(collectionId, true) } },
                    detail = "Lessons follow the order of the list.",
                )
                ChoiceRow(
                    "Adaptive order", !list.originalOrder, { change { graph.sources.setOrder(collectionId, false) } },
                    detail = "Lessons choose what suits your goal and level first.",
                )
                if (ownList) SecondaryButton("Add a word", onClick = { adding = true })
            }
        }
        if (loaded.deferred.isNotEmpty()) {
            item { SectionTitle("To decide (${loaded.deferred.size})") }
            items(loaded.deferred, key = { "row${it.line}" }) { row ->
                Panel {
                    Text(listOfNotNull(row.term, row.pos?.let { "($it)" }).joinToString(" "))
                    row.hint?.let { Secondary("Your note: $it") }
                    LinkButton("Choose a meaning", onClick = { deciding = row })
                }
            }
        }
        items(loaded.words, key = { it.id }) { sense ->
            WordRow(
                sense,
                onOpen = { onOpenWord(sense.id) },
                onEdit = if (sense.id.startsWith(SourceIds.LOCAL_PREFIX)) ({ onEditEntry(sense.id) }) else null,
                onRemove = if (ownList) ({ change { graph.sources.removeWord(collectionId, sense.id) } }) else null,
            )
        }
        item {
            if (ownList) {
                LinkButton("Remove this list", onClick = { confirmRemove = true })
            } else {
                Secondary("This list belongs to an installed package. Remove the package from My sources.")
            }
        }
    }

    if (adding) {
        AddWordDialog(graph, onDismiss = { adding = false }, onSense = { senseId ->
            change { graph.sources.addSense(collectionId, senseId) }
            adding = false
        }, onOwn = { term ->
            adding = false
            scope.launch {
                val entryId = graph.sources.addEntry(collectionId, term, null, null)
                version++
                onEditEntry(entryId)
            }
        })
    }

    deciding?.let { row ->
        DecideDialog(graph, row, onDismiss = { deciding = null }) { choice ->
            deciding = null
            change { graph.sources.resolve(row, choice) }
        }
    }

    if (confirmRemove) {
        var deleteOwn by rememberSaveable { mutableStateOf(false) }
        AppDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove “${list.title}”?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Text("Your study history is kept.")
                    Row(
                        Modifier.fillMaxWidth().toggleable(deleteOwn, role = Role.Checkbox) { deleteOwn = it }
                            .heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        Checkbox(checked = deleteOwn, onCheckedChange = null)
                        Text("Also delete my own entries that are in no other list")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = false
                    scope.launch {
                        graph.sources.removeCollection(collectionId, deleteOwn)
                        onRemoved()
                    }
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Keep") } },
        )
    }
}

@Composable
private fun WordRow(sense: Sense, onOpen: () -> Unit, onEdit: (() -> Unit)?, onRemove: (() -> Unit)?) {
    Column(Modifier.fillMaxWidth().padding(vertical = Spacing.xxs)) {
        Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen).heightIn(min = 48.dp)) {
            Text(listOfNotNull(sense.lemma, sense.pos?.let { "($it)" }).joinToString(" "), style = MaterialTheme.typography.bodyLarge)
            Text(
                sense.definition ?: "No meaning yet",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (!sense.practisable) Secondary("Not tested in lessons")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            if (onEdit != null) LinkButton("Edit", onClick = onEdit)
            if (onRemove != null) LinkButton("Remove from list", onClick = onRemove)
        }
    }
}

/** Search the library for a meaning, or keep the typed word as an entry of the learner's own. */
@Composable
private fun AddWordDialog(graph: AppGraph, onDismiss: () -> Unit, onSense: (String) -> Unit, onOwn: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    // Null until the search for what is typed has run.
    var results by remember { mutableStateOf<List<Sense>?>(null) }
    LaunchedEffect(query) {
        results = null
        if (query.isNotBlank()) {
            delay(150)
            results = graph.content.search(query).take(MAX_RESULTS)
        }
    }
    // The same rules that a pasted list is held to; a word that breaks one can't be added.
    val problem = query.takeIf { it.isNotBlank() }?.let { WordLists.problem(Terms.clean(it), null) }
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a word") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                OutlinedTextField(query, { query = it.take(200) }, label = { Text("Word or phrase") }, singleLine = true)
                problem?.let { Secondary("This word $it.") }
                if (problem == null && results?.isEmpty() == true) {
                    Secondary("No match in the library. You can add it as your own word.")
                }
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(results.orEmpty(), key = { it.id }) { sense ->
                        Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { onSense(sense.id) }.heightIn(min = 48.dp)) {
                            Text(listOfNotNull(sense.lemma, sense.pos?.let { "($it)" }).joinToString(" "))
                            sense.definition?.let { Secondary(it) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onOwn(query) }, enabled = query.isNotBlank() && problem == null) {
                Text("Add as my own word")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun DecideDialog(graph: AppGraph, row: DeferredRowEntity, onDismiss: () -> Unit, onDecide: (Choice) -> Unit) {
    val candidates by produceState<List<Candidate>?>(null, row) {
        value = graph.content.matches(row.term).map(Candidate::of)
    }
    var chosen by remember { mutableStateOf(emptyList<String>()) }
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(row.term) },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(candidates.orEmpty(), key = { it.senseId }) { candidate ->
                    CandidateRow(candidate, candidate.senseId in chosen) { checked ->
                        chosen = if (checked) chosen + candidate.senseId else chosen - candidate.senseId
                    }
                }
                item {
                    Column {
                        LinkButton("Add as my own entry", onClick = { onDecide(Choice.NewEntry) })
                        LinkButton("Leave out", onClick = { onDecide(Choice.Exclude) })
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onDecide(Choice.Use(chosen)) }, enabled = chosen.isNotEmpty()) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Later") } },
    )
}

private const val MAX_RESULTS = 30
