package com.arashsajjadi.vocabsprig.ui.sources

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.sources.PackSource
import com.arashsajjadi.vocabsprig.ui.common.AppDialog
import com.arashsajjadi.vocabsprig.ui.common.ChoiceRow
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.common.ValueRow
import kotlinx.coroutines.launch

private val LIST_TYPES = arrayOf("text/*", "application/csv", "application/vnd.ms-excel", "application/octet-stream")

/** Packages have no registered type, so any file can be picked and is then checked by content. */
private val PACKAGE_TYPES = arrayOf("*/*")

/** U19: install a package, add a word list or create a collection. */
@Composable
fun AddSourceScreen(graph: AppGraph, onOpenCollection: (String) -> Unit, onDone: () -> Unit) {
    val model: AddSourceViewModel = viewModel { AddSourceViewModel(graph) }
    val step by model.step.collectAsStateWithLifecycle()
    val resolver = LocalContext.current.contentResolver
    val pickList = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.chooseList(resolver, uri)
    }
    val pickPackage = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.choosePackage(resolver, uri)
    }
    val scope = rememberCoroutineScope()
    // Kept here so that a list refused or cancelled at the preview is still in the box.
    var pasted by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(step) { if (step is AddStep.Added) pasted = "" }

    when (val current = step) {
        is AddStep.Choose -> ChooseStep(
            current,
            onList = { pickList.launch(LIST_TYPES) },
            pasted = pasted,
            onPasted = { pasted = it },
            onPaste = model::paste,
            onPackage = { pickPackage.launch(PACKAGE_TYPES) },
            onCreate = { title -> scope.launch { onOpenCollection(graph.sources.createCollection(title)) } },
            onResume = model::resume,
            onDiscard = model::discard,
        )

        is AddStep.Working -> ScreenColumn {
            Text(current.label)
            val progress = current.progress
            if (progress == null) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), drawStopIndicator = {})
            }
            SecondaryButton("Cancel", onClick = model::discard)
            Secondary("Cancelling leaves your library as it was.")
        }

        is AddStep.ReviewList -> ListReview(current, model)

        is AddStep.ReviewPackage -> PackageReview(current, model)

        is AddStep.Refused -> ScreenColumn {
            SectionTitle(current.title)
            current.problems.forEach { Text(it) }
            Secondary("Nothing was changed.")
            PrimaryButton("Choose another file", onClick = model::discard)
        }

        is AddStep.Added -> ScreenColumn {
            SectionTitle("Done")
            Text(current.message)
            current.collectionId?.let { id -> PrimaryButton("Open the list", onClick = { onOpenCollection(id) }) }
            SecondaryButton("Back to library", onClick = onDone)
        }
    }
}

@Composable
private fun ChooseStep(
    step: AddStep.Choose,
    onList: () -> Unit,
    pasted: String,
    onPasted: (String) -> Unit,
    onPaste: (String) -> Unit,
    onPackage: () -> Unit,
    onCreate: (String) -> Unit,
    onResume: () -> Unit,
    onDiscard: () -> Unit,
) {
    var pasting by rememberSaveable { mutableStateOf(pasted.isNotEmpty()) }
    var naming by remember { mutableStateOf(false) }

    ScreenColumn {
        step.message?.let { Text(it) }
        step.resume?.let { name ->
            Panel {
                Text("Unfinished: $name")
                PrimaryButton("Resume", onClick = onResume)
                LinkButton("Discard", onClick = onDiscard)
            }
        }

        SectionTitle("Add a word list")
        Secondary(
            "A CSV or text file with one word or phrase per line. A meaning can follow a tab or a comma. " +
                "Columns named word, part of speech, meaning, chapter and order are recognised.",
        )
        PrimaryButton("Choose a file", onClick = onList)
        if (pasting) {
            OutlinedTextField(
                value = pasted,
                onValueChange = { onPasted(it) },
                label = { Text("Paste your list") },
                minLines = 6,
                modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
            )
            SecondaryButton("Preview", onClick = { onPaste(pasted) }, enabled = pasted.isNotBlank())
        } else {
            SecondaryButton("Paste a list", onClick = { pasting = true })
        }

        SectionTitle("Install a validated package")
        Secondary("A .lexpack file with words, sentences and questions. Everything is checked before anything is added.")
        SecondaryButton("Choose a package", onClick = onPackage)

        SectionTitle("Create a collection")
        Secondary("Start an empty list and add words from search or your own.")
        SecondaryButton("Create a collection", onClick = { naming = true })
    }

    if (naming) {
        var title by rememberSaveable { mutableStateOf("") }
        AppDialog(
            onDismissRequest = { naming = false },
            title = { Text("Name the collection") },
            text = { OutlinedTextField(title, { title = it.take(80) }, singleLine = true, label = { Text("Name") }) },
            confirmButton = {
                TextButton(
                    onClick = {
                        naming = false
                        onCreate(title)
                    },
                    enabled = title.isNotBlank(),
                ) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { naming = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun PackageReview(review: AddStep.ReviewPackage, model: AddSourceViewModel) {
    val summary = review.summary
    val manifest = summary.manifest
    ScreenColumn {
        SectionTitle(manifest.title)
        if (summary.official) {
            Secondary("Official package, matched to the list shipped with the app.")
        } else {
            Secondary("Personal package. The app's publisher has not reviewed its content.")
        }
        ValueRow("Version", manifest.revision)
        ValueRow("Words and phrases", summary.entries.toString())
        ValueRow("Ready for lessons", summary.practisableSenses.size.toString())
        ValueRow("Already in the curriculum", summary.linkedSenses.size.toString())
        ValueRow("Questions", summary.exercises.toString())
        ValueRow("Size when unpacked", "${summary.expandedBytes / 1024 + 1} KB")
        if (summary.collections.isNotEmpty()) {
            SectionTitle("Collections")
            summary.collections.forEach { ValueRow(it.title, counted(it.items.size, "word")) }
            ChoiceRow(
                "Original order", review.originalOrder, { model.setOrder(true) },
                detail = "Lessons follow the order of the package.",
            )
            ChoiceRow(
                "Adaptive order", !review.originalOrder, { model.setOrder(false) },
                detail = "Lessons choose the words that suit your goal and level first.",
            )
        }
        SectionTitle("Sources and licences")
        summary.sources.forEach { source -> SourceCredit(source) }
        PrimaryButton("Install", onClick = model::install)
        LinkButton("Cancel", onClick = model::discard)
    }
}

@Composable
private fun SourceCredit(source: PackSource) {
    Text(source.title)
    Secondary(listOfNotNull(source.license, source.attribution).joinToString(". "))
}
