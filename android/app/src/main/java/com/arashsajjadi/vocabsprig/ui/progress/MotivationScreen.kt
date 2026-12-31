package com.arashsajjadi.vocabsprig.ui.progress

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.reports.Challenge
import com.arashsajjadi.vocabsprig.reports.DayState
import com.arashsajjadi.vocabsprig.reports.Motivation
import com.arashsajjadi.vocabsprig.reports.ReportText
import com.arashsajjadi.vocabsprig.session.SessionRequest
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.common.SwitchRow
import com.arashsajjadi.vocabsprig.ui.common.ValueRow
import com.arashsajjadi.vocabsprig.ui.common.loadOnResume
import com.arashsajjadi.vocabsprig.ui.theme.Spacing
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

private class MotivationState(val view: Motivation?)

/** U21: the planned week, what has been earned, what comes next, and an easy way back after a break. */
@Composable
fun MotivationScreen(graph: AppGraph, actions: ProgressActions) {
    var refresh by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val state by loadOnResume(refresh) {
        val enabled = graph.settings.current().rewardsEnabled
        val view = graph.reports.motivation(graph.reports.load(), enabled)
        // Marked seen once shown; this screen keeps its "new" labels until it is loaded again.
        if (view?.milestones?.any { it.new } == true) graph.reports.acknowledgeMilestones()
        MotivationState(view)
    }
    val loaded = state ?: return LoadingState()

    fun show(enabled: Boolean) {
        scope.launch {
            graph.settings.update { it.copy(rewardsEnabled = enabled) }
            refresh++
        }
    }

    ScreenColumn {
        val view = loaded.view
        if (view == null) {
            Secondary("Habits and achievements are hidden. Your learning history is unchanged.")
        } else {
            Week(view, actions)
            Milestones(view)
            PersonalBestAndChallenge(view, actions)
        }
        SwitchRow("Show habits and achievements", view != null, ::show)
    }
}

@Composable
private fun ColumnScope.Week(view: Motivation, actions: ProgressActions) {
    SectionTitle("This week")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        view.week.forEach { (day, dayState) -> Day(day, dayState, day == view.today, Modifier.weight(1f)) }
    }
    Secondary("✓ done    ○ to come    – rest day    • not done")
    Text(
        "${view.doneThisWeek} of ${ReportText.count(view.plannedThisWeek, "planned day")} done",
        style = MaterialTheme.typography.bodyLarge,
    )
    ValueRow("Planned days in a row", ReportText.number(view.run))
    ValueRow("Longest", ReportText.number(view.longestRun))
    Secondary("Rest days and a single missed day do not break the run. A day counts after your due reviews, five new answers or a finished short session.")
    if (view.missedDays > 0) {
        Panel {
            Text("Welcome back", style = MaterialTheme.typography.titleMedium)
            if (view.dueNow > 0) {
                Secondary("${ReportText.count(view.dueNow, "review")} waiting. A short session is a good way back in.")
                PrimaryButton("Start a short review", { actions.practise(SessionRequest(reviewOnly = true, minutes = 5)) })
            } else {
                Secondary("Nothing is overdue. A short lesson is a good way back in.")
                PrimaryButton("Start a short lesson", { actions.practise(SessionRequest(minutes = 5)) })
            }
        }
    }
}

@Composable
private fun Day(day: Long, state: DayState, isToday: Boolean, modifier: Modifier) {
    val name = LocalDate.ofEpochDay(day).dayOfWeek
    val symbol = when (state) {
        DayState.DONE -> "✓"
        DayState.REST -> "–"
        DayState.AHEAD -> "○"
        DayState.MISSED -> "•"
        DayState.BEFORE_START -> " "
    }
    val meaning = when (state) {
        DayState.DONE -> "done"
        DayState.REST -> "rest day"
        DayState.AHEAD -> "to come"
        DayState.MISSED -> "not done"
        DayState.BEFORE_START -> "before you started"
    }
    val today = if (isToday) ", today" else ""
    Column(
        modifier.clearAndSetSemantics {
            contentDescription = "${name.getDisplayName(TextStyle.FULL, Locale.ENGLISH)}: $meaning$today"
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val short = name.getDisplayName(TextStyle.SHORT, Locale.ENGLISH).take(2)
        Text(
            short,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (isToday) FontWeight.Bold else null,
            textDecoration = if (isToday) TextDecoration.Underline else null,
        )
        Text(symbol, style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
private fun Milestones(view: Motivation) {
    SectionTitle("Milestones")
    ValueRow("Retained now", ReportText.number(view.retainedNow))
    ValueRow("Ever retained", ReportText.number(view.everRetained))
    ValueRow("Recovered after a miss", ReportText.number(view.recovered))
    ValueRow("Waiting for recovery", ReportText.number(view.waitingForRecovery))
    view.nextMilestone?.let { next ->
        Text("Next: ${ReportText.count(next, "word")} retained", style = MaterialTheme.typography.bodyLarge)
        LinearProgressIndicator(
            progress = { view.everRetained.toFloat() / next },
            modifier = Modifier.fillMaxWidth(),
            drawStopIndicator = {},
        )
    }
    if (view.milestones.isEmpty()) Secondary("Your first one comes at 10 retained words.")
    view.milestones.forEach { milestone ->
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
            val label = if (milestone.new) "${milestone.title} · New" else milestone.title
            Text(label, style = MaterialTheme.typography.titleSmall)
            Secondary("${milestone.evidence} ${ReportText.fullDate(milestone.day)}.")
        }
    }
}

@Composable
private fun PersonalBestAndChallenge(view: Motivation, actions: ProgressActions) {
    SectionTitle("Personal best")
    val best = view.personalBest
    if (best == null) {
        Secondary("Appears after two weeks with at least 20 recall checks each, a day or more after study.")
    } else {
        Secondary("Words typed from memory a day or more after you last saw them.")
        ValueRow("Best week, from ${ReportText.date(best.weekStart)}", ReportText.tally(best.best))
        ValueRow("This week", ReportText.tally(best.thisWeek))
    }
    SectionTitle("This week's challenge")
    val challenge = view.challenge
    if (challenge == null) {
        Secondary("No challenge this week: there is not enough evidence of a gap yet.")
    } else {
        ChallengeCard(challenge, actions)
    }
}

@Composable
private fun ChallengeCard(challenge: Challenge, actions: ProgressActions) {
    Text(
        "${challenge.title}: get ${challenge.target} different words right first time",
        style = MaterialTheme.typography.bodyLarge,
    )
    ValueRow("So far", "${challenge.progress} of ${challenge.target}")
    LinearProgressIndicator(
        progress = { challenge.progress.toFloat() / challenge.target },
        modifier = Modifier.fillMaxWidth(),
        drawStopIndicator = {},
    )
    if (challenge.progress < challenge.target) {
        SecondaryButton(
            "Start a lesson on ${challenge.title}",
            { actions.practise(SessionRequest(theme = challenge.topicId)) },
        )
    }
}
