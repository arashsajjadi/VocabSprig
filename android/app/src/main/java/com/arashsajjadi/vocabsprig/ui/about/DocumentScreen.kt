package com.arashsajjadi.vocabsprig.ui.about

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.common.screenMargin
import com.arashsajjadi.vocabsprig.ui.theme.Spacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One of the documents copied into the app, readable without a connection. */
@Composable
fun DocumentScreen(file: String) {
    val assets = LocalContext.current.assets
    val blocks by produceState<List<Block>?>(null, file) {
        value = withContext(Dispatchers.IO) { readable(assets.open("docs/$file").bufferedReader().use { it.readText() }) }
    }
    val loaded = blocks ?: return LoadingState()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = screenMargin(), vertical = Spacing.md)) {
        textBlocks(loaded)
    }
}

/** Headings, and paragraphs that can be selected and copied. */
internal fun LazyListScope.textBlocks(blocks: List<Block>) = items(blocks) { block ->
    Box(Modifier.padding(bottom = Spacing.sm)) {
        if (block.heading) {
            SectionTitle(block.text)
        } else {
            SelectionContainer { Text(block.text, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

internal data class Block(val text: String, val heading: Boolean = false)

/** Headings and paragraphs with the Markdown marks removed; a table row reads as its cells, one per line. */
internal fun readable(markdown: String): List<Block> {
    val blocks = mutableListOf<Block>()
    val paragraph = StringBuilder()
    var tableRows = 0
    fun flush() {
        if (paragraph.isNotEmpty()) blocks += Block(clean(paragraph.toString()))
        paragraph.clear()
    }
    for (line in markdown.lines()) {
        // A quoted line reads like any other, and an empty one still ends the paragraph.
        val text = line.trim().removePrefix(">").trim()
        if (!text.startsWith("|")) tableRows = 0
        when {
            text.isEmpty() -> flush()
            text.startsWith("#") -> {
                flush()
                blocks += Block(clean(text.trimStart('#').trim()), heading = true)
            }
            text.startsWith("|") -> {
                flush()
                val cells = text.trim('|').split('|').map { it.trim() }
                // The header row and the rule under it say nothing on their own.
                if (tableRows++ >= 2) blocks += Block(clean(cells.filter { it.isNotEmpty() }.joinToString("\n")))
            }
            text.startsWith("- ") -> {
                flush()
                paragraph.append("• ").append(text.removePrefix("- "))
            }
            else -> {
                if (paragraph.isNotEmpty()) paragraph.append(' ')
                paragraph.append(text)
            }
        }
    }
    flush()
    return blocks
}

private val LINK = Regex("\\[([^\\]]+)]\\([^)]*\\)")
private val EMPHASIS = Regex("(?<![\\w*])\\*{1,2}(?=\\S)|(?<=\\S)\\*{1,2}(?![\\w*])")

private fun clean(text: String) = text.replace(LINK, "$1").replace(EMPHASIS, "").replace("`", "")
    .replace(Regex("<(https?://[^>]+)>"), "$1")
