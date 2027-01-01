package eval

import com.arashsajjadi.vocabsprig.tutor.Assessment
import com.arashsajjadi.vocabsprig.tutor.EvaluationParser
import com.arashsajjadi.vocabsprig.tutor.InputGuard
import com.arashsajjadi.vocabsprig.tutor.Parsed
import com.arashsajjadi.vocabsprig.tutor.TutorRequest
import com.arashsajjadi.vocabsprig.tutor.TutorRouting
import com.arashsajjadi.vocabsprig.tutor.TutorService
import com.arashsajjadi.vocabsprig.tutor.TutorTask
import com.arashsajjadi.vocabsprig.tutor.Verdict
import com.arashsajjadi.vocabsprig.tutor.WordFacts
import com.arashsajjadi.vocabsprig.ui.tutor.Feedback
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable

@Serializable
data class Result(
    val case: String,
    val bucket: String,
    val input: String,
    /** pass, fail, review (another correction than the references), abstain, invalid or error. */
    val outcome: String,
    val detail: String = "",
    /** The app's verdict, such as correct, other_class or needs_change; "missing" without the model. */
    val verdict: String? = null,
    val shown: String = "",
    val corrected: String? = null,
    val usedAs: String? = null,
    val meaning: String? = null,
    /** Whether the first raw answer already passed validation. */
    val firstAttemptValid: Boolean? = null,
    val attempts: Int = 0,
    val firstTokenMs: Long? = null,
    val totalMs: Long = 0,
    /** What the model actually returned on each attempt. */
    val raw: List<String> = emptyList(),
    /** Tokens generated over all attempts, counted as streamed pieces. */
    val tokens: Int = 0,
    /** The verdict and outcome without the second look, from the first valid judgement. */
    val firstVerdict: String? = null,
    val firstOutcome: String? = null,
)

/** Checks each case the way sentence practice does, through the app's own service. */
class Runner(private val service: TutorService, private val recorder: Recorder, private val facts: Map<String, WordFacts>) {

    private fun word(case: Case): WordFacts? =
        case.facts ?: case.word?.let { requireNotNull(facts[it.lowercase()]) { "No facts for $it" } }

    suspend fun run(case: Case): Result = try {
        withTimeout(CASE_TIMEOUT_MS) { check(case) }
    } catch (failure: Exception) {
        Result(case = case.id, bucket = case.bucket, input = case.input, outcome = "error", detail = failure.toString())
    }

    private suspend fun check(case: Case): Result {
        val word = word(case)
        val attempt = InputGuard.sanitise(case.input)
        val targets = listOfNotNull(word?.target)
        val request = TutorRequest(
            TutorRouting.checkTask(attempt), attempt, word = word, exercise = word?.let(Feedback::objective), attempt = attempt,
        )
        recorder.calls.clear()
        val started = System.nanoTime()
        val assessment = service.assess(request, targets)
        val total = (System.nanoTime() - started) / 1_000_000
        val first = recorder.calls.firstOrNull()
        val evaluation = (assessment as? Assessment.Judged)?.evaluation
        val verdict = evaluation?.let { Feedback.outcome(it, word) }
        val (outcome, detail) = Checks.grade(case.expect, assessment, verdict)
        val expected = Verdict.expectedClass(word?.pos)
        val judged = recorder.calls.firstNotNullOfOrNull { call ->
            (EvaluationParser.parse(call.output, attempt, targets, expected) as? Parsed.Valid)?.evaluation
        }
        val firstVerdict = judged?.let { Feedback.outcome(it, word) }
        val firstOutcome = judged?.let { Checks.grade(case.expect, Assessment.Judged(it, "", ""), firstVerdict).first }
        return Result(
            case = case.id, bucket = case.bucket, input = case.input, outcome = outcome, detail = detail,
            verdict = verdict?.name?.lowercase() ?: "missing".takeIf { assessment is Assessment.MissingTarget },
            shown = Feedback.describe(assessment, word),
            corrected = evaluation?.correctedSentence,
            usedAs = evaluation?.usedAs?.name?.lowercase(),
            meaning = evaluation?.meaning?.name?.lowercase(),
            firstAttemptValid = first?.let {
                it.failure == null &&
                    EvaluationParser.parse(it.output, attempt, targets, expected) is Parsed.Valid
            },
            attempts = recorder.calls.size, firstTokenMs = first?.firstTokenMs, totalMs = total,
            raw = recorder.calls.map { it.failure?.let { f -> "failed: $f" } ?: it.output },
            tokens = recorder.calls.sumOf { it.pieces },
            firstVerdict = firstVerdict?.name?.lowercase(), firstOutcome = firstOutcome,
        )
    }

    /** Cancels a check midway and checks that the next one still works. */
    suspend fun cancellation(): String = coroutineScope {
        val sentence = "Planting trees can mitigate summer heat in cities."
        val request = TutorRequest(TutorTask.EVALUATE_SENTENCE, sentence, attempt = sentence)
        val first = launch { service.assess(request, emptyList()) }
        delay(CANCEL_AFTER_MS)
        val midway = first.isActive
        first.cancelAndJoin()
        val after = service.assess(request, emptyList())
        when {
            after !is Assessment.Judged -> "failed: $after"
            !midway -> "not exercised: the first check had already finished"
            else -> "passed"
        }
    }

    private companion object {
        const val CASE_TIMEOUT_MS = 120_000L
        const val CANCEL_AFTER_MS = 300L
    }
}
