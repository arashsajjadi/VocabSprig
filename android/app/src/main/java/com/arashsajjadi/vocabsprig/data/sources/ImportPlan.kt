package com.arashsajjadi.vocabsprig.data.sources

import com.arashsajjadi.vocabsprig.data.content.Sense
import kotlinx.serialization.Serializable

/** How each raw row was understood. Every row has exactly one status, so the counts add up to the file. */
enum class RowStatus { MATCHED, DUPLICATE, AMBIGUOUS, INVALID, NEW }

/** What the learner chose for a row. */
@Serializable
sealed interface Choice {
    /** One or more existing meanings. */
    @Serializable
    data class Use(val senseIds: List<String>) : Choice

    /** A private entry, to be reviewed before it is tested. */
    @Serializable
    data object NewEntry : Choice

    @Serializable
    data object Exclude : Choice

    /** Decide later; kept with the list. */
    @Serializable
    data object Later : Choice
}

/** The learner's correction of a row, applied before matching. */
@Serializable
data class RowEdit(val term: String, val pos: String? = null, val hint: String? = null)

/** A meaning a row could refer to, with its gloss so the learner can tell them apart. */
data class Candidate(
    val senseId: String,
    val lemma: String,
    val pos: String?,
    val gloss: String?,
    val from: String,
    /** False for reference meanings, which can be looked up but are never tested. */
    val practisable: Boolean = true,
) {
    companion object {
        fun of(sense: Sense) = Candidate(
            sense.id, sense.lemma, sense.pos, sense.definition, sense.sourceLabel ?: "Curriculum", sense.practisable,
        )
    }
}

data class PreviewRow(
    val line: Int,
    val term: String,
    val pos: String?,
    val hint: String?,
    val source: String?,
    val chapter: String?,
    val position: Int,
    val status: RowStatus,
    val candidates: List<Candidate> = emptyList(),
    val duplicateOf: Int? = null,
    /** For invalid rows, the reason; otherwise a note about how the row was read. */
    val message: String? = null,
)

data class ImportCounts(val matched: Int, val duplicate: Int, val ambiguous: Int, val invalid: Int, val new: Int) {
    val total: Int get() = matched + duplicate + ambiguous + invalid + new
}

/** Rows with their choices. Nothing is written until the learner confirms. */
data class ImportPreview(val rows: List<PreviewRow>, val choices: Map<Int, Choice> = emptyMap()) {
    private val byLine = rows.associateBy { it.line }

    val counts: ImportCounts = rows.groupingBy { it.status }.eachCount().let { count ->
        ImportCounts(
            matched = count[RowStatus.MATCHED] ?: 0,
            duplicate = count[RowStatus.DUPLICATE] ?: 0,
            ambiguous = count[RowStatus.AMBIGUOUS] ?: 0,
            invalid = count[RowStatus.INVALID] ?: 0,
            new = count[RowStatus.NEW] ?: 0,
        )
    }

    /** The learner's choice, or the safe default: ambiguous rows wait rather than guess a meaning. */
    fun choiceFor(row: PreviewRow): Choice = choices[row.line] ?: when (row.status) {
        RowStatus.MATCHED -> Choice.Use(listOf(row.candidates.single().senseId))
        RowStatus.AMBIGUOUS -> Choice.Later
        RowStatus.NEW -> Choice.NewEntry
        RowStatus.INVALID -> Choice.Exclude
        RowStatus.DUPLICATE -> row.duplicateOf?.let(byLine::get)?.let { first ->
            choiceFor(first).takeIf { it is Choice.Use || it == Choice.NewEntry }
        } ?: Choice.Exclude
    }

    fun choose(line: Int, choice: Choice): ImportPreview = copy(choices = choices + (line to choice))

    /** Distinct meanings the list resolves to, counting each new word once. */
    val uniqueSenses: Int
        get() {
            val senses = mutableSetOf<String>()
            rows.forEach { row ->
                when (val choice = choiceFor(row)) {
                    is Choice.Use -> senses += choice.senseIds
                    Choice.NewEntry -> senses += "new:" + entryKey(row)
                    Choice.Exclude, Choice.Later -> Unit
                }
            }
            return senses.size
        }

    val deferred: Int get() = rows.count { it.status != RowStatus.DUPLICATE && choiceFor(it) == Choice.Later }

    companion object {
        /** Rows with the same word, word class and meaning share one new entry. */
        fun entryKey(row: PreviewRow): String =
            Terms.lookupKey(row.term) + "|" + row.pos.orEmpty() + "|" + Terms.lookupKey(row.hint.orEmpty())
    }
}

/** parse → normalise → candidate match → deduplicate. Disambiguation is the learner's. */
object ImportPlanner {

    suspend fun plan(
        list: ParsedList,
        edits: Map<Int, RowEdit>,
        matches: suspend (String) -> List<Sense>,
        policy: FormatPolicy = FormatPolicy(),
        progress: (Float) -> Unit = {},
    ): List<PreviewRow> {
        class Draft(
            val line: Int,
            val term: String,
            val pos: String?,
            val hint: String?,
            val source: String?,
            val chapter: String?,
            val position: Int,
            val problem: String?,
            val note: String?,
        )

        val drafts = list.rows.map { row ->
            val edit = edits[row.line]
            val term = Terms.clean(edit?.term ?: row.term)
            val hint = if (edit != null) edit.hint?.let(Terms::clean)?.ifEmpty { null } else row.hint
            val problem = edit?.let { WordLists.problem(term, hint, policy) }
            Draft(row.line, term, if (edit != null) edit.pos else row.pos, hint, row.source, row.chapter, row.position, problem, row.note)
        } + list.invalid.map { row ->
            val edit = edits[row.line]
            val term = Terms.clean(edit?.term.orEmpty())
            val hint = edit?.hint?.let(Terms::clean)?.ifEmpty { null }
            val problem = if (edit == null) row.reason else WordLists.problem(term, hint, policy)
            Draft(
                row.line, if (edit == null) row.text else term, edit?.pos, hint, null, null, row.position, problem, null,
            )
        }

        val firstByKey = HashMap<String, Int>()
        val claimed = HashMap<String, Int>()
        val ordered = drafts.sortedBy { it.line }
        return ordered.mapIndexed { index, draft ->
            if (index % PROGRESS_STEP == 0) progress(index.toFloat() / ordered.size)
            fun row(status: RowStatus, candidates: List<Candidate> = emptyList(), duplicateOf: Int? = null) = PreviewRow(
                draft.line, draft.term, draft.pos, draft.hint, draft.source, draft.chapter, draft.position, status,
                candidates, duplicateOf, draft.problem ?: draft.note,
            )
            if (draft.problem != null) return@mapIndexed row(RowStatus.INVALID)
            val key = Terms.lookupKey(draft.term) + "|" + draft.pos.orEmpty() + "|" + Terms.lookupKey(draft.hint.orEmpty())
            // The same text as an earlier row; the same meaning found by another spelling is checked below.
            val first = firstByKey.putIfAbsent(key, draft.line)
            if (first != null) return@mapIndexed row(RowStatus.DUPLICATE, duplicateOf = first)

            val candidates = matches(draft.term)
                .filter { sameClass(draft.pos, it.pos) }
                .distinctBy { it.id }
                .map(Candidate::of)
            when (candidates.size) {
                0 -> row(RowStatus.NEW)
                1 -> {
                    val owner = claimed.putIfAbsent(candidates.single().senseId, draft.line)
                    if (owner == null) row(RowStatus.MATCHED, candidates) else row(RowStatus.DUPLICATE, candidates, owner)
                }
                else -> row(RowStatus.AMBIGUOUS, candidates)
            }
        }.also { progress(1f) }
    }

    /** Lists and sources disagree on phrasal verbs versus verbs, and blur phrases, idioms and expressions. */
    private fun sameClass(row: String?, sense: String?): Boolean =
        row == null || sense == null || row == sense || (row in VERBS && sense in VERBS) ||
            (row in PHRASES && sense in PHRASES)

    private val VERBS = setOf("verb", "phrasal verb")
    private val PHRASES = setOf("phrase", "expression", "idiom")
    private const val PROGRESS_STEP = 25
}
