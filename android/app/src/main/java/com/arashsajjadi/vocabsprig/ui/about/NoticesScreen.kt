package com.arashsajjadi.vocabsprig.ui.about

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.NavRow
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.common.screenMargin
import com.arashsajjadi.vocabsprig.ui.theme.Spacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MAIN = "notices/THIRD_PARTY_NOTICES.md"
private const val LIBRARIES = "notices/libraries"

/** The app's own list of third-party work, then the notice files the libraries carry, some very long. */
@Composable
fun NoticesScreen() {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(enabled = open != null) { open = null }
    key(open) { Notices(open) { open = it } }
}

@Composable
private fun Notices(file: String?, onOpen: (String?) -> Unit) {
    val assets = LocalContext.current.assets
    val loaded by produceState<Pair<List<String>, List<String>>?>(null) {
        value = withContext(Dispatchers.IO) {
            val text = assets.open(file?.let { "$LIBRARIES/$it" } ?: MAIN).bufferedReader().use { it.readText() }
            chunks(text) to (if (file == null) assets.list(LIBRARIES).orEmpty().sorted() else emptyList())
        }
    }
    val (text, libraries) = loaded ?: return LoadingState()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = screenMargin(), vertical = Spacing.md)) {
        if (file != null) {
            item {
                LinkButton("Back to all notices", { onOpen(null) })
                SectionTitle(file.removeSuffix(".txt"))
            }
        }
        items(text) { chunk -> SelectionContainer { Text(chunk, style = MaterialTheme.typography.bodyMedium) } }
        if (libraries.isNotEmpty()) {
            item { SectionTitle("Full notices from libraries") }
            items(libraries) { name -> NavRow(name.removeSuffix(".txt"), onClick = { onOpen(name) }) }
        }
    }
}

/** Paragraphs, with very long ones split, so that only what is on screen is laid out. */
private fun chunks(text: String): List<String> =
    text.split("\n\n").flatMap { paragraph -> paragraph.lines().chunked(40).map { it.joinToString("\n") + "\n" } }
