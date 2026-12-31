package com.arashsajjadi.vocabsprig.data.sources

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.Locale

enum class ListFormat { CSV, TEXT }

/** One usable row of a list, before matching. [line] is where it starts in the file. */
data class ListRow(
    val line: Int,
    val term: String,
    val pos: String?,
    val hint: String?,
    val source: String?,
    val chapter: String?,
    /** Position in the original source. */
    val position: Int,
    /** Something the learner should know about how this row was read. */
    val note: String? = null,
)

/** A row that cannot be imported as written, with the reason. */
data class InvalidRow(val line: Int, val text: String, val reason: String, val position: Int)

data class ParsedList(val rows: List<ListRow>, val invalid: List<InvalidRow>) {
    val size: Int get() = rows.size + invalid.size
}

/** The file as a whole cannot be read; nothing is imported. */
class ListRejected(message: String, val line: Int? = null) :
    Exception(if (line == null) message else "Line $line: $message")

/**
 * Reads pasted text, TXT and CSV word lists: UTF-8 with or without a byte-order mark, quoted CSV fields,
 * an optional header row, and errors reported for the line they are on. Nothing in a list is executed or
 * rendered as markup.
 */
object WordLists {

    fun parse(bytes: ByteArray, format: ListFormat, policy: FormatPolicy = FormatPolicy()): ParsedList {
        if (bytes.size > policy.maxListBytes) {
            throw ListRejected("The list is larger than ${policy.maxListBytes / 1024} KB. Split it into smaller lists.")
        }
        val text = decode(bytes)
        val records = if (format == ListFormat.CSV) csv(text) else lines(text)
        return read(records, format, policy)
    }

    /** Pasted text is CSV only when its first line is clearly a header row. */
    fun formatOfPaste(text: String): ListFormat {
        val first = text.lineSequence().firstOrNull { it.isNotBlank() } ?: return ListFormat.TEXT
        val cells = first.split(delimiterOf(first)).map { it.trim().trim('"') }
        return if (cells.size > 1 && isHeader(cells)) ListFormat.CSV else ListFormat.TEXT
    }

    fun formatOfName(name: String): ListFormat? = when (name.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
        "csv", "tsv" -> ListFormat.CSV
        "txt", "text", "" -> ListFormat.TEXT
        else -> null
    }

    private fun decode(bytes: ByteArray): String {
        if (bytes.size >= 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte() && bytes.getOrElse(2) { 0 } < 32) {
            throw ListRejected("This is a spreadsheet or archive file. Save it as CSV or plain text first.")
        }
        if (bytes.any { it == 0.toByte() }) throw ListRejected("This is not a plain text file. Save it as UTF-8 text.")
        val text = try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (e: CharacterCodingException) {
            throw ListRejected("The file is not valid UTF-8. Save it with UTF-8 encoding.", badLine(bytes))
        }
        return text.removePrefix("\uFEFF")
    }

    private fun badLine(bytes: ByteArray): Int {
        var line = 1
        var start = 0
        for (i in bytes.indices) {
            if (bytes[i] == '\n'.code.toByte()) {
                if (!valid(bytes, start, i)) return line
                line++
                start = i + 1
            }
        }
        return line
    }

    private fun valid(bytes: ByteArray, from: Int, to: Int): Boolean = try {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes, from, to - from))
        true
    } catch (e: CharacterCodingException) {
        false
    }

    private class Record(val line: Int, val cells: List<String>, val raw: String, val error: String? = null)

    /**
     * One word per line, with a meaning after a tab or a spaced dash. Commas separate the meaning only when
     * nearly every line has exactly one; otherwise a comma line is reported rather than guessed.
     */
    private fun lines(text: String): List<Record> {
        val kept = text.split('\n').mapIndexed { index, raw -> index + 1 to raw.removeSuffix("\r") }
            .filter { (_, line) -> line.isNotBlank() && !line.trimStart().startsWith("#") }
        fun separated(line: String) = '\t' in line || SPACED_SEPARATOR.containsMatchIn(line)
        fun commas(line: String) = line.count { it == ',' || it == ';' }
        val paired = kept.size > 1 && kept.count { (_, l) -> !separated(l) && commas(l) == 1 } * 5 >= kept.size * 4
        return kept.map { (number, line) ->
            val cells = when {
                '\t' in line -> line.split('\t')
                SPACED_SEPARATOR.containsMatchIn(line) -> SPACED_SEPARATOR.split(line, limit = 2)
                paired && commas(line) == 1 -> line.split(',', ';')
                else -> listOf(line)
            }
            val error = COMMA_ADVICE.takeIf { cells.size == 1 && commas(line) > 0 }
            Record(number, cells, line, error)
        }
    }

    private fun delimiterOf(line: String): Char {
        var quoted = false
        val counts = mutableMapOf(',' to 0, ';' to 0, '\t' to 0)
        for (c in line) {
            if (c == '"') quoted = !quoted
            if (!quoted) counts[c]?.let { counts[c] = it + 1 }
        }
        return counts.entries.maxBy { it.value }.takeIf { it.value > 0 }?.key ?: ','
    }

    /** RFC 4180: quoted fields may hold delimiters, line breaks and doubled quotes. */
    private fun csv(text: String): List<Record> {
        val delimiter = delimiterOf(text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty())
        val records = mutableListOf<Record>()
        val cells = mutableListOf<String>()
        val cell = StringBuilder()
        var i = 0
        var line = 1
        var startLine = 1
        var startIndex = 0
        var error: String? = null
        fun endRecord(end: Int) {
            cells += cell.toString()
            cell.clear()
            val raw = text.substring(startIndex, end).trimEnd('\r', '\n')
            if (cells.any { it.isNotBlank() } || error != null) records += Record(startLine, cells.toList(), raw, error)
            cells.clear()
            error = null
        }
        while (i < text.length) {
            val c = text[i]
            if (c == '"' && cell.isBlank()) {
                cell.clear()
                val quoteLine = line
                i++
                while (true) {
                    if (i >= text.length) throw ListRejected("A quoted field is never closed.", quoteLine)
                    val q = text[i]
                    if (q == '"') {
                        if (i + 1 < text.length && text[i + 1] == '"') {
                            cell.append('"')
                            i += 2
                            continue
                        }
                        i++
                        break
                    }
                    if (q == '\n') line++
                    cell.append(q)
                    i++
                }
                while (i < text.length && text[i] != delimiter && text[i] != '\n') {
                    if (!text[i].isWhitespace()) error = "has text after a closing quote"
                    i++
                }
                continue
            }
            when (c) {
                delimiter -> {
                    cells += cell.toString()
                    cell.clear()
                }
                '\n' -> {
                    endRecord(i)
                    line++
                    startLine = line
                    startIndex = i + 1
                }
                '\r' -> Unit
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || cells.isNotEmpty() || error != null) endRecord(text.length)
        return records
    }

    private fun read(records: List<Record>, format: ListFormat, policy: FormatPolicy): ParsedList {
        val header = records.firstOrNull()?.takeIf { format == ListFormat.CSV && isHeader(it.cells) }
        val columns = header?.cells?.map { columnOf(it) }
        val data = if (header == null) records else records.drop(1)
        if (data.size > policy.maxListRows) {
            throw ListRejected("The list has more than ${policy.maxListRows} rows. Split it into smaller lists.")
        }
        val rows = mutableListOf<ListRow>()
        val invalid = mutableListOf<InvalidRow>()
        data.forEachIndexed { index, record ->
            val values = if (columns == null) positional(record.cells) else named(columns, record.cells)
            val reason = record.error ?: problem(values, policy)
            if (reason != null) {
                invalid += InvalidRow(record.line, record.raw.take(160), reason, values.order ?: (index + 1))
            } else {
                rows += ListRow(
                    line = record.line,
                    term = values.term,
                    pos = values.pos,
                    hint = values.hint,
                    source = values.source,
                    chapter = values.chapter,
                    position = values.order ?: (index + 1),
                    note = values.note,
                )
            }
        }
        if (rows.isEmpty() && invalid.isEmpty()) throw ListRejected("The list is empty.")
        return ParsedList(rows, invalid)
    }

    private data class Values(
        val term: String,
        val pos: String? = null,
        val hint: String? = null,
        val source: String? = null,
        val chapter: String? = null,
        val order: Int? = null,
        val note: String? = null,
    )

    private enum class Column { TERM, POS, HINT, SOURCE, CHAPTER, ORDER, OTHER }

    private fun columnOf(name: String): Column = when (name.trim().lowercase(Locale.ROOT)) {
        in TERM_HEADERS -> Column.TERM
        "pos", "part of speech", "part_of_speech", "type", "class" -> Column.POS
        "hint", "sense", "sense hint", "meaning", "gloss", "definition", "translation", "note" -> Column.HINT
        "source", "book", "list" -> Column.SOURCE
        "chapter", "unit", "lesson", "section" -> Column.CHAPTER
        "order", "position", "number", "no", "no.", "#", "rank", "index" -> Column.ORDER
        else -> Column.OTHER
    }

    /** A header names the word column and at least one more known column, or is just "word". */
    private fun isHeader(cells: List<String>): Boolean {
        val names = cells.map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }
        if (names.none { it in TERM_HEADERS }) return false
        if (names.size == 1) return names.single() in SINGLE_HEADERS
        return names.count { columnOf(it) != Column.OTHER || it in OTHER_HEADERS } >= 2
    }

    private fun named(columns: List<Column>, cells: List<String>): Values {
        fun value(column: Column) = columns.indexOf(column).takeIf { it >= 0 }
            ?.let { cells.getOrNull(it) }?.let(Terms::clean)?.takeIf { it.isNotEmpty() }
        val (term, inline) = splitPos(value(Column.TERM).orEmpty())
        val rawPos = value(Column.POS)
        val pos = rawPos?.let(::posOf)
        return Values(
            term = term,
            pos = pos ?: inline,
            hint = value(Column.HINT),
            source = value(Column.SOURCE),
            chapter = value(Column.CHAPTER),
            order = value(Column.ORDER)?.trimEnd('.', ')')?.toIntOrNull()?.takeIf { it >= 0 },
            note = rawPos?.takeIf { pos == null }?.let { "Unknown part of speech “${it.take(20)}” was ignored." },
        )
    }

    /** Without a header: an optional number, the word, then an optional part of speech and meaning. */
    private fun positional(cells: List<String>): Values {
        var values = cells.map(Terms::clean)
        var order: Int? = null
        if (values.size > 1 && NUMBER.matches(values[0])) {
            order = values[0].trimEnd('.', ')').toIntOrNull()
            values = values.drop(1)
        }
        var first = values.firstOrNull().orEmpty()
        NUMBERED.find(first)?.let {
            order = order ?: it.groupValues[1].toIntOrNull()
            first = first.substring(it.range.last + 1)
        }
        val (term, inline) = splitPos(first)
        var rest = values.drop(1).filter { it.isNotEmpty() }
        val pos = rest.firstOrNull()?.let(::posOf)
        if (pos != null) rest = rest.drop(1)
        return Values(term = term, pos = pos ?: inline, hint = rest.joinToString("; ").ifEmpty { null }, order = order)
    }

    /** "abandon (v.)" carries its part of speech. */
    private fun splitPos(term: String): Pair<String, String?> {
        val match = BRACKETED.matchEntire(term.trim()) ?: return term.trim() to null
        val pos = posOf(match.groupValues[2]) ?: return term.trim() to null
        return match.groupValues[1].trim() to pos
    }

    /** Maps abbreviations such as "v." to the names senses use; null when unrecognised. */
    fun posOf(value: String): String? = POS[value.trim().lowercase(Locale.ROOT).trimEnd('.').replace(". ", " ")]

    /** Why a term and meaning cannot be used, for rows the learner edits in the preview. */
    fun problem(term: String, hint: String?, policy: FormatPolicy = FormatPolicy()): String? =
        problem(Values(term = term, hint = hint), policy)

    private fun problem(values: Values, policy: FormatPolicy): String? {
        val term = values.term
        return when {
            term.isEmpty() -> "has no word"
            term.length > policy.maxTermChars -> "is longer than ${policy.maxTermChars} characters"
            term.any { Character.isISOControl(it) } -> "has a control character"
            term.none { it.isLetter() } -> "has no letters"
            MARKUP.containsMatchIn(term) || MARKUP.containsMatchIn(values.hint.orEmpty()) -> "contains HTML or script"
            term.startsWith("=") -> "looks like a spreadsheet formula"
            term.split(' ').size > MAX_TERM_WORDS -> "looks like a sentence rather than a word or phrase"
            (values.hint?.length ?: 0) > policy.maxHintChars -> "has a meaning longer than ${policy.maxHintChars} characters"
            (values.source?.length ?: 0) > 120 || (values.chapter?.length ?: 0) > 120 -> "has a source or chapter that is too long"
            else -> null
        }
    }

    private const val MAX_TERM_WORDS = 12
    private const val COMMA_ADVICE = "has a comma: write one word per line, or put the meaning after a tab"
    private val SINGLE_HEADERS = setOf("word", "words", "headword", "term", "vocabulary")
    private val OTHER_HEADERS = setOf("example", "examples", "sentence", "level", "page")
    private val TERM_HEADERS = setOf("word", "words", "term", "phrase", "headword", "lemma", "vocabulary", "item", "expression")
    private val SPACED_SEPARATOR = Regex("\\s+[-–—=]\\s+")
    private val NUMBER = Regex("\\d{1,6}[.)]?")
    private val NUMBERED = Regex("^(\\d{1,5})\\s*[.)\\]:]\\s*(?=\\p{L})")
    private val BRACKETED = Regex("(.*?[^\\s(])\\s*\\(([A-Za-z. ]{1,20})\\)")
    private val MARKUP = Regex("</?[A-Za-z][^<>]{0,200}>|<!--|javascript:", RegexOption.IGNORE_CASE)
    private val POS = mapOf(
        "n" to "noun", "noun" to "noun",
        "v" to "verb", "verb" to "verb", "vt" to "verb", "vi" to "verb", "modal" to "verb", "modal verb" to "verb",
        "adj" to "adjective", "adjective" to "adjective",
        "adv" to "adverb", "adverb" to "adverb",
        "prep" to "preposition", "preposition" to "preposition",
        "conj" to "conjunction", "conjunction" to "conjunction",
        "pron" to "pronoun", "pronoun" to "pronoun",
        "det" to "determiner", "determiner" to "determiner",
        "interj" to "interjection", "interjection" to "interjection", "exclamation" to "interjection",
        "phr" to "phrase", "phrase" to "phrase",
        "phr v" to "phrasal verb", "phrasal verb" to "phrasal verb", "pv" to "phrasal verb",
        "idiom" to "idiom", "expr" to "expression", "expression" to "expression",
    )
}
