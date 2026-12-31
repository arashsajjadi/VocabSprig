package eval

import com.arashsajjadi.vocabsprig.tutor.WordFacts
import java.io.File

/** What the app should tell the learner. Verdicts and corrections are checked; explanations are not. */
sealed interface Expect {
    /** A change is required; any of [accepted] is right. [usedAs] is set when the word class is also wrong. */
    data class Correction(val accepted: List<String>, val usedAs: String? = null) : Expect

    /** Acceptable as written and doing what was asked, so a correction or a mismatch claim is false. */
    data object NoChange : Expect

    /** The practised word used rightly or wrongly. */
    data class Usage(val correct: Boolean) : Expect

    /** Correct English, but the word is used as [usedAs] instead of the class asked for. */
    data class OtherClass(val usedAs: String) : Expect

    /** Correct English, but the word has another meaning than the one asked for. */
    data object OtherMeaning : Expect

    /** Genuinely unclear: a definite correction would be overconfident. */
    data object Unclear : Expect

    /** The word is not in the text; the app says so without the model. */
    data object Missing : Expect
}

/** One sentence or paragraph to check. [facts] or [word] name the practised word; [tag] groups it in reports. */
data class Case(
    val id: String,
    val bucket: String,
    val input: String,
    val expect: Expect,
    val word: String? = null,
    val facts: WordFacts? = null,
    val tag: String? = null,
)

val BUCKETS = listOf("valid", "errors", "usage", "regional", "paragraphs", "ambiguous", "objective")

/**
 * The cases of one split: sentence files in [directory] and the learning-objective file [objective]. With a
 * [limit], the frozen smoke subset: the first cases of each task. With a [sample], that many cases of each task
 * spread evenly through its file, for screening. A "## tag: name/level" line labels the cases below it; levels
 * are estimates.
 */
class CaseSet(
    private val directory: File?,
    private val objective: File? = null,
    limit: Int = Int.MAX_VALUE,
    sample: Map<String, Int>? = null,
    private val prefix: String = "",
) {
    val cases: List<Case> = BUCKETS.flatMap { bucket ->
        val all = rows(bucket).mapIndexed { index, (row, tag) ->
            val case = parse(bucket, index, row, tag)
            if (tag == null) case else case.copy(tag = tag)
        }
        sample?.let { spread(all, it[bucket] ?: 0) } ?: all.take(limit)
    }

    fun count(bucket: String): Int = cases.count { it.bucket == bucket }

    private fun <T> spread(list: List<T>, n: Int): List<T> = if (list.size <= n) list else List(n) { list[it * list.size / n] }

    private fun rows(bucket: String): List<Pair<List<String>, String?>> {
        val file = if (bucket == "objective") objective else directory?.let { File(it, "$bucket.txt") }
        var tag: String? = null
        return file?.takeIf(File::isFile)?.readLines().orEmpty().mapNotNull { line ->
            when {
                line.startsWith(TAG) -> {
                    tag = line.removePrefix(TAG).trim()
                    null
                }
                line.isBlank() || line.startsWith("#") -> null
                else -> line.split(" ~ ") to tag
            }
        }
    }

    private fun parse(bucket: String, index: Int, row: List<String>, section: String?): Case {
        val id = "%s%s-%03d".format(prefix, bucket, index + 1)
        fun need(size: Int) = require(row.size == size) { "$id: expected $size fields, found ${row.size}" }
        return when (bucket) {
            "valid" -> Case(id, bucket, row[0], Expect.NoChange)
            "regional" -> Case(id, bucket, row[0], Expect.NoChange, tag = row.getOrNull(1))
            "errors" -> {
                if (section == null) need(3) else need(2)
                Case(id, bucket, row[0], Expect.Correction(row[1].split("|")), tag = row.getOrNull(2))
            }
            "usage" -> {
                need(3)
                require(row[2] == "correct" || row[2] == "incorrect") { "$id: unknown label ${row[2]}" }
                Case(id, bucket, row[1], Expect.Usage(row[2] == "correct"), word = row[0])
            }
            "paragraphs" -> paragraph(id, row)
            "ambiguous" -> {
                need(2)
                val expect = when {
                    row[1].startsWith("fix:") -> Expect.Correction(row[1].removePrefix("fix:").split("|"))
                    row[1] == "ok" -> Expect.NoChange
                    else -> error("$id: unknown expectation ${row[1]}")
                }
                Case(id, bucket, row[0], expect)
            }
            "objective" -> objective(id, row)
            else -> error("Unknown bucket $bucket")
        }
    }

    /** A clean paragraph, or one with a single faulty sentence whose fixes are accepted alone or in place. */
    private fun paragraph(id: String, row: List<String>): Case {
        if (row.size == 2 && row[1] == "NONE") return Case(id, "paragraphs", row[0], Expect.NoChange)
        require(row.size == 3 && row[1] in row[0]) { "$id: the faulty sentence must be part of the paragraph" }
        val fixes = row[2].split("|")
        return Case(id, "paragraphs", row[0], Expect.Correction(fixes + fixes.map { row[0].replace(row[1], it) }))
    }

    /** "lemma [form, form] ~ pos ~ meaning ~ sentence ~ expectation ~ tags", the last field optional. */
    private fun objective(id: String, row: List<String>): Case {
        require(row.size == 5 || row.size == 6) { "$id: expected 5 or 6 fields, found ${row.size}" }
        val head = requireNotNull(WORD.matchEntire(row[0].trim())) { "$id: unreadable word field" }
        val lemma = head.groupValues[1].trim()
        val forms = head.groupValues[2].split(",", "|").map(String::trim).filter(String::isNotEmpty)
        val (pos, meaning, sentence, expectation) = row.subList(1, 5).map(String::trim)
        val expect = when {
            expectation == "ok" -> Expect.NoChange
            expectation.startsWith("pos:") -> Expect.OtherClass(expectation.removePrefix("pos:"))
            expectation == "sense" -> Expect.OtherMeaning
            expectation.startsWith("fix+pos:") -> {
                val (used, fixes) = expectation.removePrefix("fix+pos:").split(":", limit = 2).also {
                    require(it.size == 2) { "$id: fix+pos needs a class and a correction" }
                }
                Expect.Correction(fixes.split("|"), used)
            }
            expectation.startsWith("fix:") -> Expect.Correction(expectation.removePrefix("fix:").split("|"))
            expectation == "unclear" -> Expect.Unclear
            expectation == "missing" -> Expect.Missing
            else -> error("$id: unknown expectation $expectation")
        }
        val facts = WordFacts(senseId = id, lemma = lemma, pos = pos, meaning = meaning, forms = forms)
        return Case(id, "objective", sentence, expect, word = lemma, facts = facts, tag = row.getOrNull(5)?.trim())
    }

    private companion object {
        const val TAG = "## tag:"
        val WORD = Regex("([^\\[]+?)\\s*(?:\\[([^\\]]*)])?")
    }
}
