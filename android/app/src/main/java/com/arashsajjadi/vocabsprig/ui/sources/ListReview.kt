package com.arashsajjadi.vocabsprig.ui.sources

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.arashsajjadi.vocabsprig.data.sources.Candidate
import com.arashsajjadi.vocabsprig.data.sources.Choice
import com.arashsajjadi.vocabsprig.data.sources.PreviewRow
import com.arashsajjadi.vocabsprig.data.sources.RowEdit
import com.arashsajjadi.vocabsprig.data.sources.RowStatus
import com.arashsajjadi.vocabsprig.ui.common.AppDialog
import com.arashsajjadi.vocabsprig.ui.common.ChoiceRow
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.common.ValueRow
import com.arashsajjadi.vocabsprig.ui.common.screenMargin
import com.arashsajjadi.vocabsprig.ui.theme.Spacing

/** The preview of a word list: what each row means, what needs a choice, and nothing added until confirmed. */
@Composable
fun ListReview(review: AddStep.ReviewList, model: AddSourceViewModel) {
    val preview = review.preview
    val counts = preview.counts
    val rows = remember(preview.rows) { preview.rows.groupBy { it.status } }
    var showMatched by rememberSaveable { mutableStateOf(false) }
    var showRepeated by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<PreviewRow?>(null) }
    var changing by remember { mutableStateOf<PreviewRow?>(null) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = screenMargin(), vertical = Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            item {
                Column {
                    SectionTitle(review.name)
                    ValueRow("Matched", counts.matched.toString())
                    ValueRow("Repeated", counts.duplicate.toString())
                    ValueRow("Several meanings", counts.ambiguous.toString())
                    ValueRow("Could not be read", counts.invalid.toString())
                    ValueRow("New", counts.new.toString())
                    ValueRow("Rows in total", counts.total.toString())
                    Secondary("The list will hold ${counted(preview.uniqueSenses, "different meaning")}.")
                    OutlinedTextField(
                        value = review.title,
                        onValueChange = { model.setTitle(it.take(80)) },
                        label = { Text("List name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    ChoiceRow(
                        "Original order", review.originalOrder, { model.setOrder(true) },
                        detail = "Lessons follow the order of your list.",
                    )
                    ChoiceRow(
                        "Adaptive order", !review.originalOrder, { model.setOrder(false) },
                        detail = "Lessons choose the words that suit your goal and level first.",
                    )
                }
            }
            section("Choose a meaning", rows[RowStatus.AMBIGUOUS]) { row ->
                AmbiguousRow(row, preview.choiceFor(row), onEdit = { editing = row }) { model.choose(row.line, it) }
            }
            section("Could not be read", rows[RowStatus.INVALID]) { row ->
                InvalidRow(row) { editing = row }
            }
            section("New to the app", rows[RowStatus.NEW]) { row ->
                NewRow(
                    row, included = preview.choiceFor(row) == Choice.NewEntry,
                    onInclude = { model.choose(row.line, if (it) Choice.NewEntry else Choice.Exclude) },
                    onEdit = { editing = row },
                )
            }
            val matched = rows[RowStatus.MATCHED].orEmpty()
            if (matched.isNotEmpty()) {
                item {
                    LinkButton(
                        if (showMatched) "Hide matched words" else "Show ${counted(matched.size, "matched word")}",
                        onClick = { showMatched = !showMatched },
                    )
                }
                if (showMatched) items(matched, key = { it.line }) { row ->
                    MatchedRow(row, preview.choiceFor(row)) { changing = row }
                }
            }
            val repeated = rows[RowStatus.DUPLICATE].orEmpty()
            if (repeated.isNotEmpty()) {
                item {
                    LinkButton(
                        if (showRepeated) "Hide repeated rows" else "Show ${counted(repeated.size, "repeated row")}",
                        onClick = { showRepeated = !showRepeated },
                    )
                }
                if (showRepeated) items(repeated, key = { it.line }) { row ->
                    Secondary("Line ${row.line}: ${row.term} repeats line ${row.duplicateOf}")
                }
            }
        }
        Column(Modifier.padding(horizontal = screenMargin(), vertical = Spacing.xs)) {
            if (preview.deferred > 0) {
                Secondary("${counted(preview.deferred, "row")} to decide later will be kept with the list.")
            }
            val words = preview.uniqueSenses
            PrimaryButton(
                "Add ${counted(words, "word")}",
                onClick = model::addList,
                enabled = words > 0 || preview.deferred > 0,
            )
            LinkButton("Cancel", onClick = { if (model.reviewChanged()) confirmDiscard = true else model.discard() })
        }
    }

    if (confirmDiscard) {
        AppDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard this list?") },
            text = { Text("Your choices are lost. Nothing has been added to your library.") },
            confirmButton = { TextButton(onClick = { confirmDiscard = false; model.discard() }) { Text("Discard") } },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep reviewing") } },
        )
    }
    editing?.let { row ->
        EditRowDialog(row, onDismiss = { editing = null }) { edit ->
            editing = null
            model.edit(row.line, edit)
        }
    }
    changing?.let { row ->
        AppDialog(
            onDismissRequest = { changing = null },
            title = { Text(row.term) },
            text = {
                Column {
                    val choice = preview.choiceFor(row)
                    ChoiceRow("Use: ${row.candidates.single().gloss ?: row.candidates.single().lemma}", choice is Choice.Use, {
                        model.choose(row.line, Choice.Use(listOf(row.candidates.single().senseId)))
                    })
                    ChoiceRow("Add as my own entry", choice == Choice.NewEntry, { model.choose(row.line, Choice.NewEntry) })
                    ChoiceRow("Leave out", choice == Choice.Exclude, { model.choose(row.line, Choice.Exclude) })
                    LinkButton("Edit this row", onClick = {
                        changing = null
                        editing = row
                    })
                }
            },
            confirmButton = { TextButton(onClick = { changing = null }) { Text("Done") } },
        )
    }
}

private fun LazyListScope.section(title: String, rows: List<PreviewRow>?, row: @Composable (PreviewRow) -> Unit) {
    if (rows.isNullOrEmpty()) return
    item { SectionTitle("$title (${rows.size})") }
    items(rows, key = { it.line }) { row(it) }
}

@Composable
private fun AmbiguousRow(row: PreviewRow, choice: Choice, onEdit: () -> Unit, onChoose: (Choice) -> Unit) {
    val chosen = (choice as? Choice.Use)?.senseIds.orEmpty()
    Panel {
        Text(listOfNotNull(row.term, row.pos?.let { "($it)" }).joinToString(" "), style = MaterialTheme.typography.titleMedium)
        row.hint?.let { Secondary("Your note: $it") }
        row.candidates.forEach { candidate ->
            CandidateRow(candidate, candidate.senseId in chosen) { checked ->
                val next = if (checked) chosen + candidate.senseId else chosen - candidate.senseId
                onChoose(if (next.isEmpty()) Choice.Later else Choice.Use(next))
            }
        }
        ChoiceRow("Add as my own entry", choice == Choice.NewEntry, { onChoose(Choice.NewEntry) })
        ChoiceRow("Decide later", choice == Choice.Later, { onChoose(Choice.Later) })
        ChoiceRow("Leave out", choice == Choice.Exclude, { onChoose(Choice.Exclude) })
        LinkButton("Edit this row", onClick = onEdit)
    }
}

@Composable
fun CandidateRow(candidate: Candidate, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = onChange)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Column {
            Text(listOfNotNull(candidate.lemma, candidate.pos, candidate.from).joinToString(" · "))
            candidate.gloss?.let { Secondary(it) }
            if (!candidate.practisable) Secondary(LOOKUP_ONLY)
        }
    }
}

@Composable
private fun InvalidRow(row: PreviewRow, onEdit: () -> Unit) {
    Panel {
        Text("Line ${row.line}: ${row.message}")
        if (row.term.isNotEmpty()) Secondary(row.term)
        LinkButton("Fix this row", onClick = onEdit)
    }
}

@Composable
private fun NewRow(row: PreviewRow, included: Boolean, onInclude: (Boolean) -> Unit, onEdit: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(included, role = Role.Checkbox, onValueChange = onInclude),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Checkbox(checked = included, onCheckedChange = null)
        Column(Modifier.weight(1f)) {
            Text(listOfNotNull(row.term, row.pos?.let { "($it)" }).joinToString(" "))
            Secondary(row.hint ?: "No meaning yet; you can add one later.")
            row.message?.let { Secondary(it) }
        }
        LinkButton("Edit", onClick = onEdit)
    }
}

@Composable
private fun MatchedRow(row: PreviewRow, choice: Choice, onChange: () -> Unit) {
    val candidate = row.candidates.single()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(row.term)
            Secondary(
                when (choice) {
                    Choice.Exclude -> "Left out"
                    Choice.NewEntry -> "Added as your own entry"
                    else -> candidate.gloss ?: candidate.lemma
                },
            )
            if (choice is Choice.Use && !candidate.practisable) Secondary(LOOKUP_ONLY)
        }
        LinkButton("Change", onClick = onChange)
    }
}

@Composable
private fun EditRowDialog(row: PreviewRow, onDismiss: () -> Unit, onSave: (RowEdit) -> Unit) {
    var term by remember { mutableStateOf(row.term) }
    var hint by remember { mutableStateOf(row.hint.orEmpty()) }
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text("Line ${row.line}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                OutlinedTextField(term, { term = it }, label = { Text("Word or phrase") }, singleLine = true)
                OutlinedTextField(hint, { hint = it }, label = { Text("Meaning (optional)") })
            }
        },
        confirmButton = { TextButton(onClick = { onSave(RowEdit(term, row.pos, hint.ifBlank { null })) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private const val LOOKUP_ONLY = "Reference meaning: you can look it up, but lessons do not test it."
