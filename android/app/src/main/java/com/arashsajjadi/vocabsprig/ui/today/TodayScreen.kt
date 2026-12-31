package com.arashsajjadi.vocabsprig.ui.today

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.content.CollectionEntity
import com.arashsajjadi.vocabsprig.learning.Feasibility
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.Lifecycle
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.common.loadOnResume

const val STARTER_COLLECTION = "starter-flood"

private data class TodayData(
    val goal: GoalSpec?,
    val goalTitle: String,
    val openSession: String?,
    val openSessionTitle: String?,
    val openSessionKind: String?,
    val due: Int,
    val retained: Int,
    val introduced: Int,
    val daysLeft: Long?,
    val studyDayToday: Boolean,
    val starter: CollectionEntity?,
    val placed: Boolean,
)

/** U08: one clear next action, then a few facts. */
@Composable
fun TodayScreen(
    graph: AppGraph,
    onStartLesson: (collectionId: String?) -> Unit,
    onFirstLesson: () -> Unit,
    onReview: () -> Unit,
    onContinue: (sessionId: String) -> Unit,
    onPlacement: () -> Unit,
    onEditGoal: () -> Unit,
) {
    val data by loadOnResume {
        val goal = graph.store.activeGoal()
        val states = graph.store.allSenseStates().values
        val today = StudyDay.of(graph.clock.nowMs(), graph.clock.zone())
        val open = graph.sessions.openSession()
        TodayData(
            goal = goal,
            goalTitle = goal?.let { graph.content.profile(it.profileId)?.title } ?: "",
            openSession = open?.id,
            openSessionTitle = open?.title,
            openSessionKind = open?.kind,
            due = graph.learnerDatabase.dao().dueCount(today),
            retained = states.count { it.lifecycle == Lifecycle.RETAINED },
            introduced = states.count { it.instructedAtMs != null },
            daysLeft = goal?.deadlineDay?.let { it - today + 1 },
            studyDayToday = goal == null || Feasibility.isStudyDay(today, goal.daysMask),
            starter = graph.content.collections().firstOrNull { it.id == STARTER_COLLECTION },
            placed = graph.settings.current().placementCheckedAt != null,
        )
    }
    val today = data ?: return LoadingState()
    val goal = today.goal
    ScreenColumn {
        if (goal == null) {
            Text("Choose a goal to begin.", style = MaterialTheme.typography.titleMedium)
            PrimaryButton("Set a goal", onEditGoal)
            return@ScreenColumn
        }
        Secondary(goalLine(today.goalTitle, goal, today.daysLeft))
        if (today.openSession != null) {
            Panel {
                if (today.openSessionKind == "placement") {
                    Text("Your level check is paused", style = MaterialTheme.typography.titleMedium)
                } else {
                    Text("You have a lesson in progress", style = MaterialTheme.typography.titleMedium)
                    today.openSessionTitle?.let { Secondary(it) }
                }
            }
            PrimaryButton("Continue", onClick = { onContinue(today.openSession) })
        } else {
            Panel {
                Text(
                    if (today.due == 0) "No reviews due" else "${today.due} ${plural(today.due, "review")} due",
                    style = MaterialTheme.typography.titleMedium,
                )
                if (!today.studyDayToday) Secondary("Not one of your study days. Studying anyway is fine.")
            }
            when {
                today.introduced == 0 && today.starter != null -> {
                    Secondary("Your first lesson: ${today.starter.title}. A city flood plan, with five new words.")
                    PrimaryButton("Start the first lesson", onClick = onFirstLesson)
                    SecondaryButton("Choose words for me", onClick = { onStartLesson(null) })
                }
                else -> {
                    PrimaryButton("Start lesson", onClick = { onStartLesson(null) })
                    if (today.due > 0) SecondaryButton("Review only", onClick = onReview)
                }
            }
            if (!today.placed && today.introduced == 0) {
                Panel(onClick = onPlacement) {
                    Text("Find your starting level", style = MaterialTheme.typography.titleMedium)
                    Secondary("Up to 30 quick questions, about 5 to 10 minutes. You can stop at any time.")
                }
            }
        }
        Secondary("${today.retained} retained · ${today.introduced} introduced")
    }
}

private fun goalLine(title: String, goal: GoalSpec, daysLeft: Long?): String {
    val target = when (goal.metric) {
        GoalMetric.RETAINED -> "retain ${goal.target} words"
        GoalMetric.INTRODUCED -> "meet ${goal.target} words"
        GoalMetric.COLLECTION_COVERAGE -> "cover a collection"
        GoalMetric.OPEN_PRACTICE -> "open practice"
    }
    val time = daysLeft?.let { if (it > 0) " · $it ${plural(it.toInt(), "day")} left" else " · past the target date" }.orEmpty()
    return "$title · $target$time"
}

internal fun plural(count: Int, word: String): String = if (count == 1) word else "${word}s"
