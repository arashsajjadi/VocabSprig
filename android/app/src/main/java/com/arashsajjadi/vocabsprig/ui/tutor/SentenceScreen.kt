package com.arashsajjadi.vocabsprig.ui.tutor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.tutor.InputGuard
import com.arashsajjadi.vocabsprig.tutor.SavedMessage
import com.arashsajjadi.vocabsprig.ui.common.AppDialog
import com.arashsajjadi.vocabsprig.ui.common.ChoiceRow
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.common.SwitchRow
import com.arashsajjadi.vocabsprig.ui.common.rememberStudyTime
import com.arashsajjadi.vocabsprig.ui.common.studying
import com.arashsajjadi.vocabsprig.ui.theme.Spacing

private val FLAG_CATEGORIES = listOf("Wrong or misleading", "Offensive or unsafe", "Not helpful", "Something else")

/** U15: one sentence with a word, checked on this phone. */
@Composable
fun SentenceScreen(graph: AppGraph, senseId: String?, onSetUp: () -> Unit, onToday: () -> Unit) {
    val model: SentenceViewModel = viewModel(key = senseId ?: "practice") { SentenceViewModel(graph, senseId) }
    val ui by model.ui.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        model.refreshModel()
        onPauseOrDispose {}
    }
    var flagging by rememberSaveable { mutableStateOf<String?>(null) }
    var flagged by rememberSaveable { mutableStateOf("") }
    fun flag(id: String, text: String) {
        flagging = id
        flagged = text
    }
    val studyTime = rememberStudyTime(graph)
    when {
        ui.loading -> LoadingState("Getting a word ready")
        ui.nothingReady -> ScreenColumn {
            Text("Nothing to practise yet", style = MaterialTheme.typography.titleMedium)
            Secondary("No word is available to write about.")
            PrimaryButton("Go to Today", onToday)
            LinkButton(if (ui.model == ModelState.MISSING) "Set up the AI sentence checker" else "Manage the AI sentence checker", onSetUp)
        }
        else -> ScreenColumn(Modifier.studying(studyTime)) {
            ui.word?.let { word ->
                Text(word.lemma, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                word.meaning?.let { Secondary(it) }
                val task = ui.task
                if (task == null) {
                    Text(Feedback.objective(word), style = MaterialTheme.typography.bodyLarge)
                } else {
                    Panel { Text(task) }
                }
            }
            // Set up, change or manage is always reachable from the task itself.
            if (ui.model == ModelState.READY) {
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    ui.checker?.let { Secondary("AI sentence checker: $it") }
                    LinkButton("Change model", onSetUp)
                }
            }
            var draft by rememberSaveable(ui.word?.senseId, ui.prefill) { mutableStateOf(ui.prefill) }
            val focus = LocalFocusManager.current
            val check = {
                focus.clearFocus()
                model.check(draft)
            }
            OutlinedTextField(
                value = draft,
                onValueChange = {
                    draft = it.take(InputGuard.MAX_CHECK_CHARS)
                    studyTime.touch()
                },
                label = { Text("Your sentence") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (!ui.busy && draft.isNotBlank()) check() }),
            )
            if (ui.busy) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Secondary("Checking your sentence…", Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
                    LinkButton("Stop", model::stop)
                }
            } else {
                val label = when {
                    ui.model != ModelState.READY -> "Compare with an example"
                    ui.checked == null -> "Check"
                    else -> "Check again"
                }
                PrimaryButton(label, check, enabled = draft.isNotBlank())
            }
            ui.notice?.let { notice ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Secondary(notice, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
                    LinkButton("Dismiss", model::dismissNotice)
                }
            }
            ui.checked?.let { Result(it, onFlag = ::flag) }
            when (ui.model) {
                ModelState.MISSING -> Panel {
                    Text("Optional: have sentences checked", style = MaterialTheme.typography.titleMedium)
                    Secondary("Lessons work fully without it. With an optional download, this phone can check your sentences.")
                    SecondaryButton("Set up the AI sentence checker", onSetUp)
                }
                ModelState.DOWNLOADING -> Panel {
                    Text("The checker isn't ready yet", style = MaterialTheme.typography.titleMedium)
                    ui.checker?.let { Secondary("AI sentence checker: $it") }
                    SecondaryButton("Manage the checker", onSetUp)
                }
                ModelState.STOPPED -> Panel {
                    Text("The checker is off", style = MaterialTheme.typography.titleMedium)
                    Secondary("The app closed while loading it on this phone. Test it again, or choose another option.")
                    SecondaryButton("Manage the checker", onSetUp)
                }
                ModelState.TOO_LARGE -> Panel {
                    Text("The checker is off", style = MaterialTheme.typography.titleMedium)
                    Secondary("This phone doesn't have enough memory for the installed model. Lessons work fully without it.")
                    SecondaryButton("Change model", onSetUp)
                }
                ModelState.UNTESTED -> Panel {
                    Text("Test the checker first", style = MaterialTheme.typography.titleMedium)
                    Secondary("This model is used only after it passes a short test on this phone.")
                    SecondaryButton("Manage the checker", onSetUp)
                }
                ModelState.UNSUPPORTED -> {
                    Secondary("This phone can't run the AI sentence checker. Lessons work fully without it.")
                    LinkButton("Manage the checker", onSetUp)
                }
                ModelState.READY, ModelState.CHECKING -> Unit
            }
            if (senseId == null) LinkButton("Another word", model::next)
            Earlier(ui.earlier, onDelete = model::forget)
            SwitchRow(
                "Keep checked sentences", ui.history, model::keepHistory,
                detail = "When off, new ones are forgotten when you leave. " +
                    "Delete saved ones under Settings, About, Delete data.",
            )
        }
    }

    flagging?.let { id ->
        FlagDialog(
            flagged,
            onDismiss = { flagging = null },
            onFlag = { category ->
                model.flag(id, category)
                flagging = null
            },
        )
    }
}

@Composable
private fun Result(checked: CheckedSentence, onFlag: (String, String) -> Unit) {
    Panel {
        if (checked.hidden) {
            Secondary("Hidden. The report stays on this phone; nothing was sent.")
            return@Panel
        }
        Text(checked.feedback, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        if (!checked.judged) return@Panel
        Secondary("Judged by a model on this phone, which can be wrong. It never changes your review dates.")
        LinkButton("Hide this answer", { onFlag(checked.id, checked.feedback) })
    }
}

@Composable
private fun Earlier(messages: List<SavedMessage>, onDelete: () -> Unit) {
    if (messages.isEmpty()) return
    var open by rememberSaveable { mutableStateOf(false) }
    var confirming by rememberSaveable { mutableStateOf(false) }
    val sentences = messages.count { it.fromLearner }
    LinkButton(if (open) "Hide earlier sentences" else "Earlier sentences ($sentences)", { open = !open })
    if (open) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            messages.forEach { message ->
                if (message.fromLearner) {
                    Text(message.text, style = MaterialTheme.typography.titleSmall)
                } else {
                    Secondary(message.text)
                }
            }
            LinkButton("Delete these", { confirming = true })
        }
    }
    if (confirming) {
        AppDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Delete these sentences?") },
            text = { Text("They are removed from this phone, and from your other devices at their next exchange.") },
            confirmButton = {
                TextButton(onClick = {
                    onDelete()
                    confirming = false
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Keep them") } },
        )
    }
}

@Composable
private fun FlagDialog(text: String, onDismiss: () -> Unit, onFlag: (String) -> Unit) {
    var category by rememberSaveable { mutableStateOf(FLAG_CATEGORIES.first()) }
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text("Hide this answer") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Secondary("\u201C${text.take(160)}${if (text.length > 160) "…" else ""}\u201D")
                FLAG_CATEGORIES.forEach { ChoiceRow(it, category == it, { category = it }) }
                Secondary("The answer is hidden and a record is kept on this phone. Nothing is sent anywhere, except to your own devices when you sync.")
            }
        },
        confirmButton = { TextButton(onClick = { onFlag(category) }) { Text("Hide and record") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
