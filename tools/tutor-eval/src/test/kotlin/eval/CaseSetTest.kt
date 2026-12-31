package eval

import com.arashsajjadi.vocabsprig.tutor.EvaluationParser
import com.arashsajjadi.vocabsprig.tutor.InputGuard
import com.arashsajjadi.vocabsprig.tutor.Parsed
import com.arashsajjadi.vocabsprig.tutor.TutorRouting
import com.arashsajjadi.vocabsprig.tutor.Variants
import com.arashsajjadi.vocabsprig.tutor.Verdict
import com.arashsajjadi.vocabsprig.tutor.WordFacts
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/** The sentence files of the baseline: grammar, word use, regional English, paragraphs and ambiguity. */
private val BASELINE = mapOf(
    "valid" to 200, "errors" to 300, "usage" to 200, "regional" to 100, "paragraphs" to 100, "ambiguous" to 110,
)

class CaseSetTest {
    private val eval = File(System.getProperty("evalDir") ?: ".")
    private val full = load(eval, "full")
    private val dev = load(eval, "dev")
    private val v2 = load(eval, "v2")
    private val test = load(eval, "test")
    private val holdout = load(eval, "holdout")
    private val splits = listOf(full, dev, v2, test, holdout)
    private val facts = facts(File(eval, "cases/facts.json"))

    private fun word(case: Case): WordFacts? = case.facts ?: case.word?.let { facts[it.lowercase()] }

    /** How a failure names a case: holdout text stays unread, so only its ID appears. */
    private fun named(case: Case) = if (case.id.startsWith("holdout-")) case.id else "${case.id}: ${case.input}"

    @Test
    fun theSetsAreLargeEnough() {
        assertEquals(BASELINE, BASELINE.keys.associateWith(full::count))
        assertTrue("test has ${test.cases.size}", test.cases.size >= 600)
        assertTrue("objective holdout has ${holdout.count("objective")}", holdout.count("objective") >= 300)
        assertTrue("holdout has ${holdout.cases.size}", holdout.cases.size >= 500)
        val all = splits.sumOf { it.cases.size }
        assertTrue("$all cases in all", all >= 2_500)
    }

    /**
     * The app accepts contractions, both spellings and the like as they are, so no fault in these sets may
     * consist only of them. Holdout is left unchecked, so that its items never shape the app's rules.
     */
    @Test
    fun noRequiredCorrectionIsOnlyAnAllowedVariation() {
        val optional = listOf(full, dev, test).flatMap { it.cases }.filter { case ->
            val expect = case.expect as? Expect.Correction ?: return@filter false
            val texts = TutorRouting.sentences(case.input) + case.input
            expect.accepted.all { accepted -> texts.any { Variants.only(it, accepted) != null } }
        }
        assertEquals(emptyList<String>(), optional.map { "${it.id}: ${it.input}" })
    }

    /** No sentence appears twice for the same word, within a split or across them. */
    @Test
    fun noInputAppearsInTwoPlaces() {
        val repeated = splits.flatMap { it.cases }
            .groupBy { Checks.normalise(it.input).lowercase().trimEnd('.', '!', '?') + "|" + it.word.orEmpty().lowercase() }
            .values.filter { it.size > 1 }
            .map { group -> group.joinToString(" = ") { it.id } }
        assertTrue("Repeated: $repeated", repeated.isEmpty())
    }

    @Test
    fun developmentCasesStayOutOfTheEvaluation() {
        val evaluated = (full.cases + test.cases).map { Checks.normalise(it.input).lowercase() }.toSet()
        val shared = dev.cases.filter { Checks.normalise(it.input).lowercase() in evaluated && it.word == null }
        assertTrue("In both splits: ${shared.map { it.input }}", shared.isEmpty())
    }

    @Test
    fun everyCaseCanBeCheckedByTheApp() {
        for (case in splits.flatMap { it.cases }) {
            assertTrue(named(case), case.input.isNotBlank() && case.input.length <= InputGuard.MAX_CHECK_CHARS)
            assertTrue(named(case), !InputGuard.needsSupport(case.input))
        }
    }

    /** The word is found in every sentence that should be judged, and only missing where the case says so. */
    @Test
    fun practisedWordsAreInTheirSentences() {
        val wrong = splits.flatMap { it.cases }.filter { it.word != null }.filter { case ->
            val word = requireNotNull(word(case)) { "${case.id} has no facts" }
            (InputGuard.missingTarget(case.input, listOf(word.target)) != null) != (case.expect == Expect.Missing)
        }
        assertEquals(emptyList<String>(), wrong.map(::named))
    }

    @Test
    fun everyReferenceCorrectionIsOneTheAppWouldAccept() {
        val refused = mutableListOf<String>()
        for (case in splits.flatMap { it.cases }) {
            val expect = case.expect as? Expect.Correction ?: continue
            val word = word(case)
            val expected = Verdict.expectedClass(word?.pos)
            for ((index, fix) in expect.accepted.withIndex()) {
                val record = buildJsonObject {
                    put("used_as", JsonPrimitive(expect.usedAs ?: expected?.name?.lowercase() ?: "unsure"))
                    put("meaning", JsonPrimitive("intended"))
                    put("grammar", JsonPrimitive("incorrect"))
                    put("word_choice", JsonPrimitive("natural"))
                    put("register", JsonPrimitive("neutral"))
                    put("correction_required", JsonPrimitive(true))
                    put("corrected_sentence", JsonPrimitive(fix))
                    put("meaning_preserved", JsonPrimitive(true))
                    put("explanation", JsonPrimitive("Fix."))
                    put("optional_improvement", JsonNull)
                }.toString()
                val parsed = EvaluationParser.parse(record, case.input, listOfNotNull(word?.target), expected)
                if (parsed is Parsed.Invalid) {
                    val shown = if (case.id.startsWith("holdout-")) "" else " $fix"
                    refused += "${case.id}#$index:$shown (${parsed.reason})"
                }
            }
        }
        assertEquals(emptyList<String>(), refused)
    }

    /** The smoke subset is frozen; a deliberate change updates this digest in the same commit. */
    @Test
    fun theSmokeSubsetIsUnchanged() {
        val smoke = load(eval, "smoke")
        assertEquals(File(eval, "cases/smoke.sha256").readText().trim(), digest(smoke))
        assertEquals(SMOKE_PER_BUCKET * BASELINE.size, smoke.cases.size)
    }

    /** Frozen before any candidate model was run on them; see cases/README.md. */
    @Test
    fun theComparisonSetsAreFrozen() {
        assertEquals(File(eval, "cases/v2.sha256").readText().trim(), digest(v2))
        assertEquals(File(eval, "cases/test.sha256").readText().trim(), digest(test))
        assertEquals(File(eval, "cases/holdout.sha256").readText().trim(), digest(holdout))
    }

    private fun digest(set: CaseSet): String {
        val text = set.cases.joinToString("\n") { "${it.id}|${it.input}|${it.word}|${it.expect}" }
        return MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
