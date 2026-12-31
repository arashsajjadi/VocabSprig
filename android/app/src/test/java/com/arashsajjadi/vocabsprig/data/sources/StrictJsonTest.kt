package com.arashsajjadi.vocabsprig.data.sources

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class StrictJsonTest {
    private fun problem(text: String): StrictJson.Problem =
        assertThrows("should refuse $text", StrictJson.Problem::class.java) { StrictJson.parse(text) }

    @Test
    fun readsValuesEscapesAndSurrogatePairs() {
        val value = StrictJson.parse("""{"a":[1,-2.5e1,true,null],"b":"x\né\ud83c\udf31\/"}""") as JsonObject
        assertEquals("1", value.getValue("a").jsonArray[0].jsonPrimitive.content)
        assertEquals("x\né\uD83C\uDF31/", value.getValue("b").jsonPrimitive.content)
    }

    @Test
    fun refusesARepeatedFieldEvenWhenEscaped() {
        assertTrue(problem("""{"a":1,"a":2}""").duplicateKey)
        assertTrue(problem("""{"a":1,"\u0061":2}""").duplicateKey)
        assertTrue(problem("""{"outer":{"b":1,"b":1}}""").duplicateKey)
    }

    @Test
    fun refusesWhatLenientParsersAccept() {
        listOf(
            """{"a":1} x""", """{"a":1,}""", """[1,]""", """{'a':1}""", """{a:1}""", """{"a":NaN}""",
            """{"a":Infinity}""", """{"a":01}""", """{"a":+1}""", """{"a":1.}""", """{"a":1e}""", """{"a":1e999}""",
            "{\"a\":\"line\nbreak\"}", """{"a":"\x41"}""", """{"a":"\ud800"}""", """{"a":"\udc00\ud800"}""",
            """// note
            {"a":1}""", "", "   ", """{"a":1""",
        ).forEach { problem(it) }
    }

    @Test
    fun boundsNesting() {
        problem("[".repeat(StrictJson.MAX_DEPTH + 2) + "]".repeat(StrictJson.MAX_DEPTH + 2))
        StrictJson.parse("[".repeat(StrictJson.MAX_DEPTH) + "]".repeat(StrictJson.MAX_DEPTH))
    }
}
