package com.arashsajjadi.vocabsprig.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.content.Sense
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.screenMargin
import com.arashsajjadi.vocabsprig.ui.theme.Spacing
import kotlinx.coroutines.delay

private const val PAGE = 50

/** U17: search and browse the catalogue. */
@Composable
fun LibraryScreen(graph: AppGraph, onOpen: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Sense>?>(null) }
    val browse = remember { mutableStateListOf<Sense>() }
    var total by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        total = graph.content.senseCount()
        if (browse.isEmpty()) browse.addAll(graph.content.page(0, PAGE))
    }
    LaunchedEffect(query) {
        if (query.isBlank()) {
            results = null
        } else {
            delay(150)
            results = graph.content.search(query)
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = screenMargin(), vertical = Spacing.sm)) {
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Search words and meanings") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        val found = results
        if (found != null) {
            item {
                Secondary(
                    if (found.isEmpty()) "No match. Try a shorter part of the word." else "${found.size} matches",
                    Modifier.padding(vertical = Spacing.xs),
                )
            }
            items(found, key = { it.id }) { SenseRow(it, onOpen) }
        } else {
            item { Secondary("$total meanings", Modifier.padding(vertical = Spacing.xs)) }
            items(browse, key = { it.id }) { SenseRow(it, onOpen) }
            item {
                if (browse.size < total) {
                    LaunchedEffect(browse.size) { browse.addAll(graph.content.page(browse.size, PAGE)) }
                }
            }
        }
    }
}

@Composable
private fun SenseRow(sense: Sense, onOpen: (String) -> Unit) {
    Column(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpen(sense.id) }.heightIn(min = Spacing.xxl * 2)
            .padding(vertical = Spacing.xs),
    ) {
        val label = listOfNotNull(sense.pos?.replace('_', ' '), sense.sourceLabel).joinToString(" · ")
        Text("${sense.lemma}  ${if (label.isEmpty()) "" else "($label)"}", style = MaterialTheme.typography.bodyLarge)
        sense.definition?.let {
            Text(
                it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
