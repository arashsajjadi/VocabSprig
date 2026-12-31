package com.arashsajjadi.vocabsprig.ui.session

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.learning.TierProbe
import com.arashsajjadi.vocabsprig.session.SessionSummary
import com.arashsajjadi.vocabsprig.ui.common.Heading
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.today.plural

private sealed interface EndData {
    data class Lesson(val summary: SessionSummary) : EndData
    data class Placement(val probe: TierProbe?) : EndData
}

/** U16: what happened, stated plainly. */
@Composable
fun SessionEndScreen(graph: AppGraph, sessionId: String, onDone: () -> Unit, onMore: () -> Unit) {
    val data by produceState<EndData?>(null, sessionId) {
        val kind = graph.learnerDatabase.dao().session(sessionId)?.kind
        value = if (kind == "placement") {
            val probe = graph.sessions.placementResult(sessionId)
            graph.sessions.finish(sessionId)
            if (probe != null && probe.answered > 0) {
                graph.settings.update {
                    it.copy(estimatedBand = probe.estimatedBand(), placementCheckedAt = graph.clock.nowMs())
                }
            }
            EndData.Placement(probe)
        } else {
            graph.sessions.finish(sessionId)?.let { EndData.Lesson(it) }
        }
    }
    when (val end = data) {
        null -> LoadingState("Saving")
        is EndData.Placement -> PlacementResult(end.probe, onDone)
        is EndData.Lesson -> Summary(end.summary, onDone, onMore)
    }
}

@Composable
private fun PlacementResult(probe: TierProbe?, onDone: () -> Unit) {
    ScreenColumn {
        Heading("Starting level")
        if (probe == null || probe.answered == 0) {
            Text("No questions were answered, so the starting level is unchanged.")
        } else {
            Panel {
                Text("Level ${probe.estimatedBand()} of ${TierProbe.MAX_BAND}", style = MaterialTheme.typography.titleMedium)
                Secondary("An estimate from ${probe.answered} ${plural(probe.answered, "question")}, not a test score.")
                Secondary(
                    "Recognised ${probe.receptiveCorrect} of ${probe.receptiveTotal}, " +
                        "recalled ${probe.productiveCorrect} of ${probe.productiveTotal}.",
                )
            }
            Secondary("Words you recalled are counted as already known. The others are simply new.")
        }
        PrimaryButton("Continue", onDone)
    }
}

@Composable
private fun Summary(summary: SessionSummary, onDone: () -> Unit, onMore: () -> Unit) {
    ScreenColumn {
        Heading(if (summary.stoppedEarly) "Stopped for today" else "Session complete")
        Panel {
            val minutes = (summary.activeMs + 30_000) / 60_000
            Text(if (minutes < 1) "Less than a minute active" else "$minutes ${plural(minutes.toInt(), "minute")} active")
            Text("${summary.introduced.size} new ${plural(summary.introduced.size, "word")}" +
                if (summary.introduced.isEmpty()) "" else ": ${summary.introduced.joinToString { it.lemma }}")
            Text("${summary.reviews} ${plural(summary.reviews, "review")}")
            if (summary.independent > 0) {
                Text("${summary.independentCorrect} of ${summary.independent} correct without help")
            }
            Text("${summary.newlyRetained} newly retained")
            if (summary.newlyRetained == 0 && summary.introduced.isNotEmpty()) {
                Secondary("A word counts as retained after correct recall on three days and a check a week later.")
            }
        }
        summary.focus?.let { Text("Next focus: ${it.lemma}. It will come back soon.") }
        if (summary.dueTomorrow > 0) {
            Secondary("Next: ${summary.dueTomorrow} ${plural(summary.dueTomorrow, "word")} come back tomorrow.")
        } else {
            Secondary("Next: nothing is scheduled for tomorrow yet.")
        }
        PrimaryButton("Finish session", onDone)
        LinkButton("Practise a little more", onMore)
    }
}
