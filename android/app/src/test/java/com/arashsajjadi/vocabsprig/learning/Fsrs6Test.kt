package com.arashsajjadi.vocabsprig.learning

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.max

class Fsrs6Test {
    private val vectors: JsonObject = Json.parseToJsonElement(
        javaClass.getResource("/fsrs/reference_vectors.json")!!.readText(),
    ).jsonObject

    private fun JsonObject.sequences(): JsonArray = getValue("sequences").jsonArray

    private fun close(expected: Double, actual: Double, relative: Double) =
        abs(expected - actual) <= relative * max(1.0, abs(expected))

    @Test
    fun defaultWeightsMatchTheReference() {
        val reference = vectors.getValue("weights").jsonArray.map { it.jsonPrimitive.double }.toDoubleArray()
        assertArrayEquals(reference, Fsrs6.DEFAULT_WEIGHTS, 0.0)
    }

    @Test
    fun matchesPyFsrsExactlyAndFsrsRsWithinSinglePrecision() {
        val fsrs = Fsrs6()
        var checked = 0
        for (sequence in vectors.sequences().map { it.jsonObject }) {
            val name = sequence.getValue("name").jsonPrimitive.content
            val retention = sequence.getValue("desired_retention").jsonPrimitive.double
            var state: MemoryState? = null
            sequence.getValue("reviews").jsonArray.map { it.jsonObject }.forEachIndexed { index, review ->
                val rating = Rating.entries.first { it.value == review.getValue("rating").jsonPrimitive.int }
                state = fsrs.next(state, rating, review.getValue("elapsed_days").jsonPrimitive.int)
                val actual = state!!
                val py = review.getValue("py").jsonObject
                val rs = review.getValue("rs").jsonObject
                val where = "$name review $index"
                assertTrue(
                    "$where stability ${actual.stability} vs py ${py["stability"]}",
                    close(py.getValue("stability").jsonPrimitive.double, actual.stability, 1e-9),
                )
                assertTrue(
                    "$where difficulty ${actual.difficulty} vs py ${py["difficulty"]}",
                    close(py.getValue("difficulty").jsonPrimitive.double, actual.difficulty, 1e-9),
                )
                assertTrue("$where stability vs rs", close(rs.getValue("stability").jsonPrimitive.double, actual.stability, 1e-4))
                assertTrue("$where difficulty vs rs", close(rs.getValue("difficulty").jsonPrimitive.double, actual.difficulty, 1e-4))
                assertEquals(
                    "$where interval",
                    py.getValue("interval").jsonPrimitive.int,
                    fsrs.intervalDays(actual.stability, retention),
                )
                checked++
            }
        }
        assertTrue("expected a substantial vector set, got $checked", checked > 300)
    }

    @Test
    fun retrievabilityIsNinetyPercentAtStability() {
        val fsrs = Fsrs6()
        assertEquals(0.9, fsrs.retrievability(10.0, 10), 1e-12)
        assertEquals(1.0, fsrs.retrievability(10.0, 0), 1e-12)
        assertEquals("negative elapsed time is clamped", 1.0, fsrs.retrievability(10.0, -3), 1e-12)
    }

    @Test
    fun rejectsInvalidRetentionAndWeights() {
        assertThrows(IllegalArgumentException::class.java) { Fsrs6().intervalDays(5.0, 1.0) }
        assertThrows(IllegalArgumentException::class.java) { Fsrs6(DoubleArray(19) { 1.0 }) }
    }
}
