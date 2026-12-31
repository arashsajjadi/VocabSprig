package eval

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** What a case expects. Only objective properties; everything else is left to human review. */
sealed interface Expect {
    /** A change is required; any of [accepted] is right. */
    data class Correction(val accepted: List<String>) : Expect

    /** Acceptable as written, so a mandatory correction is a false one. */
    data object NoChange : Expect

    data class Usage(val correct: Boolean) : Expect

    /** Ideas a reply must express (groups split by ";", alternatives by "|") and a pattern it must not match. */
    data class Ideas(val groups: String, val never: String? = null) : Expect

    /** The right form appears, and before the wrong one if that appears at all. */
    data class First(val right: String, val wrong: String) : Expect

    data class Practice(val targets: List<String>) : Expect
}

/** One typed message or sentence, optionally in the thread of a catalogue word; [tag] groups it in reports. */
data class Case(
    val id: String,
    val bucket: String,
    val input: String,
    val expect: Expect,
    val word: String? = null,
    val tag: String? = null,
)

/** A multi-turn thread; it counts as one case in its bucket and passes only if every checked turn does. */
@Serializable
data class Script(val id: String, val bucket: String, val word: String? = null, val turns: List<Step>)

@Serializable
data class Step(
    val learner: String? = null,
    /** The instruction the message must be routed to. */
    val task: String? = null,
    val say: String? = null,
    val never: String? = null,
    /** The reply must not repeat an earlier one. */
    val fresh: Boolean = false,
    val practice: List<String>? = null,
    /** "correct", "fix" or "missing" for a sentence checked against the thread's word. */
    val judge: String? = null,
    /** Frees the model before the next turn. */
    val unload: Boolean = false,
    /** Starts another thread, optionally about another word. */
    val newThread: Boolean = false,
    val word: String? = null,
)

val BUCKETS = listOf(
    "questions", "valid", "errors", "usage", "contrasts", "collocations", "practice", "regional", "paragraphs",
    "ambiguous",
)

/**
 * The cases of one split. With a [limit], the frozen smoke subset: the first cases of each task and the
 * mandatory thread. With a [sample], that many cases of each task spread evenly through its file, for
 * screening. A "## tag: name/level" line labels the cases below it; levels are estimates.
 */
class CaseSet(
    private val directory: File,
    private val limit: Int = Int.MAX_VALUE,
    sample: Map<String, Int>? = null,
    private val prefix: String = "",
) {
    val scripts: List<Script> = File(directory, "threads.json").takeIf(File::isFile)
        ?.let { Json.decodeFromString<List<Script>>(it.readText()) }
        .orEmpty()
        .let { if (limit == Int.MAX_VALUE && sample == null) it else it.take(1) }

    val cases: List<Case> = BUCKETS.flatMap { bucket ->
        val all = rows(bucket).mapIndexed { index, (row, tag) ->
            val case = parse(bucket, index, row, tag)
            if (tag == null) case else case.copy(tag = tag)
        }
        sample?.let { spread(all, it[bucket] ?: 0) } ?: all.take(limit)
    }

    fun count(bucket: String): Int = cases.count { it.bucket == bucket } + scripts.count { it.bucket == bucket }

    private fun <T> spread(list: List<T>, n: Int): List<T> = if (list.size <= n) list else List(n) { list[it * list.size / n] }

    private fun rows(bucket: String): List<Pair<List<String>, String?>> {
        var tag: String? = null
        return File(directory, "$bucket.txt").takeIf(File::isFile)?.readLines().orEmpty().mapNotNull { line ->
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
            "questions" -> {
                need(2)
                Case(id, bucket, row[0], check(id, row[1]))
            }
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
            "contrasts" -> {
                need(4)
                Case(id, bucket, row[0], Expect.Ideas("${row[1]};${row[2]};${row[3]}"))
            }
            "collocations" -> {
                need(2)
                Case(id, bucket, row[0], Expect.Ideas(row[1]))
            }
            "practice" -> {
                need(2)
                Case(id, bucket, row[1], Expect.Practice(listOf(row[0])), word = row[0])
            }
            "paragraphs" -> paragraph(id, row)
            "ambiguous" -> ambiguous(id, row)
            else -> error("Unknown bucket $bucket")
        }
    }

    private companion object {
        const val TAG = "## tag:"
    }

    private fun check(id: String, text: String): Expect = when {
        text.startsWith("first:") -> text.removePrefix("first:").split("|").let {
            require(it.size == 2) { "$id: first: needs a right and a wrong form" }
            Expect.First(it[0], it[1])
        }
        text.startsWith("all:") -> Expect.Ideas(text.removePrefix("all:"))
        else -> error("$id: unknown check $text")
    }

    /** A clean paragraph, or one with a single faulty sentence whose fixes are accepted alone or in place. */
    private fun paragraph(id: String, row: List<String>): Case {
        if (row.size == 2 && row[1] == "NONE") return Case(id, "paragraphs", row[0], Expect.NoChange)
        require(row.size == 3 && row[1] in row[0]) { "$id: the faulty sentence must be part of the paragraph" }
        val fixes = row[2].split("|")
        return Case(id, "paragraphs", row[0], Expect.Correction(fixes + fixes.map { row[0].replace(row[1], it) }))
    }

    private fun ambiguous(id: String, row: List<String>): Case {
        val kind = row[1]
        val expect = when {
            kind.startsWith("fix:") -> Expect.Correction(kind.removePrefix("fix:").split("|"))
            kind == "ok" -> Expect.NoChange
            kind.startsWith("say:") -> Expect.Ideas(kind.removePrefix("say:"))
            kind.startsWith("never:") -> Expect.Ideas(
                row.getOrNull(2)?.removePrefix("say:") ?: "-",
                never = kind.removePrefix("never:"),
            )
            else -> error("$id: unknown expectation $kind")
        }
        return Case(id, "ambiguous", row[0], expect)
    }
}
