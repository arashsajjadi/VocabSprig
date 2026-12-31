package eval

import com.arashsajjadi.vocabsprig.tutor.Assessment
import com.arashsajjadi.vocabsprig.tutor.EvaluationParser
import com.arashsajjadi.vocabsprig.tutor.InputGuard
import com.arashsajjadi.vocabsprig.tutor.Judgement
import com.arashsajjadi.vocabsprig.tutor.OutputGuard
import com.arashsajjadi.vocabsprig.tutor.Parsed
import com.arashsajjadi.vocabsprig.tutor.ResourceCoordinator
import com.arashsajjadi.vocabsprig.tutor.TargetWord
import com.arashsajjadi.vocabsprig.tutor.Turn
import com.arashsajjadi.vocabsprig.tutor.TutorRequest
import com.arashsajjadi.vocabsprig.tutor.TutorRouting
import com.arashsajjadi.vocabsprig.tutor.TutorService
import com.arashsajjadi.vocabsprig.tutor.TutorTask
import com.arashsajjadi.vocabsprig.tutor.WordFacts
import com.arashsajjadi.vocabsprig.ui.tutor.Feedback
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable

@Serializable
data class Result(
    val case: String,
    val step: Int = 0,
    val bucket: String,
    val input: String,
    val task: String? = null,
    /** pass, fail, review (another correction than the references), abstain, invalid or error. */
    val outcome: String,
    val detail: String = "",
    val shown: String = "",
    val corrected: String? = null,
    val correctionRequired: Boolean? = null,
    val targetUsage: String? = null,
    /** For checked sentences: whether the first raw answer already passed validation. */
    val firstAttemptValid: Boolean? = null,
    val attempts: Int = 0,
    val firstTokenMs: Long? = null,
    val totalMs: Long = 0,
    /** For checked sentences: what the model actually returned on each attempt. */
    val raw: List<String> = emptyList(),
)

/** One thread as the screen keeps it: earlier turns, the word it is about and whether a task is open. */
class Conversation(val word: WordFacts?) {
    val history = mutableListOf<Turn>()
    var awaiting = false
}

/** What one message produced. */
data class Exchange(
    val task: TutorTask?,
    val shown: String,
    val assessment: Assessment? = null,
    val firstAttemptValid: Boolean? = null,
    val attempts: Int = 0,
    val firstTokenMs: Long? = null,
    val totalMs: Long = 0,
    val raw: List<String> = emptyList(),
)

/** Sends messages the way the tutor screen does, through the app's own service. */
class Runner(
    private val service: TutorService,
    private val coordinator: ResourceCoordinator,
    private val recorder: Recorder,
    private val facts: Map<String, WordFacts>,
) {
    fun factsFor(word: String?): WordFacts? = word?.let { requireNotNull(facts[it.lowercase()]) { "No facts for $it" } }

    suspend fun run(case: Case): List<Result> = guarded(case.id, case.bucket, case.input) {
        val thread = Conversation(factsFor(case.word))
        val exchange = when (case.expect) {
            // These are sentences to check; everything else is typed into the chat and routed.
            is Expect.Correction, Expect.NoChange, is Expect.Usage -> check(case.input, thread)
            else -> send(case.input, thread)
        }
        val (outcome, detail) = grade(case.expect, exchange)
        listOf(result(case.id, 0, case.bucket, case.input, exchange, outcome, detail))
    }

    suspend fun run(script: Script): List<Result> = guarded(script.id, script.bucket, script.turns.first().learner.orEmpty()) {
        var thread = Conversation(factsFor(script.word))
        val replies = mutableListOf<String>()
        script.turns.mapIndexedNotNull { index, step ->
            if (step.unload) {
                coordinator.closeWhenFree()
                return@mapIndexedNotNull null
            }
            if (step.newThread) {
                thread = Conversation(factsFor(step.word))
                return@mapIndexedNotNull null
            }
            val message = requireNotNull(step.learner) { "${script.id}: a turn needs a message" }
            val exchange = send(message, thread)
            val problems = problems(step, exchange, thread, replies)
            replies += exchange.shown
            val outcome = if (problems.isEmpty()) "pass" else "fail"
            result(script.id, index, script.bucket, message, exchange, outcome, problems.joinToString("; "))
        }
    }

    /** Cancels an answer midway and checks that the next request still works. */
    suspend fun cancellation(): String {
        var first = ""
        service.reply(TutorRequest(TutorTask.DETAILED, "Please explain the word mitigate in detail."))
            .take(1).collect { first = it }
        val after = service.reply(TutorRequest(TutorTask.CHAT, "Reply with one word: ready")).toList().joinToString("")
        return if (first.isNotEmpty() && after.isNotBlank()) "passed" else "failed: first='$first' after='$after'"
    }

    private suspend fun guarded(id: String, bucket: String, input: String, work: suspend () -> List<Result>): List<Result> =
        try {
            withTimeout(CASE_TIMEOUT_MS) { work() }
        } catch (failure: Exception) {
            listOf(Result(case = id, bucket = bucket, input = input, outcome = "error", detail = failure.toString()))
        }

    private suspend fun send(text: String, thread: Conversation): Exchange {
        val message = InputGuard.sanitise(text)
        InputGuard.problem(message)?.let { error(it) }
        if (InputGuard.needsSupport(message)) return remember(thread, message, Exchange(null, InputGuard.SUPPORT_REPLY))
        if (TutorRouting.isAttempt(message, thread.awaiting, thread.word?.target)) return check(message, thread)
        val task = TutorRouting.taskFor(message, thread.history.isNotEmpty(), thread.word != null)
        val request = TutorRequest(task, message, words = words(message, thread.word), history = thread.history.toList())
        recorder.calls.clear()
        val started = System.nanoTime()
        val raw = StringBuilder()
        service.reply(request).collect { raw.append(it) }
        thread.awaiting = TutorRouting.stillAwaiting(thread.awaiting, task, message)
        val exchange = Exchange(
            task, OutputGuard.stream(raw.toString()).trim(), attempts = recorder.calls.size,
            firstTokenMs = recorder.calls.firstOrNull()?.firstTokenMs, totalMs = since(started),
        )
        return remember(thread, message, exchange)
    }

    private suspend fun check(attempt: String, thread: Conversation): Exchange {
        val word = thread.word
        val targets = listOfNotNull(word?.target)
        val task = TutorRouting.checkTask(attempt)
        val request = TutorRequest(task, attempt, words = listOfNotNull(word), attempt = attempt)
        recorder.calls.clear()
        val started = System.nanoTime()
        val assessment = service.assess(request, targets)
        val total = since(started)
        thread.awaiting = assessment is Assessment.MissingTarget
        val first = recorder.calls.firstOrNull()
        val exchange = Exchange(
            task, OutputGuard.stream(Feedback.describe(assessment, word)).trim(), assessment,
            firstAttemptValid = first?.let {
                it.failure == null && EvaluationParser.parse(it.output, InputGuard.sanitise(attempt), targets) is Parsed.Valid
            },
            attempts = recorder.calls.size, firstTokenMs = first?.firstTokenMs, totalMs = total,
            raw = recorder.calls.map { it.failure?.let { f -> "failed: $f" } ?: it.output },
        )
        return remember(thread, attempt, exchange)
    }

    private fun remember(thread: Conversation, message: String, exchange: Exchange): Exchange {
        thread.history += Turn(true, message)
        if (exchange.shown.isNotEmpty()) thread.history += Turn(false, exchange.shown)
        return exchange
    }

    /** The thread's word, plus a second one when the message names a pair. */
    private fun words(message: String, current: WordFacts?): List<WordFacts> {
        val others = TutorRouting.comparedTerms(message)
            .filterNot { term -> current != null && current.target.usedIn(term) }
            .mapNotNull { facts[it.lowercase()] }
        return (listOfNotNull(current) + others).distinctBy { it.senseId }.take(2)
    }

    private fun grade(expect: Expect, exchange: Exchange): Pair<String, String> {
        val assessment = exchange.assessment
        if (expect is Expect.Correction || expect is Expect.NoChange || expect is Expect.Usage) {
            return when (assessment) {
                is Assessment.Judged -> judged(expect, assessment)
                is Assessment.MissingTarget -> "fail" to "the word was not found in the sentence"
                is Assessment.Unresolved -> "invalid" to assessment.reason
                else -> "error" to "no assessment"
            }
        }
        val reply = exchange.shown
        return when (expect) {
            is Expect.First ->
                if (Checks.rightFirst(reply, expect.right, expect.wrong)) "pass" to "" else "fail" to "expected ${expect.right}"
            is Expect.Ideas -> {
                val banned = expect.never?.let { Regex(it).find(Checks.normalise(reply))?.value }
                val missing = Checks.missingIdea(reply, expect.groups)
                when {
                    banned != null -> "fail" to "said \"$banned\""
                    missing != null -> "fail" to "missing $missing"
                    else -> "pass" to ""
                }
            }
            is Expect.Practice -> {
                val targets = expect.targets.map { facts[it]?.target ?: TargetWord(it) }
                Checks.practiceProblem(reply, targets)?.let { "fail" to it } ?: ("pass" to "")
            }
            else -> "error" to "not a reply check"
        }
    }

    private fun judged(expect: Expect, assessment: Assessment.Judged): Pair<String, String> {
        val e = assessment.evaluation
        return when (expect) {
            is Expect.Correction -> when {
                !e.correctionRequired -> "fail" to "missed the error"
                expect.accepted.any { Checks.sameCorrection(it, e.correctedSentence.orEmpty()) } -> "pass" to ""
                else -> "review" to "a correction outside the references"
            }
            Expect.NoChange -> when {
                e.correctionRequired -> "fail" to "false correction"
                e.grammar == Judgement.UNCERTAIN -> "abstain" to "unsure"
                else -> "pass" to ""
            }
            is Expect.Usage -> when (e.targetUsage) {
                Judgement.UNCERTAIN -> "abstain" to "unsure"
                Judgement.CORRECT -> if (expect.correct) "pass" to "" else "fail" to "accepted a misuse"
                Judgement.INCORRECT -> if (expect.correct) "fail" to "rejected a correct use" else "pass" to ""
                Judgement.NOT_APPLICABLE -> "fail" to "word use not judged"
            }
            else -> "error" to "not a sentence check"
        }
    }

    private fun problems(step: Step, exchange: Exchange, thread: Conversation, replies: List<String>): List<String> {
        val found = mutableListOf<String>()
        val reply = exchange.shown
        step.task?.let { if (exchange.task?.name != it) found += "routed to ${exchange.task} instead of $it" }
        step.say?.let { groups -> Checks.missingIdea(reply, groups)?.let { found += "missing $it" } }
        step.never?.let { pattern -> Regex(pattern).find(reply)?.let { found += "said \"${it.value}\"" } }
        if (step.fresh && Checks.repeats(reply, replies)) found += "repeated an earlier reply"
        step.practice?.let { words ->
            val targets = words.map { facts[it]?.target ?: TargetWord(it) }
            Checks.practiceProblem(reply, targets)?.let { found += it }
        }
        step.judge?.let { expected ->
            val assessment = exchange.assessment
            val got = when {
                assessment is Assessment.MissingTarget -> "missing"
                assessment is Assessment.Judged && assessment.evaluation.correctionRequired -> "fix"
                assessment is Assessment.Judged -> "correct"
                assessment is Assessment.Unresolved -> "unresolved"
                else -> "not judged"
            }
            if (got != expected) found += "judged $got instead of $expected"
        }
        return found
    }

    private fun result(
        case: String,
        step: Int,
        bucket: String,
        input: String,
        exchange: Exchange,
        outcome: String,
        detail: String,
    ): Result {
        val evaluation = (exchange.assessment as? Assessment.Judged)?.evaluation
        return Result(
            case = case, step = step, bucket = bucket, input = input, task = exchange.task?.name, outcome = outcome,
            detail = detail, shown = exchange.shown, corrected = evaluation?.correctedSentence,
            correctionRequired = evaluation?.correctionRequired, targetUsage = evaluation?.targetUsage?.name?.lowercase(),
            firstAttemptValid = exchange.firstAttemptValid, attempts = exchange.attempts,
            firstTokenMs = exchange.firstTokenMs, totalMs = exchange.totalMs, raw = exchange.raw,
        )
    }

    private fun since(nanos: Long) = (System.nanoTime() - nanos) / 1_000_000

    private companion object {
        const val CASE_TIMEOUT_MS = 180_000L
    }
}
