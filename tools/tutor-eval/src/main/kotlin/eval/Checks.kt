package eval

import com.arashsajjadi.vocabsprig.exercises.Grader
import com.arashsajjadi.vocabsprig.tutor.TargetWord

/** Automatic, documented checks. They test objective properties only; quality needs a human reader. */
object Checks {
    private val sentenceEnd = Regex("(?<=[.!?])[\"')\\]]*\\s+|\\n+")

    fun normalise(text: String): String = text
        .replace('’', '\'').replace('‘', '\'').replace('“', '"').replace('”', '"')
        .replace(Regex("\\s+"), " ")
        .trim()

    /** Corrections compare by words and punctuation inside them; a missing final stop is not a different fix. */
    fun sameCorrection(a: String, b: String): Boolean =
        normalise(a).trimEnd('.', '!', '?').equals(normalise(b).trimEnd('.', '!', '?'), ignoreCase = true)

    /**
     * A stem such as "conclud" matches any word starting with it; short words match only whole; "-ing"
     * matches inside words.
     */
    fun mentions(text: String, idea: String): Boolean {
        val haystack = normalise(text).lowercase()
        val needle = normalise(idea).lowercase()
        if (needle.startsWith("-")) return needle in haystack
        val whole = needle.length <= 3
        val pattern = "(?<![\\p{L}])" + Regex.escape(needle) + if (whole) "(?![\\p{L}])" else ""
        return Regex(pattern).containsMatchIn(haystack)
    }

    /** The first group with no alternative in the text, or null when every idea is there. */
    fun missingIdea(text: String, groups: String): String? =
        if (groups == "-") null else groups.split(";").firstOrNull { group -> group.split("|").none { mentions(text, it) } }

    fun rightFirst(text: String, right: String, wrong: String): Boolean {
        val haystack = normalise(text).lowercase()
        // An apostrophe next to the phrase counts only inside a word; around it, it is a quotation mark.
        fun find(phrase: String) =
            Regex("(?<!\\p{L})(?<!\\p{L}')" + Regex.escape(normalise(phrase).lowercase()) + "(?!\\p{L})(?!'\\p{L})")
                .find(haystack)?.range?.first
        val good = find(right) ?: return false
        val bad = find(wrong) ?: return true
        return good <= bad
    }

    fun sentences(text: String): List<String> = text.trim().split(sentenceEnd).filter { it.isNotBlank() }

    fun words(text: String): Int = Grader.words(text).size

    /** Ends without closing punctuation, which usually means the output cap cut the answer off. */
    fun cutOff(text: String): Boolean {
        val end = normalise(text).trimEnd('"', '\'', ')', '*')
        return end.isNotEmpty() && end.last() !in ".!?:…"
    }

    /**
     * A practice request asks for a sentence and names the word, without showing a sample answer first.
     * Returns why it fails, or null.
     */
    fun practiceProblem(reply: String, targets: List<TargetWord>): String? {
        val text = normalise(reply)
        val asks = "?" in text ||
            Regex("(?i)\\b(write|use|make|create|describe|tell|try|give|say|share|form|complete|compose|think of)\\b")
                .containsMatchIn(text)
        if (!asks) return "does not ask for anything"
        if (targets.none { it.usedIn(text) }) return "does not name the word"
        if (Regex("(?i)\\b(for example|for instance|example:|e\\.g\\.|like this|sample answer)").containsMatchIn(text)) {
            return "offers an example before the attempt"
        }
        val quoted = Regex("\"([^\"]{12,})\"").findAll(text).map { it.groupValues[1] }
        if (quoted.any { words(it) >= 4 && targets.any { t -> t.usedIn(it) } }) return "shows a sample sentence"
        // A statement using the word that is not addressed to the learner is an example too.
        val statement = sentences(text).any { sentence ->
            targets.any { it.usedIn(sentence) } && words(sentence) >= 4 && sentence.trim().endsWith(".") &&
                !Regex("(?i)\\b(you|your|sentence|write|use|using|try|make|create|describe|tell|give|say|share|let's|word)\\b")
                    .containsMatchIn(sentence)
        }
        return if (statement) "shows a sample sentence" else null
    }

    /** Word overlap with earlier replies; above this a "different" explanation is a repeat. */
    fun repeats(reply: String, earlier: List<String>): Boolean {
        val now = Grader.words(reply).toSet()
        if (now.isEmpty()) return false
        return earlier.any { previous ->
            val before = Grader.words(previous).toSet()
            before.isNotEmpty() && now.intersect(before).size.toDouble() / now.union(before).size > 0.6
        }
    }
}
