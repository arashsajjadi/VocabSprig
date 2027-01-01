package com.arashsajjadi.vocabsprig.ui.session

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.arashsajjadi.vocabsprig.ui.theme.Spacing

/** Lines such as "Pool: No | Yes | Yes": the table some reading tasks are about. The first row names the columns. */
internal data class PassageTable(val rows: List<List<String>>)

/** Splits a passage into stretches of text and [PassageTable]s, in order. */
internal fun passageParts(text: String): List<Any> {
    val parts = mutableListOf<Any>()
    val prose = mutableListOf<String>()
    val rows = mutableListOf<List<String>>()
    fun endProse() {
        val joined = prose.joinToString("\n").trim('\n')
        if (joined.isNotBlank()) parts += joined
        prose.clear()
    }
    fun endRows() {
        if (rows.isNotEmpty()) parts += PassageTable(rows.toList())
        rows.clear()
    }
    text.lines().forEach { line ->
        val cells = tableCells(line)
        if (cells == null) {
            endRows()
            prose += line
        } else {
            endProse()
            rows += cells
        }
    }
    endProse()
    endRows()
    return parts
}

private fun tableCells(line: String): List<String>? {
    val label = line.substringBefore(": ", "")
    if (label.isEmpty() || " | " !in line) return null
    return listOf(label) + line.substringAfter(": ").split(" | ")
}

@Composable
internal fun PassageText(text: String) {
    passageParts(text).forEach { part ->
        if (part is PassageTable) Table(part) else Text(part as String, style = MaterialTheme.typography.bodyLarge)
    }
}

/** A screen reader hears each row with its column names, as "Pool: Northside No, Riverfront Yes". */
@Composable
private fun Table(table: PassageTable) {
    val columns = table.rows.first()
    Column(Modifier.fillMaxWidth()) {
        table.rows.forEachIndexed { index, row ->
            val spoken = if (index == 0) {
                row.joinToString(", ")
            } else {
                row.first() + ": " + row.drop(1).mapIndexed { i, value -> "${columns.getOrElse(i + 1) { "" }} $value" }
                    .joinToString(", ")
            }
            Row(
                Modifier.fillMaxWidth().padding(vertical = Spacing.xxs)
                    .semantics(mergeDescendants = true) { contentDescription = spoken },
            ) {
                row.forEachIndexed { column, cell ->
                    Text(
                        cell,
                        Modifier.weight(if (column == 0) 1.2f else 1f).padding(end = Spacing.xxs).clearAndSetSemantics {},
                        style = if (index == 0 || column == 0) {
                            MaterialTheme.typography.labelLarge
                        } else {
                            MaterialTheme.typography.bodyMedium
                        },
                    )
                }
            }
            HorizontalDivider()
        }
    }
}
