package com.arashsajjadi.vocabsprig.ui.session

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.learning.TierProbe
import com.arashsajjadi.vocabsprig.reports.ReportText
import com.arashsajjadi.vocabsprig.session.AUDIT_SESSION
import com.arashsajjadi.vocabsprig.session.SessionSummary
import com.arashsajjadi.vocabsprig.ui.common.Heading
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary

private sealed interface EndData {
    data class Lesson(val summary: SessionSummary) : EndData
    data class Placement(val probe: TierProbe?) : EndData
}

/** U16: what happened, stated plainly. After a starting-point check, where new words will start. */
@Composable
fun SessionEndScreen(
    graph: AppGraph,
    sessionId: String,
    onDone: () -> Unit,
    onMore: () -> Unit,
    onStartLearning: () -> Unit,
) {
    val data by produceState<EndData?>(null, sessionId) {
        val kind = graph.learnerDatabase.dao().session(sessionId)?.kind
        value = if (kind == "placement") {
            val probe = graph.sessions.placementResult(sessionId)
            graph.sessions.finish(sessionId)
            // Too little evidence (all skips, an early stop, one lucky pick) leaves the earlier setting alone.
            probe?.suggestedBand()?.let { band ->
                graph.settings.update { it.copy(estimatedBand = band, placementCheckedAt = graph.clock.nowMs()) }
            }
            EndData.Placement(probe)
        } else {
            graph.sessions.finish(sessionId)?.let { EndData.Lesson(it) }
        }
    }
    when (val end = data) {
        null -> LoadingState("Saving")
        is EndData.Placement -> PlacementResult(end.probe, onStartLearning, onDone)
        is EndData.Lesson ->
            if (end.summary.kind == AUDIT_SESSION) AuditSummary(end.summary, onDone) else Summary(end.summary, onDone, onMore)
    }
}

@Composable
private fun AuditSummary(summary: SessionSummary, onDone: () -> Unit) {
    ScreenColumn {
        Heading("Weekly check done")
        Panel {
            Text("${summary.independentCorrect} of ${summary.independent} correct without help")
            Secondary(
                "These words were picked at random from those you knew or have retained, so they show what has stayed " +
                    "without favouring difficult words. A retained word you missed comes back for review.",
            )
        }
        PrimaryButton("Finish", onDone)
    }
}

@Composable
private fun PlacementResult(probe: TierProbe?, onStartLearning: () -> Unit, onDone: () -> Unit) {
    val summary = summarise(probe)
    ScreenColumn {
        Heading("Your starting point")
        Panel {
            Text(summary.headline, style = MaterialTheme.typography.titleMedium)
            summary.counts?.let { Text(it) }
            summary.notes.forEach { Secondary(it) }
        }
        PrimaryButton("Start learning", onStartLearning)
        LinkButton("Back to Today", onDone)
    }
}

@Composable
private fun Summary(summary: SessionSummary, onDone: () -> Unit, onMore: () -> Unit) {
    ScreenColumn {
        Heading(if (summary.stoppedEarly) "Stopped for today" else "Session complete")
        Panel {
            val minutes = (summary.activeMs + 30_000) / 60_000
            Text(if (minutes < 1) "Less than a minute active" else ReportText.count(minutes.toInt(), "minute") + " active")
            Text(ReportText.count(summary.introduced.size, "new word") +
                if (summary.introduced.isEmpty()) "" else ": ${summary.introduced.joinToString { it.lemma }}")
            Text(ReportText.count(summary.reviews, "review"))
            if (summary.independent > 0) {
                Text("${summary.independentCorrect} of ${summary.independent} correct without help")
            }
            Text("${summary.newlyRetained} newly retained")
            if (summary.newlyRetained == 0 && summary.introduced.isNotEmpty()) {
                Secondary("A word counts as retained after correct recall on three days and a check a week later.")
            }
        }
        // A real use outside the app while the word is fresh; it is offered, never checked.
        summary.introduced.lastOrNull()?.let {
            Text("Try it today: use “${it.lemma}” once in a message or a conversation of your own.")
        }
        summary.focus?.let { Text("Next focus: ${it.lemma}. It will come back soon.") }
        if (summary.dueTomorrow > 0) {
            Secondary("Next: ${ReportText.count(summary.dueTomorrow, "word comes", "words come")} back tomorrow.")
        } else {
            Secondary("Next: nothing is scheduled for tomorrow yet.")
        }
        PrimaryButton("Finish session", onDone)
        LinkButton("Study a little more", onMore)
    }
}
