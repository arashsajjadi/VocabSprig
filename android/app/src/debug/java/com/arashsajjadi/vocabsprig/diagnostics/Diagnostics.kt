package com.arashsajjadi.vocabsprig.diagnostics

import android.os.Debug
import android.os.Process
import android.os.SystemClock
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.learning.AnswerRecorded
import com.arashsajjadi.vocabsprig.learning.Feasibility
import com.arashsajjadi.vocabsprig.learning.Projector
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.session.ItemState
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.time.LocalDate

/** A titled list of facts. Words are shown by catalogue id or headword; nothing the learner wrote. */
data class Section(val title: String, val lines: List<String>)

/**
 * The debug-build panel of section 17.2: why items were chosen, what each answer did to memory, the plan,
 * the last reminder decision and exchange, what is loaded, and the cost of the process.
 */
object Diagnostics {
    const val AVAILABLE = true
    private const val ANSWERS = 5

    @Composable
    fun Screen(graph: AppGraph) {
        var refresh by remember { mutableIntStateOf(0) }
        val sections by produceState<List<Section>?>(null, refresh) { value = withContext(Dispatchers.IO) { report(graph) } }
        val shown = sections ?: return LoadingState()
        ScreenColumn {
            LinkButton("Refresh", { refresh++ })
            SelectionContainer {
                androidx.compose.foundation.layout.Column {
                    shown.forEach { section ->
                        SectionTitle(section.title)
                        section.lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    }
                }
            }
        }
    }

    suspend fun report(graph: AppGraph): List<Section> = listOf(
        lesson(graph), answers(graph), plan(graph), background(graph), engines(graph), process(),
    )

    private suspend fun label(graph: AppGraph, senseId: String): String =
        graph.content.database().dao().sense(senseId)?.lemma ?: "own word ${senseId.takeLast(6)}"

    private suspend fun lesson(graph: AppGraph): Section {
        val dao = graph.learnerDatabase.dao()
        val session = dao.openSession() ?: return Section("Current lesson: why each item", listOf("No lesson is open."))
        val json = Json { ignoreUnknownKeys = true }
        val lines = dao.items(session.id).map { item ->
            val state = json.decodeFromString(ItemState.serializer(), item.payload)
            val word = item.senseId?.let { label(graph, it) }.orEmpty()
            "${item.position + 1}. ${item.kind} $word ${item.exerciseId.orEmpty()} · ${state.step.reason} · " +
                "${item.purpose} · ${item.status}"
        }
        return Section("Current lesson: why each item", lines)
    }

    /** Each recent answer with the memory of its channel before and after it, recomputed from the log. */
    private suspend fun answers(graph: AppGraph): Section {
        val events = Projector.ordered(graph.store.events())
        val recent = events.indices.filter { events[it] is AnswerRecorded }.takeLast(ANSWERS)
        val lines = recent.reversed().flatMap { index ->
            val answer = events[index] as AnswerRecorded
            val channel = answer.channel
            fun memory(upTo: Int): String {
                val state = Projector.project(events.subList(0, upTo)).sense(answer.senseId)
                val memory = channel?.let(state.memory::get) ?: return "none"
                return "stability %.2f d, difficulty %.2f, due %s"
                    .format(memory.stability, memory.difficulty, LocalDate.ofEpochDay(memory.dueDay))
            }
            listOf(
                "${label(graph, answer.senseId)} · ${answer.exercise} · $channel · ${answer.result}" +
                    (if (answer.hintUsed) " with a hint" else "") + " · ${answer.purpose}",
                "  before: ${memory(index)}",
                "  after: ${memory(index + 1)}",
            )
        }
        return Section("Recent answers: evidence and schedule", lines.ifEmpty { listOf("No answers yet.") })
    }

    private suspend fun plan(graph: AppGraph): Section {
        val goal = graph.store.activeGoal() ?: return Section("Goal feasibility", listOf("No goal."))
        val projection = Projector.project(graph.store.events())
        val retained = projection.senses.values.count { it.isNewlyRetained }
        val result = Feasibility.assess(goal, (goal.target - retained).coerceAtLeast(0), StudyDay.of(graph.clock.nowMs(), graph.clock.zone()))
        return Section(
            "Goal feasibility",
            listOf(
                "${goal.profileId}: ${goal.metric} ${goal.target}, ${goal.minutesPerDay} min/day, newly retained $retained",
                "study days left ${result.introductionDays ?: "open"}, new per day needed ${result.newPerDayNeeded}, " +
                    "possible ${result.newPerDayPossible}, feasible ${result.feasible}",
            ),
        )
    }

    private suspend fun background(graph: AppGraph): Section {
        val receipt = graph.learnerDatabase.dao().allReceipts().firstOrNull()
        return Section(
            "Reminders and exchange",
            listOf(
                "Last reminder decision: ${graph.reminderPrefs.current().lastDecision ?: "none"}",
                receipt?.let {
                    "Last export: ${LocalDate.ofEpochDay(StudyDay.of(it.createdAt, graph.clock.zone()))} to " +
                        "…${it.peerId.takeLast(6)}, ${if (it.acknowledgedAt == null) "not acknowledged" else "acknowledged"}"
                } ?: "Nothing exported yet.",
            ),
        )
    }

    private fun engines(graph: AppGraph): Section {
        val state = graph.tutor.state.read()
        val lines = mutableListOf("Loaded now: ${graph.coordinator.loadedKey ?: "nothing"}")
        lines += "Prefer the main processor: ${state.preferCpu}; marked unsafe: ${state.unsafe.ifEmpty { "none" }}"
        state.tuning?.let { tuning ->
            lines += "Chosen: ${tuning.compute} (${tuning.threads ?: "default"} threads), cold ${tuning.coldMs} ms, " +
                "median ${tuning.medianMs} ms, ${if (tuning.complete) "all options tried" else "time ran out"}"
            tuning.measurements.forEach { m ->
                lines += "  claimed ${m.compute}: " +
                    (m.failure?.let { "failed, $it" } ?: "verified ${m.correct}/${m.total}, median ${m.medianMs} ms")
            }
        } ?: run { lines += "No tuning measured." }
        return Section("Engines: claimed and verified", lines)
    }

    private fun process(): Section {
        val memory = Debug.MemoryInfo().also(Debug::getMemoryInfo)
        val runtime = Runtime.getRuntime()
        return Section(
            "Process",
            listOf(
                "Running for ${(SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()) / 1000} s",
                "PSS ${memory.totalPss / 1024} MB, Java heap ${(runtime.totalMemory() - runtime.freeMemory()) / 1_048_576} MB",
            ),
        )
    }
}
