package com.arashsajjadi.vocabsprig.ui.tutor

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.ui.common.ChoiceRow
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SwitchRow
import com.arashsajjadi.vocabsprig.ui.common.screenMargin
import com.arashsajjadi.vocabsprig.ui.theme.Spacing

private val FLAG_CATEGORIES = listOf("Wrong or misleading", "Offensive or unsafe", "Not helpful", "Something else")

/** U15: a short, purposeful thread about a word, or about English in general. */
@Composable
fun TutorScreen(graph: AppGraph, senseId: String?, onSetUp: () -> Unit) {
    val model: TutorViewModel = viewModel(key = senseId ?: "general") { TutorViewModel(graph, senseId) }
    val ui by model.ui.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        model.refreshModel()
        onPauseOrDispose {}
    }
    var draft by rememberSaveable { mutableStateOf("") }
    var flagging by rememberSaveable { mutableStateOf<String?>(null) }
    var options by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        val list = rememberLazyListState()
        LaunchedEffect(ui.messages.size, ui.messages.lastOrNull()?.text?.length) {
            if (ui.messages.isNotEmpty()) list.scrollToItem(ui.messages.size, scrollOffset = Int.MAX_VALUE)
        }
        LazyColumn(
            state = list,
            modifier = Modifier.weight(1f).widthIn(max = 720.dp).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = screenMargin(), vertical = Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            item(key = "header") {
                Header(ui, onSetUp = onSetUp, onOptions = { options = true })
            }
            items(ui.messages, key = { it.id }) { message ->
                Bubble(message, latest = message.id == ui.messages.last().id, onFlag = { flagging = message.id })
            }
        }
        Composer(
            ui, draft,
            onDraft = { draft = it },
            onSend = {
                if (draft.isNotBlank()) {
                    model.send(draft)
                    draft = ""
                }
            },
            onStop = model::stop,
            onQuick = model::quick,
            onRetry = model::retry,
            onDismiss = model::dismissNotice,
        )
    }

    flagging?.let { id ->
        val message = ui.messages.firstOrNull { it.id == id }
        if (message == null) {
            flagging = null
        } else {
            FlagDialog(
                message.text,
                onDismiss = { flagging = null },
                onFlag = { category ->
                    model.flag(id, category)
                    flagging = null
                },
            )
        }
    }
    if (options) {
        ThreadOptions(
            ui,
            onHistory = model::setHistory,
            onDelete = {
                model.deleteThread()
                options = false
            },
            onDismiss = { options = false },
        )
    }
}

@Composable
private fun Header(ui: TutorUi, onSetUp: () -> Unit, onOptions: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        ui.word?.let { word ->
            Text(word.lemma, style = MaterialTheme.typography.titleLarge)
            word.meaning?.let { Secondary(it) }
        }
        when (ui.model) {
            ModelState.MISSING -> Panel {
                Text("No tutor model yet", style = MaterialTheme.typography.titleMedium)
                Secondary("Lessons work fully without it. Add a model file to ask questions here.")
                PrimaryButton("Set up the tutor", onSetUp)
            }
            ModelState.UNSUPPORTED -> Panel {
                Secondary("This phone can't run the tutor model, which needs a 64-bit processor. Lessons work fully without it.")
            }
            ModelState.READY -> Secondary(
                "Answers come from a model on this phone and can be wrong. They never change your progress.",
            )
            ModelState.CHECKING -> Secondary("Checking the tutor…")
        }
        LinkButton("Thread options", onOptions)
    }
}

@Composable
private fun Bubble(message: ChatMessage, latest: Boolean, onFlag: () -> Unit) {
    val colors = CardDefaults.cardColors(
        containerColor = if (message.fromLearner) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        contentColor = if (message.fromLearner) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        },
    )
    Box(Modifier.fillMaxWidth(), contentAlignment = if (message.fromLearner) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(Modifier.widthIn(max = 560.dp)) {
            Card(colors = colors) {
                val speaker = if (message.fromLearner) "You" else "Tutor"
                Text(
                    message.text.ifEmpty { "…" },
                    Modifier
                        .padding(horizontal = Spacing.md, vertical = Spacing.sm)
                        .semantics {
                            contentDescription = "$speaker: ${message.text.ifEmpty { "answering" }}"
                            // Only a finished answer is announced, not every streamed piece.
                            if (latest && !message.fromLearner && !message.pending) liveRegion = LiveRegionMode.Polite
                        },
                )
            }
            if (message.flaggable && !message.pending) {
                TextButton(onClick = onFlag) { Text("Flag response") }
            }
        }
    }
}

@Composable
private fun Composer(
    ui: TutorUi,
    draft: String,
    onDraft: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onQuick: (QuickAction) -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = screenMargin(), vertical = Spacing.xs)) {
        ui.notice?.let { notice ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Secondary(notice, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
                if (ui.canRetry) LinkButton("Try again", onRetry) else LinkButton("Dismiss", onDismiss)
            }
        }
        val actions = actionsFor(ui)
        if (actions.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                actions.forEach { action ->
                    SuggestionChip(onClick = { onQuick(action) }, label = { Text(action.label) }, enabled = !ui.busy)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            OutlinedTextField(
                value = draft,
                onValueChange = onDraft,
                modifier = Modifier.weight(1f),
                placeholder = { Text(if (ui.awaitingAnswer) "Your sentence" else "Ask about English") },
                maxLines = 3,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { if (!ui.busy) onSend() }),
            )
            if (ui.busy) {
                TextButton(onClick = onStop, modifier = Modifier.heightIn(min = 48.dp)) { Text("Stop") }
            } else {
                TextButton(onClick = onSend, enabled = draft.isNotBlank(), modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Send")
                }
            }
        }
    }
}

private fun actionsFor(ui: TutorUi): List<QuickAction> = when {
    ui.model != ModelState.READY -> emptyList()
    ui.messages.isEmpty() -> if (ui.word != null) listOf(QuickAction.EXPLAIN, QuickAction.TEST) else listOf(QuickAction.TEST)
    else -> listOfNotNull(
        QuickAction.SIMPLER,
        QuickAction.EXAMPLE.takeIf { ui.word != null },
        QuickAction.TEST,
        QuickAction.WHY,
    )
}

@Composable
private fun FlagDialog(text: String, onDismiss: () -> Unit, onFlag: (String) -> Unit) {
    var category by rememberSaveable { mutableStateOf(FLAG_CATEGORIES.first()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Flag this response") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Secondary("\u201C${text.take(160)}${if (text.length > 160) "…" else ""}\u201D")
                FLAG_CATEGORIES.forEach { ChoiceRow(it, category == it, { category = it }) }
                Secondary("The answer is hidden and a record is kept on this phone. Nothing is sent to anyone.")
            }
        },
        confirmButton = { TextButton(onClick = { onFlag(category) }) { Text("Hide and record") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ThreadOptions(ui: TutorUi, onHistory: (Boolean) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var confirming by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (confirming) "Delete this thread?" else "Thread options") },
        text = {
            if (confirming) {
                Text("Its messages are removed from this phone, and from your other devices at their next exchange.")
            } else {
                Column {
                    SwitchRow(
                        "Keep threads on this phone", ui.history, onHistory,
                        detail = "Off: new messages are forgotten when you leave.",
                    )
                    TextButton(onClick = { confirming = true }, enabled = ui.messages.isNotEmpty()) { Text("Delete this thread") }
                }
            }
        },
        confirmButton = {
            if (confirming) {
                TextButton(onClick = onDelete) { Text("Delete") }
            } else {
                TextButton(onClick = onDismiss) { Text("Done") }
            }
        },
        dismissButton = {
            if (confirming) TextButton(onClick = { confirming = false }) { Text("Keep it") }
        },
    )
}
