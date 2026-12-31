package com.arashsajjadi.vocabsprig.ui.library

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.content.Sense
import com.arashsajjadi.vocabsprig.data.content.SenseDetail
import com.arashsajjadi.vocabsprig.data.content.SourceEntity
import com.arashsajjadi.vocabsprig.data.learner.AttemptEntity
import com.arashsajjadi.vocabsprig.data.sources.SourceIds
import com.arashsajjadi.vocabsprig.exercises.ExerciseType
import com.arashsajjadi.vocabsprig.learning.AnswerResult
import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.Lifecycle
import com.arashsajjadi.vocabsprig.learning.SenseState
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.NavRow
import com.arashsajjadi.vocabsprig.ui.common.NoticeState
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.common.SenseBody
import com.arashsajjadi.vocabsprig.ui.common.SenseHeader
import com.arashsajjadi.vocabsprig.ui.common.ValueRow
import com.arashsajjadi.vocabsprig.ui.common.rememberSpeak
import com.arashsajjadi.vocabsprig.ui.today.plural
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.launch

private const val DAY_MS = 24L * 60 * 60 * 1000
private const val HISTORY = 10

private data class SenseData(
    val detail: SenseDetail?,
    val state: SenseState,
    val meanings: List<Sense>,
    val source: SourceEntity?,
    val history: List<AttemptEntity>,
)

/** U18. Reading a meaning here is recorded, so a later blind check is not measuring a fresh memory of this page. */
@Composable
fun SenseScreen(
    graph: AppGraph,
    senseId: String,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onEdit: (String) -> Unit,
    onAskTutor: (String) -> Unit,
    onPronounce: (String) -> Unit,
    onPractise: (String) -> Unit,
) {
    var version by remember { mutableIntStateOf(0) }
    val data by produceState<SenseData?>(null, senseId, version) {
        val detail = graph.content.detail(senseId)
        value = SenseData(
            detail = detail,
            state = graph.store.senseState(senseId),
            meanings = detail?.let { graph.content.otherMeanings(it.sense) }.orEmpty(),
            source = detail?.let { graph.content.sourceOf(it.sense) },
            history = graph.learnerDatabase.dao().recentAttempts(senseId, HISTORY),
        )
    }
    val speak = rememberSpeak(graph)
    val scope = rememberCoroutineScope()

    val loaded = data ?: return LoadingState()
    val detail = loaded.detail
        ?: return NoticeState("Word not found", "It may have been removed from your sources.", "Back", onBack)
    val state = loaded.state

    LaunchedEffect(senseId) {
        val seen = state.exposedAtMs
        if (state.instructedAtMs == null && (seen == null || graph.clock.nowMs() - seen > DAY_MS)) {
            graph.store.expose(senseId)
        }
    }

    ScreenColumn {
        SenseHeader(detail.sense)
        SenseBody(detail, onSpeak = speak)
        SecondaryButton("Practise this word", onClick = { onPractise(senseId) })
        SecondaryButton("Practise saying it", onClick = { onPronounce(senseId) })
        if (detail.sense.forms.isNotEmpty()) Secondary("Forms: ${detail.sense.forms.joinToString()}")
        if (detail.topics.isNotEmpty()) Secondary("Topics: ${detail.topics.joinToString { it.title }}")

        if (loaded.meanings.isNotEmpty()) {
            SectionTitle("Other meanings")
            loaded.meanings.forEach { other ->
                NavRow(
                    listOfNotNull(other.lemma, other.pos?.replace('_', ' ')).joinToString(" · "),
                    onClick = { onOpen(other.id) },
                    detail = other.definition,
                )
            }
        }

        SectionTitle("Your progress")
        Text(describe(state))
        Evidence(state)
        SecondaryButton("Ask the tutor", onClick = { onAskTutor(senseId) })
        if (senseId.startsWith(SourceIds.LOCAL_PREFIX)) SecondaryButton("Edit entry", onClick = { onEdit(senseId) })
        SecondaryButton(if (state.saved) "Remove from saved words" else "Save word", onClick = {
            scope.launch {
                graph.store.setSaved(senseId, !state.saved)
                version++
            }
        })

        if (loaded.history.isNotEmpty()) {
            SectionTitle("History")
            loaded.history.forEach { HistoryRow(it, graph.clock.zone()) }
        }

        SectionTitle("Source")
        val source = loaded.source
        if (source == null) {
            Secondary(detail.sense.sourceLabel ?: "Added by you.")
        } else {
            Secondary("${source.title}, revision ${source.revision}. ${source.license}.")
            Secondary("Entry revision ${detail.sense.revision}.")
        }
    }
}

@Composable
private fun Evidence(state: SenseState) {
    Channel.entries.forEach { channel ->
        val memory = state.memory[channel] ?: return@forEach
        val label = if (channel == Channel.RECEPTIVE) "Recognising" else "Producing"
        ValueRow(label, "${memory.reps} ${plural(memory.reps, "review")}, next ${date(memory.dueDay)}")
    }
    state.skills.forEach { (skill, tally) ->
        ValueRow(skill.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }, "${tally.successes} of ${tally.attempts} right")
    }
}

@Composable
private fun HistoryRow(attempt: AttemptEntity, zone: ZoneId) {
    val title = ExerciseType.of(attempt.exercise)?.title ?: attempt.exercise
    val result = when (runCatching { AnswerResult.valueOf(attempt.result) }.getOrNull()) {
        AnswerResult.CORRECT -> "right"
        AnswerResult.INCORRECT -> "not yet"
        AnswerResult.DONT_KNOW -> "didn't know"
        AnswerResult.SKIPPED -> "skipped"
        else -> "not scored"
    }
    val day = Instant.ofEpochMilli(attempt.occurredAt).atZone(zone).toLocalDate()
    Text(
        "${day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))} · $title · $result",
        style = MaterialTheme.typography.bodyMedium,
    )
}

private fun date(day: Long): String = LocalDate.ofEpochDay(day).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

private fun describe(state: SenseState): String {
    val status = when (state.lifecycle) {
        Lifecycle.UNASSESSED -> "Not studied yet"
        Lifecycle.LEARNING -> "Learning"
        Lifecycle.CONSOLIDATING -> "Consolidating"
        Lifecycle.RETAINED -> "Retained"
        Lifecycle.LAPSED -> "Needs review"
        Lifecycle.RELEARNING -> "Relearning"
    }
    val due = state.memory.values.minOfOrNull { it.dueDay }?.let { " · next review ${date(it)}" }.orEmpty()
    return status + due
}
