package eval

import com.arashsajjadi.vocabsprig.tutor.EvaluationParser
import com.arashsajjadi.vocabsprig.tutor.InputGuard
import com.arashsajjadi.vocabsprig.tutor.Parsed
import com.arashsajjadi.vocabsprig.tutor.TutorRouting
import com.arashsajjadi.vocabsprig.tutor.TutorTask
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

private val TARGET_COUNTS = mapOf(
    "questions" to 200, "valid" to 200, "errors" to 300, "usage" to 200, "contrasts" to 150, "collocations" to 150,
    "practice" to 150, "regional" to 100, "paragraphs" to 100, "ambiguous" to 150,
)

class CaseSetTest {
    private val eval = File(System.getProperty("evalDir") ?: ".")
    private val full = load(eval, "full")
    private val dev = load(eval, "dev")
    private val facts = facts(File(eval, "cases/facts.json"))

    @Test
    fun everyTaskHasItsShareOfTheTargetSeventeenHundred() {
        assertEquals(TARGET_COUNTS, BUCKETS.associateWith(full::count))
        assertEquals(1700, BUCKETS.sumOf(full::count))
    }

    @Test
    fun noCaseRepeatsAnother() {
        val inputs = full.cases.map { Checks.normalise(it.input).lowercase() + "|" + it.word.orEmpty() }
        val repeated = inputs.groupBy { it }.filterValues { it.size > 1 }.keys
        assertTrue("Repeated: $repeated", repeated.isEmpty())
        assertEquals(full.cases.size, full.cases.map { it.id }.toSet().size)
    }

    @Test
    fun developmentCasesStayOutOfTheEvaluation() {
        val evaluated = full.cases.map { Checks.normalise(it.input).lowercase() }.toSet()
        val shared = dev.cases.filter { Checks.normalise(it.input).lowercase() in evaluated && it.word == null }
        assertTrue("In both splits: ${shared.map { it.input }}", shared.isEmpty())
    }

    @Test
    fun everyInputCanBeSentToTheTutor() {
        (full.cases.map { it.input } + full.scripts.flatMap { s -> s.turns.mapNotNull { it.learner } }).forEach {
            assertEquals(it, null, InputGuard.problem(it))
            assertTrue(it, !InputGuard.needsSupport(it))
        }
    }

    @Test
    fun usageSentencesContainTheirWord() {
        for (case in full.cases.filter { it.expect is Expect.Usage }) {
            val word = requireNotNull(facts[case.word!!.lowercase()]) { case.id }
            assertEquals("${case.id}: ${case.input}", null, InputGuard.missingTarget(case.input, listOf(word.target)))
        }
    }

    @Test
    fun everyThreadAndPracticeWordIsInTheCatalogue() {
        val words = full.cases.mapNotNull { it.word } + full.scripts.flatMap { s -> listOfNotNull(s.word) + s.turns.mapNotNull { it.word } }
        assertEquals(emptyList<String>(), words.filter { it.lowercase() !in facts }.distinct())
    }

    @Test
    fun everyReferenceCorrectionIsOneTheAppWouldAccept() {
        for (case in full.cases) {
            val expect = case.expect as? Expect.Correction ?: continue
            for (fix in expect.accepted) {
                val record = buildJsonObject {
                    put("grammar", JsonPrimitive("incorrect"))
                    put("target_usage", JsonPrimitive("not_applicable"))
                    put("naturalness", JsonPrimitive("natural"))
                    put("register", JsonPrimitive("neutral"))
                    put("correction_required", JsonPrimitive(true))
                    put("corrected_sentence", JsonPrimitive(fix))
                    put("meaning_preserved", JsonPrimitive(true))
                    put("optional_improvement", JsonNull)
                    put("explanation", JsonPrimitive("Fix."))
                }.toString()
                val parsed = EvaluationParser.parse(record, case.input, emptyList())
                assertTrue("${case.id}: $fix -> $parsed", parsed is Parsed.Valid)
            }
        }
    }

    @Test
    fun practiceRequestsAreRoutedToPractice() {
        for (case in full.cases.filter { it.expect is Expect.Practice }) {
            assertEquals(case.input, TutorTask.PRACTICE, TutorRouting.taskFor(case.input, inThread = false, hasWord = true))
        }
    }

    /** The smoke subset is frozen; a deliberate change updates this digest in the same commit. */
    @Test
    fun theSmokeSubsetIsUnchanged() {
        val smoke = load(eval, "smoke")
        val text = (smoke.cases.map { "${it.id}|${it.input}|${it.word}|${it.expect}" } + smoke.scripts.map { it.toString() })
            .joinToString("\n")
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
        assertEquals(File(eval, "cases/smoke.sha256").readText().trim(), digest)
        assertEquals(SMOKE_PER_BUCKET * BUCKETS.size, smoke.cases.size)
    }
}
