package com.arashsajjadi.vocabsprig.data.sources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WordListTest {
    private fun csv(text: String) = WordLists.parse(text.toByteArray(), ListFormat.CSV)
    private fun txt(text: String) = WordLists.parse(text.toByteArray(), ListFormat.TEXT)
    private fun terms(list: ParsedList) = list.rows.map { it.term }

    @Test
    fun readsAHeaderedCsvWithABomQuotesAndUnicodeApostrophes() {
        val list = csv(
            "\uFEFFWord,Part of speech,Meaning,Chapter,Order\r\n" +
                "\"give off\",phr v,\"to send out heat, light or a smell\",Unit 1,2\r\n" +
                "o\u2019clock,adv,\"used after a number to say \"\"the hour\"\"\",Unit 1,1\r\n" +
                "\"mild\nweather\",,,,\r\n",
        )
        assertEquals(listOf("give off", "o'clock", "mild weather"), terms(list))
        val (give, clock, mild) = list.rows
        assertEquals("phrasal verb", give.pos)
        assertEquals("to send out heat, light or a smell", give.hint)
        assertEquals("Unit 1", give.chapter)
        assertEquals(listOf(2, 1, 3), list.rows.map { it.position })
        assertEquals("used after a number to say \"the hour\"", clock.hint)
        assertNull(mild.pos)
        assertEquals(listOf(2, 3, 4), list.rows.map { it.line })
    }

    @Test
    fun readsHeaderlessAndNumberedLines() {
        val pairs = csv("abandon,to leave behind\nability;\n")
        assertEquals(listOf("abandon", "ability;"), terms(pairs))

        val numbered = csv("1,abandon,v\n2,ability,n,the power to act\n")
        assertEquals(listOf("abandon", "ability"), terms(numbered))
        assertEquals("verb", numbered.rows[0].pos)
        assertEquals("the power to act", numbered.rows[1].hint)

        val text = txt("# IELTS unit 1\n\n12. abandon (v.)\nrobust (adj)\tstrong and healthy\nbank - land beside a river\n")
        assertEquals(listOf("abandon", "robust", "bank"), terms(text))
        assertEquals(12, text.rows[0].position)
        assertEquals("verb", text.rows[0].pos)
        assertEquals("adjective", text.rows[1].pos)
        assertEquals("strong and healthy", text.rows[1].hint)
        assertEquals("land beside a river", text.rows[2].hint)
    }

    @Test
    fun splitsAtCommasOnlyWhenTheWholeListIsPairs() {
        val pairs = txt("abandon, to leave\nbetray, to be disloyal\nhalt, to stop\n")
        assertEquals(listOf("abandon", "betray", "halt"), terms(pairs))
        assertEquals("to stop", pairs.rows[2].hint)

        val mixed = txt("apple, banana, cherry\nhalt\nstop\n")
        assertEquals(listOf("halt", "stop"), terms(mixed))
        assertTrue("has a comma" in mixed.invalid.single().reason)
    }

    @Test
    fun reportsBadRowsOnTheirOwnLines() {
        val list = txt(
            "fine\n<b>bold</b>\n12345\n=SUM(A1)\n" + "x".repeat(81) + "\n" +
                "this is a whole sentence about how words are learned by people every single day\n" +
                "mild\t" + "very ".repeat(70) + "\n",
        )
        assertEquals(listOf("fine"), terms(list))
        assertEquals(listOf(2, 3, 4, 5, 6, 7), list.invalid.map { it.line })
        assertEquals("contains HTML or script", list.invalid[0].reason)
        assertEquals(8 - 1, list.size)

        val broken = csv("word,meaning\nhalt,\"to\" stop\nrun,to move fast\n")
        assertEquals("has text after a closing quote", broken.invalid.single().reason)
        assertEquals(listOf("run"), terms(broken))
    }

    @Test
    fun refusesFilesItCannotReadAsAList() {
        fun refused(bytes: ByteArray, format: ListFormat = ListFormat.TEXT, policy: FormatPolicy = FormatPolicy()) =
            assertThrows(ListRejected::class.java) { WordLists.parse(bytes, format, policy) }

        refused(byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3, 4, 0))
        refused(byteArrayOf('a'.code.toByte(), 0, 'b'.code.toByte()))
        assertEquals(2, refused("fine\nbad \u00e9".toByteArray(Charsets.ISO_8859_1)).line)
        assertEquals(2, refused("word\n\"never closed\nnext".toByteArray(), ListFormat.CSV).line)
        refused(ByteArray(0))
        refused("# only a comment\n".toByteArray())
        refused("a\nb\n".toByteArray(), policy = FormatPolicy(maxListBytes = 3))
        refused("a\nb\nc\n".toByteArray(), policy = FormatPolicy(maxListRows = 2))
    }

    @Test
    fun knowsWhetherPastedTextHasAHeader() {
        assertEquals(ListFormat.CSV, WordLists.formatOfPaste("word\tmeaning\nhalt\tto stop"))
        assertEquals(ListFormat.TEXT, WordLists.formatOfPaste("abandon\nability"))
        assertEquals(ListFormat.TEXT, WordLists.formatOfPaste("term, a fixed period\nhalt, to stop"))
        assertEquals(ListFormat.CSV, WordLists.formatOfName("unit 1.csv"))
        assertEquals(ListFormat.TEXT, WordLists.formatOfName("words.txt"))
        assertNull(WordLists.formatOfName("words.xlsx"))
    }
}
