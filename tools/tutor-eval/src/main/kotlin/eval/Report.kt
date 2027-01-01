package eval

import kotlinx.serialization.Serializable
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A share with its 95% Wilson interval. */
data class Share(val hits: Int, val of: Int) {
    val value: Double get() = if (of == 0) 0.0 else hits.toDouble() / of

    override fun toString(): String {
        if (of == 0) return "— (n = 0)"
        val z = 1.96
        val p = value
        val denominator = 1 + z * z / of
        val centre = (p + z * z / (2 * of)) / denominator
        val half = z * sqrt(p * (1 - p) / of + z * z / (4.0 * of * of)) / denominator
        return "%s (%d of %d; 95%% CI %s–%s)".format(Locale.ROOT, percent(p), hits, of, percent(centre - half), percent(centre + half))
    }

    private fun percent(x: Double) = "%.1f%%".format(Locale.ROOT, 100 * x.coerceIn(0.0, 1.0))
}

/**
 * A reviewer's verdict on a correction that matches no reference. Reviews are AI-assisted, done without
 * knowing which model wrote the correction; they are not human validation.
 */
@Serializable
data class Review(val case: String, val valid: Boolean, val preservesMeaning: Boolean, val note: String = "")

/** Wrong definite feedback one answer would give, by kind. Doubt ("unsure") harms no one and is counted apart. */
data class Harm(val falseCorrection: Boolean, val falseClaim: Boolean, val missed: Boolean, val badFix: Boolean) {
    val any: Boolean get() = falseCorrection || falseClaim || missed || badFix
}

private val Case.asAsked: Boolean get() = expect is Expect.NoChange || (expect as? Expect.Usage)?.correct == true

/** A correction is demanded of none of these. */
private val Case.acceptable: Boolean
    get() = asAsked || expect is Expect.OtherClass || expect is Expect.OtherMeaning || expect is Expect.Unclear

fun harm(case: Case, verdict: String?, outcome: String, review: Review?): Harm {
    val decided = verdict != null && verdict != "missing"
    val saidRight = setOf("correct", "other_class", "other_meaning")
    return Harm(
        falseCorrection = decided && case.acceptable && verdict == "needs_change",
        falseClaim = decided && case.asAsked && (verdict == "other_class" || verdict == "other_meaning"),
        missed = decided && ((case.expect is Expect.Correction && verdict in saidRight) ||
            ((case.expect as? Expect.Usage)?.correct == false && verdict == "correct")),
        badFix = decided && case.expect is Expect.Correction && outcome == "review" &&
            review?.let { !(it.valid && it.preservesMeaning) } == true,
    )
}

/** One case's result in comparable form, for paired comparisons between runs (compare.py). */
@Serializable
data class Score(
    val case: String,
    val bucket: String,
    /** What the case asks for: no_change, right_use, wrong_use, correction, other_class, other_meaning, unclear or missing. */
    val expect: String,
    val tag: String? = null,
    /** After review of other corrections: pass, fail, review (not yet reviewed), abstain, invalid or error. */
    val outcome: String,
    val verdict: String? = null,
    val harm: List<String> = emptyList(),
    /** The same without the second look. */
    val firstOutcome: String,
    val firstVerdict: String? = null,
    val firstHarm: List<String> = emptyList(),
    val totalMs: Long = 0,
    val firstTokenMs: Long? = null,
    val tokens: Int = 0,
    val attempts: Int = 0,
)

/** Summarises the recorded results; it can be rebuilt from results.jsonl without the model. */
object Report {
    fun build(
        cases: List<Case>,
        results: List<Result>,
        header: List<Pair<String, String>>,
        reviews: Map<String, Review> = emptyMap(),
    ): String {
        val byCase = results.associateBy { it.case }
        val judged = cases.mapNotNull { case -> byCase[case.id]?.let { case to it } }
        val out = StringBuilder()
        fun line(text: String = "") = out.appendLine(text)

        line("# Sentence checker evaluation")
        line()
        line("Desktop measurement of the app's own sentence-checking code and instructions. It is not a phone measurement.")
        line("References were written for this project; no person has validated them (cases/README.md).")
        line("Only verdicts and corrections are checked; the wording of explanations is not.")
        line()
        header.forEach { (name, value) -> line("- **$name:** $value") }
        line()

        line("## Results by task")
        line()
        line("| Task | Cases | Passed | Failed | Other correction | Abstained | Invalid | Error | Pass rate |")
        line("|---|---|---|---|---|---|---|---|---|")
        for (bucket in BUCKETS) {
            val all = cases.filter { it.bucket == bucket }
            if (all.isEmpty()) continue
            val outcomes = all.mapNotNull { byCase[it.id]?.outcome }
            fun count(name: String) = outcomes.count { it == name }
            line(
                "| $bucket | ${outcomes.size}/${all.size} | ${count("pass")} | ${count("fail")} | ${count("review")} | " +
                    "${count("abstain")} | ${count("invalid")} | ${count("error")} | ${Share(count("pass"), outcomes.size)} |",
            )
        }
        line()
        overall(judged, reviews, ::line)
        told(judged, reviews, ::line)
        gates(judged, reviews, ::line)
        categories(judged, reviews, ::line)
        errorTypes(judged, ::line)
        timing(results, ::line)
        failures(results, ::line)
        return out.toString()
    }

    /** The outcome once a reviewer has judged a correction that matches no reference. */
    private fun reviewed(result: Result, reviews: Map<String, Review>): String {
        val review = reviews[result.case]
        if (result.outcome != "review" || review == null) return result.outcome
        return if (review.valid && review.preservesMeaning) "pass" else "fail"
    }

    private val definite = setOf("pass", "fail", "review")

    fun scores(cases: List<Case>, results: List<Result>, reviews: Map<String, Review> = emptyMap()): List<Score> {
        val byCase = results.associateBy { it.case }
        return cases.mapNotNull { case ->
            val r = byCase[case.id] ?: return@mapNotNull null
            val review = reviews[case.id]
            val first = r.firstOutcome ?: r.outcome
            val firstVerdict = if (r.firstOutcome == null) r.verdict else r.firstVerdict
            Score(
                case = r.case, bucket = r.bucket, expect = kind(case.expect), tag = case.tag,
                outcome = reviewed(r, reviews), verdict = r.verdict,
                harm = names(harm(case, r.verdict, r.outcome, review)),
                firstOutcome = reviewed(r.copy(outcome = first), reviews), firstVerdict = firstVerdict,
                firstHarm = names(harm(case, firstVerdict, first, review)),
                totalMs = r.totalMs, firstTokenMs = r.firstTokenMs, tokens = r.tokens, attempts = r.attempts,
            )
        }
    }

    private fun kind(expect: Expect): String = when (expect) {
        Expect.NoChange -> "no_change"
        is Expect.Usage -> if (expect.correct) "right_use" else "wrong_use"
        is Expect.Correction -> "correction"
        is Expect.OtherClass -> "other_class"
        Expect.OtherMeaning -> "other_meaning"
        Expect.Unclear -> "unclear"
        Expect.Missing -> "missing"
    }

    private fun names(harm: Harm): List<String> = listOfNotNull(
        "falseCorrection".takeIf { harm.falseCorrection }, "falseClaim".takeIf { harm.falseClaim },
        "missed".takeIf { harm.missed }, "badFix".takeIf { harm.badFix },
    )

    private fun overall(judged: List<Pair<Case, Result>>, reviews: Map<String, Review>, line: (String) -> Unit) {
        val outcomes = judged.map { reviewed(it.second, reviews) }
        line("## Overall")
        line("")
        line("| Measure | Value |")
        line("|---|---|")
        line("| Passed | ${Share(outcomes.count { it == "pass" }, outcomes.size)} |")
        line("| Passed on the first attempt | ${Share(judged.count { reviewed(it.second, reviews) == "pass" && it.second.attempts <= 1 }, outcomes.size)} |")
        line("| Passed among definite answers | ${Share(outcomes.count { it == "pass" }, outcomes.count { it in definite })} |")
        line("| Record still invalid after one retry | ${outcomes.count { it == "invalid" }} |")
        line("| Run errors | ${outcomes.count { it == "error" }} |")
        line("")
    }

    /** Wrong definite feedback, by kind, and how often the checker admitted doubt. */
    private fun told(judged: List<Pair<Case, Result>>, reviews: Map<String, Review>, line: (String) -> Unit) {
        val decided = judged.filter { (_, r) -> r.verdict != null && r.verdict != "missing" }
        val acceptable = decided.filter { (c, _) -> c.acceptable }
        val asAsked = decided.filter { (c, _) -> c.asAsked }
        val harms = decided.map { (c, r) -> harm(c, r.verdict, r.outcome, reviews[c.id]) }
        val faulty = decided.filter { (c, _) -> c.expect is Expect.Correction }
        val wrongUse = decided.filter { (c, _) -> (c.expect as? Expect.Usage)?.correct == false }
        val otherClass = decided.filter { (c, _) -> c.expect is Expect.OtherClass }
        val otherMeaning = decided.filter { (c, _) -> c.expect is Expect.OtherMeaning }
        val bothWrong = faulty.filter { (c, _) -> (c.expect as Expect.Correction).usedAs != null }
        val falseCorrections = harms.count { it.falseCorrection }
        val falseClaims = harms.count { it.falseClaim }
        val missed = harms.count { it.missed }
        val badFixes = harms.count { it.badFix }

        line("## What the learner was told")
        line("")
        line("| Measure | Value |")
        line("|---|---|")
        line("| Correct text given a correction (false corrections) | ${Share(falseCorrections, acceptable.size)} |")
        line("| Right use called another word class or meaning | ${Share(falseClaims, asAsked.size)} |")
        line("| Faulty text passed as correct (missed errors) | ${Share(missed, faulty.size + wrongUse.size)} |")
        line("| Reviewed corrections that were wrong | $badFixes |")
        line("| Any of the above (harmful feedback) | ${Share(falseCorrections + falseClaims + missed + badFixes, decided.size)} |")
        line("| Other word class recognised | ${Share(otherClass.count { it.second.verdict == "other_class" }, otherClass.size)} |")
        line("| Other meaning recognised | ${Share(otherMeaning.count { it.second.verdict == "other_meaning" }, otherMeaning.size)} |")
        line("| Word class reported alongside a correction | ${Share(bothWrong.count { it.second.outcome == "pass" }, bothWrong.size)} |")
        line("| Abstained (said it was unsure) | ${Share(decided.count { it.second.verdict == "unsure" }, decided.size)} |")
        line("| Useful and right (all cases, after review) | ${Share(judged.count { reviewed(it.second, reviews) == "pass" }, judged.size)} |")
        line("")
    }

    private fun gates(judged: List<Pair<Case, Result>>, reviews: Map<String, Review>, line: (String) -> Unit) {
        val checks = judged.map { it.second }.filter { it.attempts > 0 && it.firstAttemptValid != null }
        val words = judged.filter { (c, r) -> (c.expect is Expect.Usage || c.bucket == "objective") && r.outcome != "error" }
        val acceptable = judged.filter { (c, r) -> c.acceptable && r.verdict != null && r.verdict != "missing" }
        val corrections = judged.filter { (c, r) -> c.expect is Expect.Correction && r.verdict == "needs_change" }

        line("## Release gates")
        line("")
        line("| Gate | Aim | Measured |")
        line("|---|---|---|")
        line("| Structured record valid on the first attempt | ≥ 99% | ${Share(checks.count { it.firstAttemptValid == true }, checks.size)} |")
        line("| Structured record valid after one retry | — | ${Share(checks.count { it.outcome != "invalid" }, checks.size)} |")
        line("| Word use judged correctly | ≥ 90% | ${Share(words.count { reviewed(it.second, reviews) == "pass" }, words.size)} |")
        line("| Mandatory corrections of acceptable text | ≤ 5% | ${Share(acceptable.count { it.second.verdict == "needs_change" }, acceptable.size)} |")
        val matched = corrections.count { it.second.outcome == "pass" }
        val others = corrections.filter { it.second.outcome == "review" }.map { it.first.id }
        val unreviewed = others.count { it !in reviews }
        val meaning = if (unreviewed > 0) {
            "Not established: $matched match a reference; $unreviewed others not yet reviewed"
        } else {
            val kept = matched + others.count { reviews.getValue(it).preservesMeaning }
            "${Share(kept, matched + others.size)} (matching a reference, or confirmed by AI-assisted review)"
        }
        line("| Meaning preserved in corrections | ≥ 95% | $meaning |")
        line("")
    }

    private fun categories(judged: List<Pair<Case, Result>>, reviews: Map<String, Review>, line: (String) -> Unit) {
        val tagged = judged.filter { it.first.tag != null }
        if (tagged.isEmpty()) return
        line("## Results by category")
        line("")
        line("| Category | Cases | Passed | Among definite answers | Abstained |")
        line("|---|---|---|---|---|")
        val names = tagged.flatMap { (c, r) -> c.tag!!.split(",").map { it.trim().substringBefore("/") to (c to r) } }
        for ((name, list) in names.groupBy({ it.first }, { it.second }).entries.sortedBy { it.key }) {
            val outcomes = list.map { reviewed(it.second, reviews) }
            val passed = outcomes.count { it == "pass" }
            line(
                "| $name | ${list.size} | ${Share(passed, list.size)} | ${Share(passed, outcomes.count { it in definite })} | " +
                    "${outcomes.count { it == "abstain" }} |",
            )
        }
        line("")
    }

    private fun errorTypes(judged: List<Pair<Case, Result>>, line: (String) -> Unit) {
        val typed = judged.filter { it.first.bucket == "errors" }.groupBy { it.first.tag }
        if (typed.isEmpty()) return
        line("## Grammatical errors by type")
        line("")
        line("| Type | Detected | Matching a reference |")
        line("|---|---|---|")
        for ((type, list) in typed.entries.sortedBy { it.key }) {
            val detected = list.count { it.second.verdict == "needs_change" }
            line("| $type | ${Share(detected, list.size)} | ${Share(list.count { it.second.outcome == "pass" }, list.size)} |")
        }
        line("")
    }

    private fun timing(results: List<Result>, line: (String) -> Unit) {
        val rows = results.filter { it.attempts > 0 }
        val first = rows.mapNotNull { it.firstTokenMs }.sorted()
        val total = rows.map { it.totalMs }.sorted()
        if (total.isEmpty() || first.isEmpty()) return
        fun <T> at(list: List<T>, q: Double) = list[((list.size - 1) * q).roundToInt()]
        line("## Time and tokens per check (desktop, milliseconds)")
        line("")
        line("| Checks | First token median | p95 | Total median | p95 | Tokens median | p95 |")
        line("|---|---|---|---|---|---|---|")
        val tokens = rows.map { it.tokens }.sorted()
        line(
            "| ${rows.size} | ${at(first, 0.5)} | ${at(first, 0.95)} | ${at(total, 0.5)} | ${at(total, 0.95)} | " +
                "${at(tokens, 0.5)} | ${at(tokens, 0.95)} |",
        )
        line("")
    }

    private fun failures(results: List<Result>, line: (String) -> Unit) {
        val failed = results.filter { it.outcome != "pass" }.groupBy { it.bucket }
        line("## Examples that did not pass")
        line("")
        line("Up to ten per task; every result is in results.jsonl.")
        for (bucket in BUCKETS) {
            val rows = failed[bucket] ?: continue
            line("")
            line("### $bucket")
            line("")
            for (r in rows.take(10)) {
                line("- **${r.case}** (${r.outcome}: ${r.detail}) — ${escape(r.input, 160)} → ${escape(r.shown, 240)}")
            }
        }
    }

    private fun escape(text: String, limit: Int): String {
        val flat = text.replace(Regex("\\s+"), " ").trim()
        val cut = if (flat.length > limit) flat.take(limit) + "…" else flat
        return "“" + cut.replace("|", "\\|").replace("<", "&lt;") + "”"
    }
}
