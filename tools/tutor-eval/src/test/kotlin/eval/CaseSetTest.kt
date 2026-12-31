package eval

import com.arashsajjadi.vocabsprig.tutor.EvaluationParser
import com.arashsajjadi.vocabsprig.tutor.InputGuard
import com.arashsajjadi.vocabsprig.tutor.Parsed
import com.arashsajjadi.vocabsprig.tutor.TutorRouting
import com.arashsajjadi.vocabsprig.tutor.TutorTask
import com.arashsajjadi.vocabsprig.tutor.Variants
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
    private val v2 = load(eval, "v2")
    private val holdout = load(eval, "holdout")
    private val splits = listOf(full, dev, v2, holdout)
    private val facts = facts(File(eval, "cases/facts.json"))

    @Test
    fun everyTaskHasItsShareOfTheTargetSeventeenHundred() {
        assertEquals(TARGET_COUNTS, BUCKETS.associateWith(full::count))
        assertEquals(1700, BUCKETS.sumOf(full::count))
    }

    @Test
    fun theNewSetsAreLargeEnough() {
        assertTrue("v2 has ${size(v2)}", size(v2) >= 800)
        assertTrue("holdout has ${size(holdout)}", size(holdout) >= 250)
    }

    private fun size(set: CaseSet) = set.cases.size + set.scripts.size

    /** How a failure names a case: holdout text stays unread, so only its ID appears. */
    private fun named(case: Case) = if (case.id.startsWith("holdout-")) case.id else "${case.id}: ${case.input}"

    /**
     * The app accepts contractions, both spellings and the like as they are, so no fault in these sets may
     * consist only of them. Holdout is left unchecked, so that its items never shape the app's rules.
     */
    @Test
    fun noRequiredCorrectionIsOnlyAnAllowedVariation() {
        val optional = listOf(full, dev).flatMap { it.cases }.filter { case ->
            val expect = case.expect as? Expect.Correction ?: return@filter false
            val texts = TutorRouting.sentences(case.input) + case.input
            expect.accepted.all { accepted -> texts.any { Variants.only(it, accepted) != null } }
        }
        assertEquals(emptyList<String>(), optional.map { "${it.id}: ${it.input}" })
    }

    /** No sentence or question appears twice, within a split or across them, apart from practice requests. */
    @Test
    fun noInputAppearsInTwoPlaces() {
        val repeated = splits.flatMap { set -> set.cases.filter { it.expect !is Expect.Practice } }
            .groupBy { Checks.normalise(it.input).lowercase().trimEnd('.', '!', '?') + "|" + it.word.orEmpty() }
            .values.filter { it.size > 1 }
            .map { group -> group.joinToString(" = ") { it.id } }
        assertTrue("Repeated: $repeated", repeated.isEmpty())
        val scripts = splits.flatMap { it.scripts }.map { it.id }
        assertEquals(scripts.size, scripts.toSet().size)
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
        val messages = splits.flatMap { set ->
            set.cases.map { named(it) to it.input } +
                set.scripts.flatMap { s -> s.turns.mapNotNull { turn -> turn.learner?.let { s.id to it } } }
        }
        for ((name, message) in messages) {
            assertEquals(name, null, InputGuard.problem(message))
            assertTrue(name, !InputGuard.needsSupport(message))
        }
    }

    @Test
    fun usageSentencesContainTheirWord() {
        for (case in splits.flatMap { it.cases }.filter { it.expect is Expect.Usage }) {
            val word = requireNotNull(facts[case.word!!.lowercase()]) { "${case.id} has no facts" }
            assertEquals(named(case), null, InputGuard.missingTarget(case.input, listOf(word.target))?.lemma)
        }
    }

    @Test
    fun everyThreadAndPracticeWordIsInTheCatalogue() {
        fun missing(set: CaseSet) = (
            set.cases.mapNotNull { it.word } + set.scripts.flatMap { s -> listOfNotNull(s.word) + s.turns.mapNotNull { it.word } }
            ).filter { it.lowercase() !in facts }.distinct()
        assertEquals(emptyList<String>(), listOf(full, dev, v2).flatMap(::missing))
        assertEquals("holdout words without facts", 0, missing(holdout).size)
    }

    @Test
    fun everyReferenceCorrectionIsOneTheAppWouldAccept() {
        for (case in splits.flatMap { it.cases }) {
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
                val shown = if (case.id.startsWith("holdout-")) case.id else "${case.id}: $fix"
                assertTrue("$shown -> ${(parsed as? Parsed.Invalid)?.reason}", parsed is Parsed.Valid)
            }
        }
    }

    @Test
    fun practiceRequestsAreRoutedToPractice() {
        for (case in splits.flatMap { it.cases }.filter { it.expect is Expect.Practice }) {
            assertEquals(named(case), TutorTask.PRACTICE, TutorRouting.taskFor(case.input, inThread = false, hasWord = true))
        }
    }

    /** The smoke subset is frozen; a deliberate change updates this digest in the same commit. */
    @Test
    fun theSmokeSubsetIsUnchanged() {
        val smoke = load(eval, "smoke")
        assertEquals(File(eval, "cases/smoke.sha256").readText().trim(), digest(smoke))
        assertEquals(SMOKE_PER_BUCKET * BUCKETS.size, smoke.cases.size)
    }

    /** Frozen before any candidate model was run on them; see cases/README.md. */
    @Test
    fun theNewSetsAreFrozen() {
        assertEquals(File(eval, "cases/v2.sha256").readText().trim(), digest(v2))
        assertEquals(File(eval, "cases/holdout.sha256").readText().trim(), digest(holdout))
    }

    private fun digest(set: CaseSet): String {
        val text = (set.cases.map { "${it.id}|${it.input}|${it.word}|${it.expect}" } + set.scripts.map { it.toString() })
            .joinToString("\n")
        return MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
