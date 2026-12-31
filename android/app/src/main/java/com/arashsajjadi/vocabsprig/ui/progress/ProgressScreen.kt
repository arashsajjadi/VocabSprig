package com.arashsajjadi.vocabsprig.ui.progress

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.Lifecycle
import com.arashsajjadi.vocabsprig.learning.Origin
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.common.ValueRow
import com.arashsajjadi.vocabsprig.ui.common.loadOnResume

private data class ProgressData(
    val goal: GoalSpec?,
    val newlyRetained: Int,
    val introduced: Int,
    val consolidating: Int,
    val needsReview: Int,
    val knownBefore: Int,
    val dueToday: Int,
    val dueTomorrow: Int,
    val minutesWeek: Long,
)

/** U20: plain counts with their meaning, never a predicted exam score. */
@Composable
fun ProgressScreen(graph: AppGraph) {
    val data by loadOnResume {
        val states = graph.store.allSenseStates().values
        val today = StudyDay.of(graph.clock.nowMs(), graph.clock.zone())
        val weekStart = StudyDay.startMillis(today - 6, graph.clock.zone())
        val dao = graph.learnerDatabase.dao()
        ProgressData(
            goal = graph.store.activeGoal(),
            newlyRetained = states.count { it.isNewlyRetained },
            introduced = states.count { it.instructedAtMs != null },
            consolidating = states.count { it.lifecycle == Lifecycle.CONSOLIDATING || it.lifecycle == Lifecycle.LEARNING },
            needsReview = states.count { it.lifecycle == Lifecycle.LAPSED || it.lifecycle == Lifecycle.RELEARNING },
            knownBefore = states.count { it.origin == Origin.PREVIOUSLY_KNOWN },
            dueToday = dao.dueCount(today),
            dueTomorrow = dao.dueCount(today + 1),
            minutesWeek = graph.store.studyMillis(weekStart) / 60_000,
        )
    }
    val progress = data ?: return LoadingState()
    ScreenColumn {
        val goal = progress.goal
        if (goal != null && goal.metric != GoalMetric.OPEN_PRACTICE && goal.target > 0) {
            val done = if (goal.metric == GoalMetric.RETAINED) progress.newlyRetained else progress.introduced
            Panel {
                val label = if (goal.metric == GoalMetric.RETAINED) "new words retained" else "new words met"
                Text("$done of ${goal.target} $label", style = MaterialTheme.typography.titleMedium)
                LinearProgressIndicator(progress = { done.toFloat() / goal.target }, modifier = Modifier.fillMaxWidth())
            }
        }
        SectionTitle("Words")
        ValueRow("Newly retained", "${progress.newlyRetained}")
        ValueRow("Being learned", "${progress.consolidating}")
        ValueRow("Needs review after a miss", "${progress.needsReview}")
        ValueRow("Introduced", "${progress.introduced}")
        ValueRow("Already known before", "${progress.knownBefore}")
        SectionTitle("Reviews")
        ValueRow("Due today", "${progress.dueToday}")
        ValueRow("Due tomorrow", "${progress.dueTomorrow}")
        SectionTitle("Last 7 days")
        ValueRow("Study time", "${progress.minutesWeek} min")
    }
}
