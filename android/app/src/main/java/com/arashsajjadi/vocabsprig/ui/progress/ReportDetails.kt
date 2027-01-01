package com.arashsajjadi.vocabsprig.ui.progress

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.Skill
import com.arashsajjadi.vocabsprig.reports.Delays
import com.arashsajjadi.vocabsprig.reports.Report
import com.arashsajjadi.vocabsprig.reports.ReportChoice
import com.arashsajjadi.vocabsprig.reports.ReportRange
import com.arashsajjadi.vocabsprig.reports.ReportText
import com.arashsajjadi.vocabsprig.reports.Tally
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.common.ValueRow
import com.arashsajjadi.vocabsprig.ui.common.loadOnResume

/** Below this much study a rate per hour would mostly describe chance. */
private const val EFFICIENCY_MIN_MS = 30L * 60 * 1000

@Composable
fun ReportDetailsScreen(graph: AppGraph, range: ReportRange, choice: ReportChoice, actions: ProgressActions) {
    val report by loadOnResume(range, choice) { graph.reports.report(graph.reports.load(), range, choice) }
    val loaded = report ?: return LoadingState()
    ScreenColumn { ReportDetails(loaded, actions) }
}

/** U20 details: every figure behind the summary, with the count it came from. */
@Composable
fun ColumnScope.ReportDetails(report: Report, actions: ProgressActions) {
    report.planEnd?.let { end ->
        SectionTitle("Your plan has ended")
        ValueRow("Net change since it started", signed(end.netSinceStart))
        ValueRow("New words that lasted", ReportText.number(end.newDurable))
        ValueRow("Known before", ReportText.number(end.previouslyKnown))
        ValueRow("Missed and not yet back", ReportText.number(end.unresolved))
        ValueRow("Reviews due now", ReportText.number(end.dueNow))
        ValueRow("Reviews due in the next 7 days", ReportText.number(end.dueNextWeek))
        SecondaryButton("Set the next plan", actions.setGoal)
    }

    SectionTitle("What changed")
    Text(ReportText.movementSentence(report.movement), style = MaterialTheme.typography.bodyLarge)
    val words = report.words
    ValueRow("Retained now", ReportText.number(words.retained))
    ValueRow("Ever retained", ReportText.number(words.everRetained))
    if (words.retainedProvenNew > 0) {
        ValueRow("Of these, shown to be new before teaching", ReportText.number(words.retainedProvenNew))
    }
    ValueRow("Introduced", ReportText.number(words.introduced))
    ValueRow("Being learned", ReportText.number(words.beingLearned))
    ValueRow("Waiting for recovery", ReportText.number(words.waitingForRecovery))
    ValueRow("Recovered", ReportText.number(words.recovered))
    ValueRow("Difficult, needs a new approach", ReportText.number(words.difficult))
    ValueRow("Known before", ReportText.number(words.knownBefore))
    if (words.pendingChecks > 0) {
        ValueRow("Evidence pending", ReportText.number(words.pendingChecks))
        Secondary("Every check question for these has been seen, so they can't be confirmed as retained yet.")
    }
    if (words.untested > 0) ValueRow("In your goal, not checked yet", ReportText.number(words.untested))
    if (words.retainedDue > 0) ValueRow("Retained, review due now", ReportText.number(words.retainedDue))
    ValueRow("Recalled at least once", ReportText.number(words.productiveUse))
    if (words.ownSentences > 0) ValueRow("Used correctly in your own sentence", ReportText.number(words.ownSentences))
    ValueRow("Recognised at least once", ReportText.number(words.receptiveUse))

    SectionTitle("Delayed recall")
    Delayed(report.recall)
    SectionTitle("Delayed recognition")
    Delayed(report.recognition)
    Secondary(
        "First unaided answers after teaching, grouped by how long the word had not been studied. " +
            "Answers after a hint or reveal, interrupted and disputed items are left out.",
    )

    SectionTitle("Reviews")
    ValueRow("Missed at first review", rate(report.lapses, "missed"))
    ValueRow("Spot checks", ReportText.spotChecks(report.audit))
    Secondary("Counts the first review of each learned word. Spot checks are random weekly samples, counted apart.")
    ValueRow("Due now", ReportText.number(report.due.size))
    ValueRow("Due in the next 7 days", ReportText.number(report.dueNextWeek))

    report.previous?.let { before ->
        SectionTitle("Compared with ${ReportText.date(before.fromDay)} to ${ReportText.date(before.toDay)}")
        ValueRow("Retained change then / now", "${signed(before.net)} / ${signed(report.movement.net)}")
        ValueRow("Remembered after a week, then", ReportText.tally(before.week))
        ValueRow("Remembered after a week, now", ReportText.tally(report.recall.week))
        ValueRow("Study time then / now", "${ReportText.minutes(before.studyMillis)} / ${ReportText.minutes(report.studyMillis)}")
    }

    SectionTitle("Study time")
    ValueRow("Active time", ReportText.minutes(report.studyMillis))
    ValueRow("Days with study", ReportText.number(report.activeDays))
    ValueRow(
        "New words retained per active hour",
        if (report.studyMillis < EFFICIENCY_MIN_MS) ReportText.NOT_ENOUGH
        else "%.1f".format(report.movement.newlyQualified * 3_600_000.0 / report.studyMillis),
    )
    Secondary("A period measure with delayed credit: words retained now were often taught earlier. Not a learning rate.")

    SectionTitle("By topic")
    if (report.topics.isEmpty()) Secondary("Nothing to show yet.")
    report.topics.forEach { topic ->
        Text(topic.title, style = MaterialTheme.typography.titleSmall)
        ValueRow("Remembered after a week", ReportText.tally(topic.week))
        ValueRow("All delayed checks", ReportText.tally(topic.delayed))
        Secondary("${topic.retained} retained of ${topic.introduced} introduced · ${topic.due} due")
    }

    SectionTitle("By skill")
    val (measured, unmeasured) = Skill.entries.partition { (report.skills[it]?.total ?: 0) > 0 }
    measured.forEach { ValueRow(ReportText.skillName(it), ReportText.tally(report.skills.getValue(it))) }
    if (unmeasured.isNotEmpty()) {
        Secondary("Not enough answers yet: ${unmeasured.joinToString { ReportText.skillName(it).lowercase() }}.")
    }
    Secondary("Scored first answers only. Writing and speaking tasks are practice and are not scored.")
    ValueRow("Writing tasks completed", ReportText.number(report.profile.written))
    ValueRow("Speaking tasks completed", ReportText.number(report.profile.spoken))

    VocabularyProfileSection(report, actions)

    if (report.sources.isNotEmpty()) {
        SectionTitle("Sources")
        report.sources.forEach { source ->
            ValueRow(source.title, "${source.retained} retained · ${source.introduced} of ${source.size} met")
        }
    }

    report.goal?.let { goal ->
        SectionTitle("Goal outlook")
        val unit = if (goal.metric == GoalMetric.RETAINED) "retained" else "introduced"
        ValueRow("Progress", "${ReportText.number(goal.done)} of ${ReportText.number(goal.target)} $unit")
        Secondary(ReportText.outlookDetail(goal) ?: "Set a target date to see a forecast.")
    }

    if (report.devices > 1) Secondary("This history includes answers from ${report.devices} devices.")
    Secondary("A study day starts at 04:00 in your study time zone.")
}

@Composable
private fun Delayed(delays: Delays) {
    if (delays == Delays()) return Secondary(ReportText.NOT_ENOUGH)
    ValueRow("Same day (under 24 hours, immediate)", ReportText.tally(delays.sameDay))
    ValueRow("1 to 6 days", ReportText.tally(delays.oneToSixDays))
    ValueRow("7 days (7 to under 14)", ReportText.tally(delays.week))
    ValueRow("14 days or more", ReportText.tally(delays.longer))
}

/** Only what was answered in this app, with no conversion to exam scores or CEFR levels. */
@Composable
private fun VocabularyProfileSection(report: Report, actions: ProgressActions) {
    val profile = report.profile
    SectionTitle("By how common the word is")
    if (profile.bands.isEmpty() && profile.guided.total == 0) Secondary(ReportText.NOT_ENOUGH)
    profile.bands.forEach { band ->
        Text("Frequency band ${band.band} of 5", style = MaterialTheme.typography.titleSmall)
        ValueRow("Recalled without help", "${band.recalled.correct} of ${band.recalled.total}")
        ValueRow("Recognised among choices", "${band.recognised.correct} of ${band.recognised.total}")
    }
    if (profile.guided.total > 0) {
        ValueRow("Recalled with first letters shown", "${profile.guided.correct} of ${profile.guided.total}")
    }
    profile.tagged.forEach { tag ->
        if (tag.recalled.total > 0) {
            Text("${tag.level}-tagged items · ${tag.recalled.correct} of ${tag.recalled.total} independently recalled")
        }
        if (tag.recognised.total > 0) {
            Text("${tag.level}-tagged items · ${tag.recognised.correct} of ${tag.recognised.total} recognised")
        }
    }
    ValueRow("Vocabulary in reading context", ReportText.tally(profile.reading))
    ValueRow("Vocabulary in listening context", ReportText.tally(profile.listening))
    Secondary(
        "Band 1 is the most frequent English. Each word counts once, with its latest first answer; marked guesses " +
            "are left out. " +
            "No CEFR level or exam score is estimated for you: these tasks have not been calibrated against any exam.",
    )
    LinkButton("Find my starting point", actions.findStartingPoint)
    Secondary("That check changes where new words start, not your history.")
}

private fun rate(tally: Tally, verb: String): String = tally.percent?.let {
    "${tally.correct} of ${tally.total} $verb ($it%)"
} ?: ReportText.NOT_ENOUGH

private fun signed(value: Int): String = when {
    value > 0 -> "+${ReportText.number(value)}"
    value < 0 -> "−${ReportText.number(-value)}"
    else -> "0"
}
