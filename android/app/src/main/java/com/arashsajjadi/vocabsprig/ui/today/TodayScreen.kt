package com.arashsajjadi.vocabsprig.ui.today

import androidx.activity.compose.LocalActivity
import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.learning.Feasibility
import com.arashsajjadi.vocabsprig.learning.GoalCount
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.Lifecycle
import com.arashsajjadi.vocabsprig.learning.SenseState
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.session.LessonPreview
import com.arashsajjadi.vocabsprig.session.SessionRequest
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.loadOnResume
import com.arashsajjadi.vocabsprig.ui.theme.Spacing
import java.util.Locale

const val STARTER_COLLECTION = "starter-flood"

private data class OpenWork(val sessionId: String, val title: String, val placement: Boolean)

private data class TodayData(
    val name: String?,
    val goal: GoalSpec?,
    val goalTitle: String,
    val open: OpenWork?,
    val due: Int,
    val retained: Int,
    /** Progress toward the goal since it started. */
    val gained: Int,
    val consolidating: Int,
    val introduced: Int,
    /** Words met and words in the collection, for a collection goal. */
    val coverage: Pair<Int, Int>?,
    val today: Long,
    val finishedToday: Boolean,
    val firstLesson: Boolean,
    val next: LessonPreview?,
    val placed: Boolean,
    val auditDue: Boolean,
)

private val CONSOLIDATING = setOf(Lifecycle.LEARNING, Lifecycle.CONSOLIDATING, Lifecycle.RELEARNING)

/** U08: what to do next, one line of progress, and a few other ways to practise. */
@Composable
fun TodayScreen(
    graph: AppGraph,
    onStartLesson: (collectionId: String?) -> Unit,
    onFirstLesson: () -> Unit,
    onReview: () -> Unit,
    onContinue: (sessionId: String) -> Unit,
    onPlacement: () -> Unit,
    onAudit: () -> Unit,
    onEditGoal: () -> Unit,
    onBrowse: () -> Unit,
) {
    val data by loadOnResume { load(graph) }
    val activity = LocalActivity.current
    // Marks the first frame with real content, which startup measurements wait for.
    ReportDrawnWhen { data != null }
    val today = data ?: return LoadingState()
    val goal = today.goal
    ScreenColumn {
        if (goal == null) {
            Text("Choose a goal to begin.", style = MaterialTheme.typography.titleMedium)
            PrimaryButton("Set a goal", onEditGoal)
            return@ScreenColumn
        }
        today.name?.let {
            Text("Hello, $it", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        }
        Secondary(goalLine(today.goalTitle, goal, today.today))
        ProgressLine(today, goal)

        val open = today.open
        when {
            open != null -> {
                Panel {
                    if (open.placement) {
                        Text("Your level check is paused", style = MaterialTheme.typography.titleMedium)
                    } else {
                        Text("You have a lesson in progress", style = MaterialTheme.typography.titleMedium)
                        Secondary(open.title)
                    }
                }
                PrimaryButton("Continue", onClick = { onContinue(open.sessionId) })
            }
            today.finishedToday -> {
                Panel {
                    Text("Today's work is done", style = MaterialTheme.typography.titleMedium)
                    Secondary("Nothing is waiting for review. Extra practice is welcome but not needed.")
                }
                PrimaryButton("Finish for today", onClick = { activity?.moveTaskToBack(true) })
                LinkButton("Study a little more", onClick = { onStartLesson(null) })
            }
            else -> NextLesson(today, goal, onStartLesson, onFirstLesson, onBrowse)
        }

        if (open == null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                if (today.due > 0) LinkButton("Smart review", onClick = onReview)
                if (today.placed || today.introduced > 0) LinkButton("Quick assessment", onClick = onPlacement)
            }
        }
        if (open == null && today.auditDue) {
            Panel(onClick = onAudit) {
                Text("Weekly check", style = MaterialTheme.typography.titleMedium)
                Secondary("A few words picked at random, about 3 minutes. It shows what has stayed.")
            }
        }
        if (open == null && !today.placed && today.introduced == 0) {
            Panel(onClick = onPlacement) {
                Text("Find your starting level", style = MaterialTheme.typography.titleMedium)
                Secondary("Up to 30 quick questions, about 5 to 10 minutes. You can stop at any time.")
            }
        }
    }
}

@Composable
private fun NextLesson(
    today: TodayData,
    goal: GoalSpec,
    onStartLesson: (collectionId: String?) -> Unit,
    onFirstLesson: () -> Unit,
    onBrowse: () -> Unit,
) {
    val next = today.next
    if (next == null) {
        Panel {
            Text("Nothing to study right now", style = MaterialTheme.typography.titleMedium)
            Secondary("No reviews are due and this goal has no new words left.")
        }
        PrimaryButton("Browse topics", onClick = onBrowse)
        return
    }
    Panel {
        // The first lesson's scenario introduces itself.
        if (!today.firstLesson) Secondary("Next lesson")
        Text(next.title, style = MaterialTheme.typography.titleMedium)
        if (today.firstLesson) next.scenario?.let { Secondary(it) }
        Secondary(lessonFacts(next))
        if (!Feasibility.isStudyDay(today.today, goal.daysMask)) Secondary("Not one of your study days. Studying anyway is fine.")
    }
    if (today.firstLesson) {
        PrimaryButton("Start the first lesson", onClick = onFirstLesson)
        LinkButton("Choose words for me", onClick = { onStartLesson(null) })
    } else {
        PrimaryButton(if (today.introduced > 0) "Continue learning" else "Start lesson", onClick = { onStartLesson(null) })
    }
}

@Composable
private fun ProgressLine(today: TodayData, goal: GoalSpec) {
    val (done, target, label) = when (goal.metric) {
        GoalMetric.RETAINED -> Triple(today.gained, goal.target, "retained")
        GoalMetric.INTRODUCED -> Triple(today.gained, goal.target, "met")
        GoalMetric.COLLECTION_COVERAGE ->
            Triple(today.coverage?.first ?: 0, today.coverage?.second ?: goal.target, "met in this collection")
        GoalMetric.OPEN_PRACTICE -> Triple(today.retained, 0, "retained")
    }
    val line = if (target > 0) "${count(done)} of ${count(target)} $label" else "${count(done)} $label"
    Text(line, style = MaterialTheme.typography.bodyLarge)
    if (target > 0) {
        LinearProgressIndicator(
            progress = { (done.toFloat() / target).coerceIn(0f, 1f) },
            // The line above already says it.
            modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
            drawStopIndicator = {},
        )
    }
    val reviews = if (today.due == 0) "no reviews due" else "${count(today.due)} ${plural(today.due, "review")} due today"
    Secondary("${count(today.consolidating)} consolidating · $reviews")
}

internal fun lessonFacts(next: LessonPreview): String = listOfNotNull(
    "${next.newWords} new ${plural(next.newWords, "word")}".takeIf { next.newWords > 0 },
    "${next.reviews} ${plural(next.reviews, "review")}".takeIf { next.reviews > 0 },
    "about ${next.minutes} min",
).joinToString(" · ")

private suspend fun load(graph: AppGraph): TodayData {
    val goal = graph.store.activeGoal()
    val states = graph.store.allSenseStates()
    val today = StudyDay.of(graph.clock.nowMs(), graph.clock.zone())
    val dao = graph.learnerDatabase.dao()
    val open = graph.sessions.openSession()
    val due = dao.dueCount(today)
    val introduced = states.values.count { it.instructedAtMs != null }
    val firstLesson = introduced == 0 && graph.content.collections().any { it.id == STARTER_COLLECTION }
    // Placement and extra practice do not finish the day.
    val studiedToday = dao.recentSessions(20).any {
        it.studyDay == today && it.status == "completed" && (it.kind == "lesson" || it.kind == "review")
    }
    return TodayData(
        name = dao.learner()?.displayName,
        goal = goal,
        goalTitle = goal?.let { it.examName.ifBlank { null } ?: graph.content.profile(it.profileId)?.title }.orEmpty(),
        open = open?.let { OpenWork(it.id, it.title, it.kind == "placement") },
        due = due,
        retained = states.values.count { it.lifecycle == Lifecycle.RETAINED },
        gained = goal?.let {
            val words = it.collectionIds.takeIf(List<String>::isNotEmpty)
                ?.flatMapTo(mutableSetOf()) { id -> graph.content.collectionSenseIds(id) }
            GoalCount.done(states.values, it, StudyDay.zoneOf(graph.store.learner().zone), words)
        } ?: 0,
        consolidating = states.values.count { it.lifecycle in CONSOLIDATING },
        introduced = introduced,
        coverage = goal?.takeIf { it.metric == GoalMetric.COLLECTION_COVERAGE }?.let { coverage(graph, it, states) },
        today = today,
        finishedToday = due == 0 && studiedToday,
        firstLesson = firstLesson,
        next = if (goal == null || open != null) {
            null
        } else {
            graph.sessions.preview(SessionRequest(collectionId = STARTER_COLLECTION.takeIf { firstLesson }))
        },
        placed = graph.settings.current().placementCheckedAt != null,
        auditDue = open == null && graph.sessions.auditDue(),
    )
}

private suspend fun coverage(graph: AppGraph, goal: GoalSpec, states: Map<String, SenseState>): Pair<Int, Int> {
    val words = goal.collectionIds.flatMapTo(mutableSetOf()) { graph.content.collectionSenseIds(it) }
    return words.count { states[it]?.instructedAtMs != null } to words.size
}

private fun goalLine(title: String, goal: GoalSpec, today: Long): String {
    val deadline = goal.deadlineDay
    val time = when {
        goal.metric == GoalMetric.OPEN_PRACTICE -> "open practice"
        deadline == null -> null
        today > deadline -> "past the target date"
        else -> "day ${today - goal.startDay + 1} of ${deadline - goal.startDay + 1}"
    }
    return listOfNotNull(title, time).joinToString(" · ")
}

private fun count(value: Int): String = String.format(Locale.getDefault(), "%,d", value)

internal fun plural(count: Int, word: String): String = if (count == 1) word else "${word}s"
