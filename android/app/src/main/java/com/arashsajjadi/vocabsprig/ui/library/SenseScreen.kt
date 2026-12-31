package com.arashsajjadi.vocabsprig.ui.library

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.content.SenseDetail
import com.arashsajjadi.vocabsprig.learning.Lifecycle
import com.arashsajjadi.vocabsprig.learning.SenseState
import com.arashsajjadi.vocabsprig.speech.VoiceStatus
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.NoticeState
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.common.SenseBody
import com.arashsajjadi.vocabsprig.ui.common.SenseHeader
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.launch

private const val DAY_MS = 24L * 60 * 60 * 1000

private data class SenseData(val detail: SenseDetail?, val state: SenseState?)

/** U18. Reading a meaning here is recorded, so a later blind check is not measuring a fresh memory of this page. */
@Composable
fun SenseScreen(graph: AppGraph, senseId: String, onBack: () -> Unit) {
    var version by remember { mutableIntStateOf(0) }
    val data by produceState<SenseData?>(null, senseId, version) {
        value = SenseData(graph.content.detail(senseId), graph.store.senseState(senseId))
    }
    val voice by graph.speaker.status.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { graph.speaker.start() }

    val loaded = data ?: return LoadingState()
    val detail = loaded.detail
        ?: return NoticeState("Word not found", "It may have been removed from your sources.", "Back", onBack)
    val state = loaded.state!!

    LaunchedEffect(senseId) {
        val seen = state.exposedAtMs
        if (state.instructedAtMs == null && (seen == null || graph.clock.nowMs() - seen > DAY_MS)) {
            graph.store.expose(senseId)
        }
    }

    ScreenColumn {
        SenseHeader(detail.sense)
        SenseBody(detail, onSpeak = if (voice == VoiceStatus.READY) { text -> graph.speaker.speak(text) } else null)
        if (detail.sense.forms.isNotEmpty()) Secondary("Forms: ${detail.sense.forms.joinToString()}")
        if (detail.topics.isNotEmpty()) Secondary("Topics: ${detail.topics.joinToString { it.title }}")
        SectionTitle("Your progress")
        Text(describe(state))
        SecondaryButton(if (state.saved) "Remove from saved words" else "Save word", onClick = {
            scope.launch {
                graph.store.setSaved(senseId, !state.saved)
                version++
            }
        })
    }
}

private fun describe(state: SenseState): String {
    val status = when (state.lifecycle) {
        Lifecycle.UNASSESSED -> "Not studied yet"
        Lifecycle.LEARNING -> "Learning"
        Lifecycle.CONSOLIDATING -> "Consolidating"
        Lifecycle.RETAINED -> "Retained"
        Lifecycle.LAPSED -> "Needs review"
        Lifecycle.RELEARNING -> "Relearning"
    }
    val due = state.memory.values.minOfOrNull { it.dueDay }?.let {
        " · next review ${LocalDate.ofEpochDay(it).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))}"
    }.orEmpty()
    return status + due
}
