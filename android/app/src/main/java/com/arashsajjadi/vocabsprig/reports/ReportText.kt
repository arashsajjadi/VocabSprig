package com.arashsajjadi.vocabsprig.reports

import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.Skill
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** At most three short factual lines and one action. */
data class Summary(val lines: List<String>, val actionLabel: String, val action: ReportAction)

/** Short English templates filled only with figures the report engine counted. */
object ReportText {
    private val short = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    private val long = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

    fun summary(report: Report): Summary = Summary(
        lines = if (report.range == ReportRange.Session && report.window != null) sessionLines(report)
        else listOf(changeLine(report), recallLine(report), focusLine(report)),
        actionLabel = actionLabel(report),
        action = report.action,
    )

    /** A session is judged by the time spent, first answers and new words, not by a delayed rate. */
    private fun sessionLines(report: Report): List<String> {
        val first = report.firstPass
        val answers = if (first.total == 0) "no first answers yet" else "${first.correct} of ${first.total} first answers correct"
        return listOf(
            "${minutes(report.studyMillis)} active · $answers",
            "${count(report.introducedInRange, "new word")} met · ${number(report.movement.newlyQualified)} newly retained",
            focusLine(report),
        )
    }

    fun minutes(millis: Long): String = when {
        millis in 1 until 60_000 -> "under 1 min"
        else -> "${number(((millis + 30_000) / 60_000).toInt())} min"
    }

    fun number(value: Int): String = String.format(Locale.US, "%,d", value)

    fun count(value: Int, noun: String, plural: String = "${noun}s"): String =
        "${number(value)} ${if (value == 1) noun else plural}"

    fun date(day: Long): String = LocalDate.ofEpochDay(day).format(short)

    fun fullDate(day: Long): String = LocalDate.ofEpochDay(day).format(long)

    fun tally(tally: Tally): String = tally.percent?.let {
        "${number(tally.correct)} of ${number(tally.total)} correct ($it%)"
    } ?: NOT_ENOUGH

    const val NOT_ENOUGH = "Not enough answers yet"

    /** Spot checks are few, so a percentage appears only once there are enough of them. */
    fun spotChecks(tally: Tally): String = if (tally.total in 1 until MIN_FOR_SHARE) {
        "${number(tally.correct)} of ${number(tally.total)} correct"
    } else {
        tally(tally)
    }

    private const val MIN_FOR_SHARE = 20

    fun changeLine(report: Report): String {
        val movement = report.movement
        val goal = report.goal?.takeIf { showsGoal(report, it) }
        val head = when (goal?.metric) {
            GoalMetric.RETAINED -> "${number(goal.done)} of ${number(goal.target)} retained"
            GoalMetric.INTRODUCED -> "${number(goal.done)} of ${number(goal.target)} introduced"
            GoalMetric.COLLECTION_COVERAGE -> "${number(goal.done)} of ${number(goal.target)} covered"
            else -> "${number(movement.retainedEnd)} retained"
        }
        val window = report.window ?: return "$head · no session yet"
        val net = goal?.change ?: movement.net
        val change = when {
            net > 0 -> "up ${number(net)}"
            net < 0 -> "down ${number(-net)}"
            else -> "no change"
        }
        val line = "$head · $change ${period(report, window)}"
        // Until a forecast exists, Details explains why; the headline stays plain.
        return goal?.let { outlookWords(it.outlook) }?.let { "$line · outlook: $it" } ?: line
    }

    /** The goal belongs in the headline only when the view is the whole plan, up to now. */
    private fun showsGoal(report: Report, goal: GoalProgress): Boolean {
        if (report.filter.narrowsWords) return false
        if (report.window != null && report.window.toMs <= report.nowMs) return false
        return goal.metric != GoalMetric.COLLECTION_COVERAGE || goal.outlook != Outlook.NotApplicable
    }

    private fun period(report: Report, window: Window): String = when (val range = report.range) {
        ReportRange.Session -> if (window.toMs > report.nowMs) "this session" else "in your last session"
        ReportRange.Today -> "today"
        is ReportRange.Days ->
            if (window.partial) "since you started on ${date(report.historyStartDay ?: window.fromDay)}"
            else "in ${range.count} days"
        ReportRange.AllTime -> "since you started on ${date(window.fromDay)}"
        is ReportRange.Custom -> "from ${date(window.fromDay)} to ${date(window.toDay)}"
    }

    private fun outlookWords(outlook: Outlook): String? = when (outlook) {
        Outlook.NotApplicable -> null
        Outlook.Reached -> "target reached"
        Outlook.PastDeadline -> "past target date"
        is Outlook.TooEarly -> null
        is Outlook.Projected -> when (outlook.status) {
            OutlookStatus.ON_TRACK -> "on track"
            OutlookStatus.POSSIBLE -> "could go either way"
            OutlookStatus.BEHIND -> "behind"
        }
    }

    /** The forecast explained, with its range rounded so it does not look more precise than it is. */
    fun outlookDetail(goal: GoalProgress): String? = when (val outlook = goal.outlook) {
        Outlook.NotApplicable -> null
        Outlook.Reached -> "Your target of ${number(goal.target)} is reached."
        Outlook.PastDeadline -> "The target date has passed."
        is Outlook.TooEarly -> "Too early to forecast. ${outlook.reason}"
        is Outlook.Projected -> {
            val (low, high) = rounded(outlook.low, outlook.high)
            val range = if (low == high) number(low) else "${number(low)} to ${number(high)}"
            val advice = when (outlook.status) {
                OutlookStatus.ON_TRACK -> "The target of ${number(goal.target)} is within reach at this pace."
                OutlookStatus.POSSIBLE -> "The target of ${number(goal.target)} is inside that range but not assured."
                OutlookStatus.BEHIND ->
                    "That is short of ${number(goal.target)}. A later date, a smaller target or more study days would help."
            }
            "At your pace over the last four weeks: about $range by ${fullDate(outlook.byDay)}. $advice"
        }
    }

    private fun rounded(low: Int, high: Int): Pair<Int, Int> =
        if (high < 100) low to high else (low / 10 * 10) to ((high + 9) / 10 * 10)

    fun recallLabel(report: Report): String {
        val skill = report.filter.skill
        return when {
            skill != null -> "${skillName(skill)} after a week"
            report.filter.channel == Channel.RECEPTIVE -> "Recognised after a week"
            else -> "Remembered after a week"
        }
    }

    /** What is still known of words last studied a week or more ago. */
    fun recallLine(report: Report): String = "${recallLabel(report)}: " +
        if (report.headline.total == 0) "nothing checked that long afterwards yet" else tally(report.headline)

    fun focusLine(report: Report): String = when (val focus = report.focus) {
        is Focus.Weak ->
            if (focus.due.isNotEmpty()) "${focus.title} · ${count(focus.due.size, "review")} due"
            else "${focus.title} · ${focus.missed} of ${focus.total} delayed checks missed"
        is Focus.Due -> "${count(focus.prompts.size, "review")} due"
        Focus.Sparse -> "Too few checks yet to pick a weak area"
        Focus.Clear -> "No reviews due"
    }

    fun actionLabel(report: Report): String = when (val action = report.action) {
        is ReportAction.Practise ->
            if (action.senseIds.size == 1) "Practise that one" else "Practise those ${number(action.senseIds.size)}"
        is ReportAction.PracticeTopic ->
            "Start a lesson on ${report.topics.firstOrNull { it.topicId == action.topicId }?.title ?: "this topic"}"
        ReportAction.StartLesson -> "Start a lesson"
        is ReportAction.Resume -> "Continue your lesson"
        ReportAction.SetGoal -> "Set a goal"
    }

    /** The trend in words, for reading aloud and for anyone who prefers text to a chart. */
    fun trendSummary(points: List<TrendPoint>): String {
        if (points.isEmpty()) return "No days with study in this range yet."
        val first = points.first()
        val last = points.last()
        if (points.size == 1) return "${number(last.retained)} retained on ${date(last.day)}."
        val start = "From ${number(first.retained)} on ${date(first.day)} to ${number(last.retained)} on ${date(last.day)}."
        val fall = points.zipWithNext().filter { (a, b) -> b.retained < a.retained }
            .maxByOrNull { (a, b) -> a.retained - b.retained }
        val dip = fall?.let { (a, b) ->
            " Largest fall: ${number(a.retained)} to ${number(b.retained)} on ${date(b.day)}."
        }.orEmpty()
        return "$start$dip"
    }

    /** Why new qualifications and the net change differ. */
    fun movementSentence(movement: Movement): String {
        val parts = buildList {
            if (movement.newlyQualified > 0) {
                val lost = if (movement.newlyQualifiedLost > 0) " (${movement.newlyQualifiedLost} since missed)" else ""
                add("${count(movement.newlyQualified, "word")} newly met every retention check$lost")
            }
            if (movement.earlierMissed > 0) {
                val verb = if (movement.earlierMissed == 1) "was" else "were"
                val back = if (movement.earlierMissedBack > 0) " and ${number(movement.earlierMissedBack)} of them recovered" else ""
                add("${number(movement.earlierMissed)} retained earlier $verb missed$back")
            }
            if (movement.olderRecovered > 0) add("${number(movement.olderRecovered)} missed before this period came back")
        }
        if (parts.isEmpty()) return "Nothing was gained or lost in this period."
        val net = movement.net
        val signed = if (net > 0) "+${number(net)}" else if (net < 0) "−${number(-net)}" else "none"
        return parts.joinToString("; ") + ". Net change: $signed."
    }

    fun skillName(skill: Skill): String = when (skill) {
        Skill.LISTENING -> "Listening"
        Skill.SPELLING -> "Spelling"
        Skill.USAGE -> "Grammar and usage"
        Skill.COLLOCATION -> "Word partners"
        Skill.WORD_FORMATION -> "Word forms"
        Skill.READING -> "Reading"
        Skill.REGISTER -> "Register"
        Skill.PRONUNCIATION -> "Pronunciation"
    }
}
