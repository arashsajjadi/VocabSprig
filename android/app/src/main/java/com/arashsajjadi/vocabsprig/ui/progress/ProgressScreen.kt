package com.arashsajjadi.vocabsprig.ui.progress

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.Origin
import com.arashsajjadi.vocabsprig.learning.Skill
import com.arashsajjadi.vocabsprig.reports.FilterOptions
import com.arashsajjadi.vocabsprig.reports.Report
import com.arashsajjadi.vocabsprig.reports.ReportAction
import com.arashsajjadi.vocabsprig.reports.ReportChoice
import com.arashsajjadi.vocabsprig.reports.ReportRange
import com.arashsajjadi.vocabsprig.reports.ReportText
import com.arashsajjadi.vocabsprig.session.SessionRequest
import com.arashsajjadi.vocabsprig.ui.common.windowWidth
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.NavRow
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.common.loadOnResume
import kotlinx.coroutines.launch

/** Where a Progress action can lead. */
class ProgressActions(
    val practise: (SessionRequest) -> Unit,
    val resume: (String) -> Unit,
    val setGoal: () -> Unit,
    val shortCheck: () -> Unit,
    val message: (String) -> Unit,
)

private data class Loaded(val report: Report, val newMilestone: String?, val habits: Boolean, val untouched: Boolean)

/** U20: what changed, how much lasted, where the gap is, and one thing to do about it. */
@Composable
fun ProgressScreen(
    graph: AppGraph,
    actions: ProgressActions,
    onDetails: (ReportRange, ReportChoice) -> Unit,
    onMotivation: () -> Unit,
) {
    var rangeCode by rememberSaveable { mutableStateOf(ReportRange.DEFAULT.code) }
    var profileId by rememberSaveable { mutableStateOf<String?>(null) }
    var collectionId by rememberSaveable { mutableStateOf<String?>(null) }
    var topicId by rememberSaveable { mutableStateOf<String?>(null) }
    var channel by rememberSaveable { mutableStateOf<Channel?>(null) }
    var skill by rememberSaveable { mutableStateOf<Skill?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val range = ReportRange.parse(rangeCode)
    val choice = ReportChoice(profileId, collectionId, topicId, channel, skill)
    val options by produceState<FilterOptions?>(null) { value = graph.reports.options() }
    val loaded by loadOnResume(rangeCode, choice, refresh) {
        val report = graph.reports.report(graph.reports.load(), range, choice)
        val habits = graph.settings.current().rewardsEnabled
        val untouched = graph.store.allSenseStates().values
            .none { it.instructedAtMs != null || it.origin == Origin.PREVIOUSLY_KNOWN }
        Loaded(report, if (habits) graph.reports.unseenMilestone() else null, habits, untouched)
    }
    val state = loaded ?: return LoadingState()
    val report = state.report
    // The window the app actually has, which may be half the screen.
    val wide = windowWidth() >= WIDE_DP.dp

    /** The count is checked again at the moment of the tap, so it never launches something else. */
    fun act(shown: ReportAction) {
        scope.launch {
            val fresh = graph.reports.report(graph.reports.load(), range, choice).action
            if (!sameAction(shown, fresh)) {
                refresh++
                actions.message("Your reviews changed, so the screen is updated.")
                return@launch
            }
            when (shown) {
                is ReportAction.Practise -> actions.practise(
                    SessionRequest(reviewOnly = true, senses = shown.senseIds.toSet(), channel = shown.channel),
                )
                is ReportAction.PracticeTopic -> actions.practise(SessionRequest(theme = shown.topicId))
                ReportAction.ShortCheck -> actions.shortCheck()
                ReportAction.StartLesson -> actions.practise(SessionRequest())
                is ReportAction.Resume -> actions.resume(shown.sessionId)
                ReportAction.SetGoal -> actions.setGoal()
            }
        }
    }

    // Before anything is learned there is nothing to report, only a lesson to take.
    if (state.untouched) {
        ScreenColumn {
            Panel {
                Text("Your progress starts with a lesson", Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium)
                Secondary("Afterwards you'll see what lasted, what needs work and what to do next.")
            }
            // The invitation is always to a lesson, or back to the one that was left.
            when (val next = report.action) {
                is ReportAction.Resume -> PrimaryButton("Continue your lesson", onClick = { actions.resume(next.sessionId) })
                ReportAction.SetGoal -> PrimaryButton("Set a goal", onClick = actions.setGoal)
                else -> PrimaryButton("Start a lesson", onClick = { actions.practise(SessionRequest()) })
            }
        }
        return
    }

    val summary: @Composable () -> Unit = {
        FilterBar(
            range = range,
            onRange = { rangeCode = it.code },
            choice = choice,
            onChoice = {
                profileId = it.profileId
                collectionId = it.collectionId
                topicId = it.topicId
                channel = it.channel
                skill = it.skill
            },
            options = options,
            today = report.today,
        )
        val text = ReportText.summary(report)
        Panel {
            text.lines.forEachIndexed { index, line ->
                if (index == 0) {
                    Text(line, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                } else {
                    Text(line, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        PrimaryButton(text.actionLabel, onClick = { act(text.action) })
        // One day is not a trend; the line above already gives the number.
        if (report.trend.size >= 2) {
            SectionTitle("Retained words")
            TrendChart(report.trend)
        }
        if (!wide) NavRow("Details", { onDetails(range, choice) }, "Topics, skills, study time, sources and forecast")
        val habits = when {
            !state.habits -> "Hidden"
            state.newMilestone != null -> "New: ${state.newMilestone}"
            else -> "Your week, milestones and one weekly challenge"
        }
        NavRow("Habits and milestones", onMotivation, habits)
    }

    if (wide) {
        Row(Modifier.fillMaxSize()) {
            ScreenColumn(Modifier.weight(1f)) { summary() }
            ScreenColumn(Modifier.weight(1f)) { ReportDetails(report, actions) }
        }
    } else {
        ScreenColumn { summary() }
    }
}

private const val WIDE_DP = 840

/** The same target, ignoring the order in which due words were listed. */
private fun sameAction(shown: ReportAction, fresh: ReportAction): Boolean =
    if (shown is ReportAction.Practise && fresh is ReportAction.Practise) {
        shown.senseIds.sorted() == fresh.senseIds.sorted() && shown.channel == fresh.channel
    } else {
        shown == fresh
    }
