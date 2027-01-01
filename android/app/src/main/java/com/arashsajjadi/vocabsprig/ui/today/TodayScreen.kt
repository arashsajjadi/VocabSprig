package com.arashsajjadi.vocabsprig.ui.today

import androidx.activity.compose.LocalActivity
import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.learning.Feasibility
import com.arashsajjadi.vocabsprig.learning.GoalCount
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.reports.ReportText
import com.arashsajjadi.vocabsprig.session.LessonPreview
import com.arashsajjadi.vocabsprig.session.SessionRequest
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.common.loadOnResume

internal data class OpenWork(val sessionId: String, val title: String, val placement: Boolean)

/** What the plan asks of today and what has been done of it. */
internal data class Daily(
    /** New words the plan needs each study day, or 0 without a numeric target and date. */
    val newWords: Int,
    /** New words the daily time allows. */
    val possible: Int,
    val introduced: Int,
    val minutes: Int,
)

internal data class TodayData(
    val name: String?,
    val goal: GoalSpec?,
    val goalTitle: String,
    val open: OpenWork?,
    val due: Int,
    /** Progress toward the goal, and its target; 0 without one. */
    val done: Int,
    val target: Int,
    val daily: Daily,
    val today: Long,
    val finishedToday: Boolean,
    /** Nothing has been studied yet, so there is one thing to offer. */
    val beginner: Boolean,
    /** An update closed a lesson that was paused. */
    val closedOldLesson: Boolean,
    val next: LessonPreview?,
    val auditDue: Boolean,
)

/** What to do next, and how far today has come. */
@Composable
fun TodayScreen(
    graph: AppGraph,
    onStartLesson: () -> Unit,
    onReview: () -> Unit,
    onContinue: (sessionId: String) -> Unit,
    onPlacement: () -> Unit,
    onAudit: () -> Unit,
    onEditGoal: () -> Unit,
    onBrowse: () -> Unit,
) {
    val data by loadOnResume { todayData(graph) }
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
        val greeting = today.name?.let { "Hello, $it" } ?: "Hello"
        Text(greeting, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        Secondary(goalLine(today.goalTitle, goal, today.today))
        if (!today.beginner) Progress(today, goal, onEditGoal)
        if (today.closedOldLesson) {
            Secondary(
                "A lesson paused before the update couldn't be continued, so it was closed. Your answers are kept " +
                    "and its words will come back.",
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }

        val open = today.open
        when {
            open != null -> {
                Panel {
                    if (open.placement) {
                        Text("Your starting-point check is paused", style = MaterialTheme.typography.titleMedium)
                    } else {
                        Text("You have a lesson in progress", style = MaterialTheme.typography.titleMedium)
                        Secondary(open.title)
                    }
                }
                PrimaryButton("Continue", onClick = { onContinue(open.sessionId) })
            }
            today.finishedToday -> Finished(onStartLesson)
            else -> NextLesson(today, goal, onStartLesson, onPlacement, onBrowse)
        }

        if (open == null && !today.beginner) {
            if (today.due > 0 && today.next?.newWords != 0) {
                LinkButton("Review ${ReportText.count(today.due, "due word")} only", onClick = onReview)
            }
            if (today.auditDue) {
                Panel(onClick = onAudit) {
                    Text("Weekly check", style = MaterialTheme.typography.titleMedium)
                    Secondary("A few words picked at random, about 3 minutes. It shows what has stayed.")
                }
            }
        }
    }
}

@Composable
private fun Finished(onStartLesson: () -> Unit) {
    val activity = LocalActivity.current
    Panel {
        Text("Today's work is done", style = MaterialTheme.typography.titleMedium)
        Secondary("Nothing is waiting for review. Extra practice is welcome but not needed.")
    }
    PrimaryButton("Finish for today", onClick = { activity?.moveTaskToBack(true) })
    LinkButton("Study a little more", onClick = onStartLesson)
}

@Composable
private fun NextLesson(
    today: TodayData,
    goal: GoalSpec,
    onStartLesson: () -> Unit,
    onPlacement: () -> Unit,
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
        Secondary(if (today.beginner) "Your first lesson" else "Next")
        Text(next.title, style = MaterialTheme.typography.titleMedium)
        if (today.beginner) next.scenario?.let { Secondary(it) }
        Secondary(lessonFacts(next))
        if (!goal.studiesOn(today.today)) Secondary("Not one of your study days. Studying anyway is fine.")
    }
    PrimaryButton(if (today.beginner) "Start learning" else "Start", onClick = onStartLesson)
    if (today.beginner) SecondaryButton("Find my starting point", onClick = onPlacement)
}

@Composable
private fun Progress(today: TodayData, goal: GoalSpec, onEditGoal: () -> Unit) {
    val daily = today.daily
    val number = ReportText::number
    if (daily.newWords > 0) {
        // The goal's daily figure is a minimum, not the size of a lesson, which is usually larger.
        val line = if (daily.introduced < daily.newWords) {
            "New today: ${number(daily.introduced)} · your goal needs ${number(daily.newWords)} a day"
        } else {
            "Today: ${ReportText.count(daily.introduced, "new word")}, daily goal reached"
        }
        Text(line, style = MaterialTheme.typography.bodyLarge)
        Bar(daily.introduced, daily.newWords)
        if (daily.newWords > daily.possible) {
            Secondary("With reviews, ${goal.minutesPerDay} minutes a day is enough for about ${number(daily.possible)}.")
            LinkButton("Adjust your plan", onClick = onEditGoal)
        }
    } else {
        Text("Today: ${daily.minutes} of ${goal.minutesPerDay} minutes", style = MaterialTheme.typography.bodyLarge)
        Bar(daily.minutes, goal.minutesPerDay)
    }
    val label = when (goal.metric) {
        GoalMetric.RETAINED, GoalMetric.OPEN_PRACTICE -> "retained"
        GoalMetric.INTRODUCED -> "met"
        GoalMetric.COLLECTION_COVERAGE -> "met in this collection"
    }
    val overall = if (today.target > 0) "${number(today.done)} of ${number(today.target)} $label" else "${number(today.done)} $label"
    Secondary(if (today.due == 0) overall else "$overall · ${ReportText.count(today.due, "review")} due")
}

@Composable
private fun Bar(done: Int, total: Int) {
    LinearProgressIndicator(
        progress = { if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f },
        // The line above already says it.
        modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
        drawStopIndicator = {},
    )
}

internal fun lessonFacts(next: LessonPreview): String = listOfNotNull(
    ReportText.count(next.newWords, "new word").takeIf { next.newWords > 0 },
    ReportText.count(next.reviews, "review").takeIf { next.reviews > 0 },
    "about ${next.minutes} min",
).joinToString(" · ")

internal suspend fun todayData(graph: AppGraph): TodayData {
    val goal = graph.store.activeGoal()
    val states = graph.store.allSenseStates()
    val now = graph.clock.nowMs()
    val today = StudyDay.of(now, graph.clock.zone())
    val zone = StudyDay.zoneOf(graph.store.learner().zone)
    val dao = graph.learnerDatabase.dao()
    val open = graph.sessions.openSession()
    val due = graph.sessions.reviewsWaiting()
    val beginner = states.values.none { it.instructedAtMs != null }
    val words = goal?.collectionIds?.takeIf(List<String>::isNotEmpty)
        ?.flatMapTo(mutableSetOf()) { graph.content.collectionSenseIds(it) }
    val target = when (goal?.metric) {
        null, GoalMetric.OPEN_PRACTICE -> 0
        GoalMetric.COLLECTION_COVERAGE -> words?.size ?: goal.target
        else -> goal.target
    }
    val done = goal?.let {
        if (it.metric == GoalMetric.OPEN_PRACTICE) states.values.count { state -> state.isRetainedHere }
        else GoalCount.done(states.values, it, zone, words)
    } ?: 0

    val introducedToday = states.values.count { it.introducedDay == today }
    val millisToday = graph.store.studyMillis(StudyDay.startMillis(today, zone), now + 1)
    var needed = 0
    var possible = 0
    if (goal != null && target > 0) {
        // Today's words count as still to do, so the day's share does not shrink while it is being done.
        val remaining = GoalCount.toIntroduce(states.values, goal, zone, words, target) + introducedToday
        val overdue = states.values.sumOf { state -> state.memory.values.count { it.dueDay < today } }
        val pace = graph.store.studyPace(now) ?: Feasibility.SECONDS_PER_NEW_SENSE
        val assessment = Feasibility.assess(goal, remaining, today, pace, overdue)
        needed = if (assessment.introductionDays == null) 0 else assessment.newPerDayNeeded
        possible = assessment.newPerDayPossible
    }

    // Placement and extra practice do not finish the day.
    val studiedToday = dao.recentSessions(20).any {
        it.studyDay == today && it.status == "completed" && (it.kind == "lesson" || it.kind == "review")
    }
    val enough = needed == 0 || introducedToday >= minOf(needed, possible) ||
        millisToday >= (goal?.minutesPerDay ?: 0).minus(SPARE_MINUTES) * 60_000L
    return TodayData(
        name = dao.learner()?.displayName,
        goal = goal,
        goalTitle = goal?.let { it.examName.ifBlank { null } ?: graph.content.profile(it.profileId)?.title }.orEmpty(),
        open = open?.let { OpenWork(it.id, it.title, it.kind == "placement") },
        due = due,
        done = done,
        target = target,
        daily = Daily(needed, possible, introducedToday, (millisToday / 60_000).toInt()),
        today = today,
        finishedToday = due == 0 && studiedToday && enough,
        beginner = beginner,
        closedOldLesson = graph.sessions.closedOldLesson,
        next = if (goal == null || open != null) null else graph.sessions.preview(SessionRequest()),
        auditDue = open == null && graph.sessions.auditDue(),
    )
}

/** With less than this left of the daily time, another lesson is not suggested. */
private const val SPARE_MINUTES = 3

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
