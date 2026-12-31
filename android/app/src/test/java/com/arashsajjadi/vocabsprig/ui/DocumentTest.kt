package com.arashsajjadi.vocabsprig.ui

import com.arashsajjadi.vocabsprig.ui.about.Block
import com.arashsajjadi.vocabsprig.ui.about.readable
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class DocumentTest {
    @Test
    fun markdownBecomesHeadingsAndPlainParagraphs() {
        val blocks = readable(
            """
            # Title

            One **bold** [link](other.md) in a
            wrapped `code` line.

            - a point, *stressed*

            | Choice | Source |
            |---|---|
            | Spacing | Kim (2022) |
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                Block("Title", heading = true), Block("One bold link in a wrapped code line."), Block("• a point, stressed"),
                Block("Spacing\nKim (2022)"),
            ),
            blocks,
        )
    }

    @Test
    fun everyBundledDocumentReadsWithoutMarks() {
        listOf("CHANGELOG.md", "docs/accessibility.md", "docs/learning.md", "docs/privacy.md").forEach { path ->
            val blocks = readable(File("../../$path").readText())
            assertEquals(path, emptyList<Block>(), blocks.filter { "](" in it.text || "**" in it.text || it.text.startsWith("|") })
        }
    }
}
