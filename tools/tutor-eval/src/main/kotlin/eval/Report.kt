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

/** Summarises the recorded results; it can be rebuilt from results.jsonl without the model. */
object Report {
    fun build(
        set: CaseSet,
        results: List<Result>,
        header: List<Pair<String, String>>,
        reviews: Map<String, Review> = emptyMap(),
    ): String {
        val byCase = results.groupBy { it.case }
        val cases = set.cases.associateBy { it.id }
        val out = StringBuilder()
        fun line(text: String = "") = out.appendLine(text)

        line("# Tutor evaluation")
        line()
        line("Desktop measurement of the app's tutor code and prompts. It is not a phone measurement.")
        line("References were written for this project; no person has validated them (cases/README.md).")
        line("Open answers are checked only for the listed properties; their quality is unreviewed.")
        line()
        header.forEach { (name, value) -> line("- **$name:** $value") }
        line()

        line("## Results by task")
        line()
        line("| Task | Cases | Passed | Failed | Other correction | Abstained | Invalid | Error | Pass rate |")
        line("|---|---|---|---|---|---|---|---|---|")
        for (bucket in BUCKETS) {
            val ids = set.cases.filter { it.bucket == bucket }.map { it.id } + set.scripts.filter { it.bucket == bucket }.map { it.id }
            val outcomes = ids.mapNotNull { byCase[it] }.map(::outcomeOf)
            fun count(name: String) = outcomes.count { it == name }
            line(
                "| $bucket | ${outcomes.size}/${ids.size} | ${count("pass")} | ${count("fail")} | ${count("review")} | " +
                    "${count("abstain")} | ${count("invalid")} | ${count("error")} | ${Share(count("pass"), outcomes.size)} |",
            )
        }
        line()
        overall(set, byCase, reviews, ::line)
        gates(results, byCase, cases, reviews, ::line)
        categories(set, byCase, reviews, ::line)
        errorTypes(byCase, cases, ::line)
        length(results, ::line)
        timing(results, ::line)
        failures(results, ::line)
        return out.toString()
    }

    /** A thread passes only when every checked turn passes. */
    private fun outcomeOf(steps: List<Result>): String =
        steps.firstOrNull { it.outcome != "pass" }?.outcome ?: "pass"

    /** The outcome once a reviewer has judged a correction that matches no reference. */
    private fun reviewed(case: String, steps: List<Result>, reviews: Map<String, Review>): String {
        val outcome = outcomeOf(steps)
        val review = reviews[case]
        if (outcome != "review" || review == null) return outcome
        return if (review.valid && review.preservesMeaning) "pass" else "fail"
    }

    private val definite = setOf("pass", "fail", "review")

    private fun overall(
        set: CaseSet,
        byCase: Map<String, List<Result>>,
        reviews: Map<String, Review>,
        line: (String) -> Unit,
    ) {
        val ids = (set.cases.map { it.id } + set.scripts.map { it.id }).filter { it in byCase }
        val outcomes = ids.map { reviewed(it, byCase.getValue(it), reviews) }
        val firstTry = ids.filter { outcomeOf(byCase.getValue(it)) == "pass" && byCase.getValue(it).all { r -> r.attempts <= 1 } }
        line("## Overall")
        line("")
        line("| Measure | Value |")
        line("|---|---|")
        line("| Passed | ${Share(outcomes.count { it == "pass" }, outcomes.size)} |")
        line("| Passed on the first attempt | ${Share(firstTry.size, outcomes.size)} |")
        line("| Passed among definite answers | ${Share(outcomes.count { it == "pass" }, outcomes.count { it in definite })} |")
        line("| Abstained (said it was unsure) | ${outcomes.count { it == "abstain" }} |")
        line("| Record still invalid after one retry | ${outcomes.count { it == "invalid" }} |")
        line("| Run errors | ${outcomes.count { it == "error" }} |")
        line("")
    }

    private fun categories(
        set: CaseSet,
        byCase: Map<String, List<Result>>,
        reviews: Map<String, Review>,
        line: (String) -> Unit,
    ) {
        val tagged = set.cases.filter { it.tag != null && it.id in byCase }
        if (tagged.isEmpty()) return
        fun table(title: String, key: (Case) -> String) {
            line("### $title")
            line("")
            line("| $title | Cases | Passed | Among definite answers | Abstained |")
            line("|---|---|---|---|---|")
            for ((name, list) in tagged.groupBy(key).entries.sortedBy { it.key }) {
                val outcomes = list.map { reviewed(it.id, byCase.getValue(it.id), reviews) }
                val passed = outcomes.count { it == "pass" }
                line("| $name | ${list.size} | ${Share(passed, list.size)} | ${Share(passed, outcomes.count { it in definite })} | ${outcomes.count { it == "abstain" }} |")
            }
            line("")
        }
        line("## Results by category")
        line("")
        table("Category") { it.tag!!.substringBefore("/") }
        if (tagged.any { "/" in it.tag!! }) table("Estimated level") { it.tag!!.substringAfter("/", "unlabelled") }
    }

    private fun gates(
        results: List<Result>,
        byCase: Map<String, List<Result>>,
        cases: Map<String, Case>,
        reviews: Map<String, Review>,
        line: (String) -> Unit,
    ) {
        val checks = results.filter { it.attempts > 0 && it.firstAttemptValid != null }
        val single = byCase.entries.mapNotNull { (id, steps) -> cases[id]?.let { it to steps.first() } }
        val judged = single.filter { (_, r) -> r.correctionRequired != null }
        val acceptable = judged.filter { (c, _) -> c.expect == Expect.NoChange || (c.expect as? Expect.Usage)?.correct == true }
        val faulty = judged.filter { (c, _) -> c.expect is Expect.Correction }
        val corrections = faulty.filter { (_, r) -> r.correctionRequired == true }
        val usage = single.filter { (c, r) -> c.expect is Expect.Usage && r.outcome != "error" }

        line("## Release gates")
        line("")
        line("| Gate | Aim | Measured |")
        line("|---|---|---|")
        line("| Structured record valid on the first attempt | ≥ 99% | ${Share(checks.count { it.firstAttemptValid == true }, checks.size)} |")
        line("| Structured record valid after one retry | — | ${Share(checks.count { it.outcome != "invalid" }, checks.size)} |")
        line("| Target-word usage judged correctly | ≥ 90% | ${Share(usage.count { it.second.outcome == "pass" }, usage.size)} |")
        line("| Mandatory corrections of acceptable text | ≤ 5% | ${Share(acceptable.count { it.second.correctionRequired == true }, acceptable.size)} |")
        val matched = corrections.count { it.second.outcome == "pass" }
        val others = corrections.filter { it.second.outcome != "pass" }.map { it.first.id }
        val unreviewed = others.count { it !in reviews }
        val meaning = if (unreviewed > 0) {
            "Not established: $matched match a reference; $unreviewed others not yet reviewed"
        } else {
            val kept = matched + others.count { reviews.getValue(it).preservesMeaning }
            "${Share(kept, corrections.size)} (matching a reference, or confirmed by AI-assisted review)"
        }
        line("| Meaning preserved in corrections | ≥ 95% | $meaning |")
        line("")
        if (others.isNotEmpty() && unreviewed == 0) {
            val valid = matched + others.count { reviews.getValue(it).let { r -> r.valid && r.preservesMeaning } }
            line("- Corrections that are right (reference or review): ${Share(valid, corrections.size)}")
        }
        line("- Errors missed (no correction on a faulty text): ${Share(faulty.count { it.second.correctionRequired == false }, faulty.size)}")
        line("- Corrections that match a reference exactly: ${Share(corrections.count { it.second.outcome == "pass" }, corrections.size)}")
        line("- Abstentions: ${single.count { it.second.outcome == "abstain" }}")
        line("")
    }

    private fun errorTypes(byCase: Map<String, List<Result>>, cases: Map<String, Case>, line: (String) -> Unit) {
        val typed = cases.values.filter { it.bucket == "errors" && it.id in byCase }.groupBy { it.tag }
        if (typed.isEmpty()) return
        line("## Grammatical errors by type")
        line("")
        line("| Type | Detected | Matching a reference |")
        line("|---|---|---|")
        for ((type, list) in typed.entries.sortedBy { it.key }) {
            val rows = list.map { byCase.getValue(it.id).first() }
            line("| $type | ${Share(rows.count { it.correctionRequired == true }, rows.size)} | ${Share(rows.count { it.outcome == "pass" }, rows.size)} |")
        }
        line("")
    }

    private fun length(results: List<Result>, line: (String) -> Unit) {
        val replies = results.filter { it.correctionRequired == null && it.shown.isNotEmpty() && it.attempts > 0 }
        if (replies.isEmpty()) return
        val words = replies.map { Checks.words(it.shown) }.sorted()
        line("## Length of replies")
        line("")
        line("- Words: median ${words[words.size / 2]}, 90th percentile ${words[(words.size * 9) / 10]}")
        line("- Three sentences or fewer: ${Share(replies.count { Checks.sentences(it.shown).size <= 3 }, replies.size)}")
        line("- Apparently cut off by the output cap: ${Share(replies.count { Checks.cutOff(it.shown) }, replies.size)}")
        line("")
    }

    private fun timing(results: List<Result>, line: (String) -> Unit) {
        fun row(name: String, rows: List<Result>): String? {
            val first = rows.mapNotNull { it.firstTokenMs }.sorted()
            val total = rows.map { it.totalMs }.sorted()
            if (total.isEmpty() || first.isEmpty()) return null
            fun at(list: List<Long>, q: Double) = list[((list.size - 1) * q).roundToInt()]
            return "| $name | ${rows.size} | ${at(first, 0.5)} | ${at(first, 0.9)} | ${at(total, 0.5)} | ${at(total, 0.9)} |"
        }
        val model = results.filter { it.attempts > 0 }
        line("## Time per request (desktop, milliseconds)")
        line("")
        line("| Kind | n | First token median | p90 | Total median | p90 |")
        line("|---|---|---|---|---|---|")
        row("Replies", model.filter { it.correctionRequired == null && it.firstAttemptValid == null })?.let(line)
        row("Checks", model.filter { it.firstAttemptValid != null })?.let(line)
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
                val step = if (r.step > 0) " turn ${r.step + 1}" else ""
                line("- **${r.case}$step** (${r.outcome}: ${r.detail}) — ${escape(r.input, 160)} → ${escape(r.shown, 240)}")
            }
        }
    }

    private fun escape(text: String, limit: Int): String {
        val flat = text.replace(Regex("\\s+"), " ").trim()
        val cut = if (flat.length > limit) flat.take(limit) + "…" else flat
        return "“" + cut.replace("|", "\\|").replace("<", "&lt;") + "”"
    }
}
