package com.arashsajjadi.vocabsprig.ui.progress

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.arashsajjadi.vocabsprig.learning.Channel
import com.arashsajjadi.vocabsprig.learning.Skill
import com.arashsajjadi.vocabsprig.reports.FilterOptions
import com.arashsajjadi.vocabsprig.reports.Option
import com.arashsajjadi.vocabsprig.reports.ReportChoice
import com.arashsajjadi.vocabsprig.reports.ReportRange
import com.arashsajjadi.vocabsprig.reports.ReportText
import com.arashsajjadi.vocabsprig.ui.common.AppDialog
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.theme.Spacing

private const val DAY_MS = 24L * 60 * 60 * 1000

/** Narrow enough for the three buttons to share a phone's width. */
private val PADDING = PaddingValues(horizontal = 14.dp)

/** Range and profile on the screen; collection, topic, channel and skill one tap further. */
@Composable
fun FilterBar(
    range: ReportRange,
    onRange: (ReportRange) -> Unit,
    choice: ReportChoice,
    onChoice: (ReportChoice) -> Unit,
    options: FilterOptions?,
    today: Long,
) {
    var picking by rememberSaveable { mutableStateOf(false) }
    var filtering by rememberSaveable { mutableStateOf(false) }
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalArrangement = Arrangement.spacedBy(Spacing.xxs),
    ) {
        val ranges = listOf(ReportRange.Session, ReportRange.Today) +
            ReportRange.PRESET_DAYS.map { ReportRange.Days(it) } + ReportRange.AllTime
        Menu(
            rangeLabel(range), "Period",
            ranges.map { rangeLabel(it) to { onRange(it) } } + ("Custom dates…" to { picking = true }),
        )
        val profiles = options?.profiles.orEmpty()
        Menu(
            profiles.firstOrNull { it.id == choice.profileId }?.title ?: "All profiles", "Profile",
            listOf("All profiles" to { onChoice(choice.copy(profileId = null)) }) +
                profiles.map { it.title to { onChoice(choice.copy(profileId = it.id)) } },
        )
        val extra = listOfNotNull(choice.collectionId, choice.topicId, choice.channel, choice.skill).size
        OutlinedButton(onClick = { filtering = true }, modifier = Modifier.heightIn(min = 48.dp), contentPadding = PADDING) {
            Text(if (extra == 0) "Filters" else "Filters ($extra)")
        }
    }
    if (picking) {
        CustomRangeDialog(range, today, onDismiss = { picking = false }) {
            picking = false
            onRange(it)
        }
    }
    if (filtering && options != null) {
        FilterDialog(choice, onChoice, options) { filtering = false }
    }
}

fun rangeLabel(range: ReportRange): String = when (range) {
    ReportRange.Session -> "Last session"
    ReportRange.Today -> "Today"
    is ReportRange.Days -> "${range.count} days"
    ReportRange.AllTime -> "All time"
    is ReportRange.Custom -> "${ReportText.date(range.fromDay)} – ${ReportText.date(range.toDay)}"
}

private fun channelLabel(channel: Channel) = when (channel) {
    Channel.PRODUCTIVE -> "Recall (producing the word)"
    Channel.RECEPTIVE -> "Recognition (understanding it)"
}

@Composable
private fun Menu(label: String, name: String, options: List<Pair<String, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { open = true },
            modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "$name: $label" },
            contentPadding = PADDING,
        ) {
            Text(label)
            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (text, pick) ->
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        open = false
                        pick()
                    },
                )
            }
        }
    }
}

@Composable
private fun FilterDialog(choice: ReportChoice, onChoice: (ReportChoice) -> Unit, options: FilterOptions, onDone: () -> Unit) {
    fun named(all: String, list: List<Option>, id: String?) = list.firstOrNull { it.id == id }?.title ?: all
    AppDialog(
        onDismissRequest = onDone,
        title = { Text("Filters") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Secondary("A word in two collections is still counted once.")
                Menu(
                    named("All collections", options.collections, choice.collectionId), "Collection",
                    listOf("All collections" to { onChoice(choice.copy(collectionId = null)) }) +
                        options.collections.map { it.title to { onChoice(choice.copy(collectionId = it.id)) } },
                )
                Menu(
                    named("All topics", options.topics, choice.topicId), "Topic",
                    listOf("All topics" to { onChoice(choice.copy(topicId = null)) }) +
                        options.topics.map { it.title to { onChoice(choice.copy(topicId = it.id)) } },
                )
                Menu(
                    choice.channel?.let(::channelLabel) ?: "Recall and recognition", "Memory channel",
                    listOf("Recall and recognition" to { onChoice(choice.copy(channel = null)) }) +
                        Channel.entries.map { channelLabel(it) to { onChoice(choice.copy(channel = it)) } },
                )
                Menu(
                    choice.skill?.let(ReportText::skillName) ?: "All skills", "Skill",
                    listOf("All skills" to { onChoice(choice.copy(skill = null)) }) +
                        Skill.entries.map { ReportText.skillName(it) to { onChoice(choice.copy(skill = it)) } },
                )
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text("Done") } },
        dismissButton = {
            TextButton(onClick = {
                onChoice(ReportChoice(profileId = choice.profileId))
                onDone()
            }) { Text("Clear") }
        },
    )
}

/** Both dates are included, and only days up to today can be picked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomRangeDialog(current: ReportRange, today: Long, onDismiss: () -> Unit, onPick: (ReportRange) -> Unit) {
    val custom = current as? ReportRange.Custom
    val state = rememberDateRangePickerState(
        initialSelectedStartDateMillis = custom?.let { it.fromDay * DAY_MS },
        initialSelectedEndDateMillis = custom?.let { it.toDay * DAY_MS },
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= today * DAY_MS
        },
    )
    val start = state.selectedStartDateMillis
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = start != null,
                onClick = {
                    val from = Math.floorDiv(start!!, DAY_MS)
                    val to = state.selectedEndDateMillis?.let { Math.floorDiv(it, DAY_MS) } ?: from
                    onPick(ReportRange.Custom(from, to))
                },
            ) { Text("Show") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) {
        DateRangePicker(state, Modifier.weight(1f))
    }
}
