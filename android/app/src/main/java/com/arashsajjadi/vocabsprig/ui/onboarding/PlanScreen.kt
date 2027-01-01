package com.arashsajjadi.vocabsprig.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.IdSource
import com.arashsajjadi.vocabsprig.learning.CUSTOM_PROFILE
import com.arashsajjadi.vocabsprig.learning.Feasibility
import com.arashsajjadi.vocabsprig.learning.GoalCount
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.learning.SchedulerConfig
import com.arashsajjadi.vocabsprig.learning.SenseState
import com.arashsajjadi.vocabsprig.learning.StudyDay
import com.arashsajjadi.vocabsprig.reports.ReportText
import com.arashsajjadi.vocabsprig.ui.common.DateRangeDialog
import com.arashsajjadi.vocabsprig.ui.common.ChoiceRow
import com.arashsajjadi.vocabsprig.ui.common.Heading
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.theme.Spacing
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** A first plan that fits: about two new words a day at 20 minutes, reviews included (see [Feasibility]). */
private const val DEFAULT_TARGET = 100
private const val DEFAULT_DAYS = 60
private const val DEFAULT_MINUTES = 20
private val MINUTE_CHOICES = listOf(10, 20, 30, 45, 60, 90)

/** Interval ratios follow from the FSRS-6 forgetting curve with its default parameters. */
private val RETENTION_CHOICES = listOf(
    0.85 to "Less work: gaps between reviews almost twice as long, and more forgotten words.",
    SchedulerConfig.DEFAULT_RETENTION to "Recommended balance.",
    0.95 to "Much more work: gaps between reviews are about 40% as long.",
)
private val DAY_NAMES = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

private data class PlanData(
    val current: GoalSpec?,
    val collections: List<Pair<String, String>>,
    val collectionSizes: Map<String, Int>,
    val profileSize: Int,
    val states: List<SenseState>,
    val collectionWords: Map<String, Set<String>>,
    val zone: ZoneId,
    val today: Long,
    /** Measured from the learner's history, or null. */
    val secondsPerNew: Int?,
)

/** U03: target, time and source, with an honest feasibility check before anything is promised. */
@Composable
fun PlanScreen(
    graph: AppGraph,
    profileId: String,
    chosenDialect: String?,
    chosenExamName: String?,
    chosenTaskTags: List<String>?,
    onSaved: () -> Unit,
) {
    val data by produceState<PlanData?>(null, profileId) {
        val collections = graph.content.collections()
        val states = graph.store.allSenseStates().values
        val current = graph.store.activeGoal()
        val zone = graph.clock.zone()
        value = PlanData(
            current = current,
            collections = collections.map { it.id to it.title },
            collectionSizes = collections.associate { it.id to graph.content.practisableCount(it.id) },
            profileSize = graph.content.candidates(
                GoalSpec("", 0, profileId, GoalMetric.OPEN_PRACTICE, 0, DEFAULT_MINUTES, 127, 0),
            ).size,
            states = states.toList(),
            collectionWords = collections.associate { it.id to graph.content.collectionSenseIds(it.id).toSet() },
            zone = StudyDay.zoneOf(graph.store.learner().zone),
            today = StudyDay.of(graph.clock.nowMs(), zone),
            secondsPerNew = graph.store.studyPace(graph.clock.nowMs()),
        )
    }
    val plan = data ?: return LoadingState()
    val goal = plan.current

    var metric by rememberSaveable { mutableStateOf(goal?.metric ?: GoalMetric.RETAINED) }
    var target by rememberSaveable { mutableStateOf((goal?.target?.takeIf { it > 0 } ?: DEFAULT_TARGET).toString()) }
    var days by rememberSaveable {
        mutableStateOf((goal?.deadlineDay?.let { (it - plan.today + 1).coerceAtLeast(1) } ?: DEFAULT_DAYS.toLong()).toString())
    }
    var minutes by rememberSaveable { mutableIntStateOf(goal?.minutesPerDay ?: DEFAULT_MINUTES) }
    var mask by rememberSaveable { mutableIntStateOf(goal?.daysMask ?: 0x7F) }
    var awayFrom by rememberSaveable { mutableStateOf(goal?.awayFromDay) }
    var awayTo by rememberSaveable { mutableStateOf(goal?.awayToDay) }
    var pickingAway by rememberSaveable { mutableStateOf(false) }
    var collection by rememberSaveable { mutableStateOf(goal?.collectionIds?.firstOrNull()) }
    var retention by rememberSaveable { mutableDoubleStateOf(goal?.retention ?: SchedulerConfig.DEFAULT_RETENTION) }
    var more by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val dayCount = days.toIntOrNull()?.takeIf { it in 1..3650 }
    val targetCount = target.toIntOrNull()?.takeIf { it in 1..100_000 }
    val numeric = metric == GoalMetric.RETAINED || metric == GoalMetric.INTRODUCED
    val available = collection?.let { plan.collectionSizes[it] } ?: plan.profileSize

    val draft = GoalSpec(
        goalId = goal?.goalId ?: "",
        revision = 0,
        profileId = profileId,
        metric = metric,
        target = when {
            numeric -> targetCount ?: 0
            metric == GoalMetric.COLLECTION_COVERAGE -> available
            else -> 0
        },
        minutesPerDay = minutes,
        daysMask = mask,
        startDay = goal?.startDay ?: plan.today,
        deadlineDay = if (metric == GoalMetric.OPEN_PRACTICE) null else dayCount?.let { plan.today + it - 1 },
        collectionIds = listOfNotNull(collection),
        dialect = chosenDialect ?: goal?.dialect ?: "en-CA",
        retention = retention,
        examName = if (profileId == CUSTOM_PROFILE) (chosenExamName ?: goal?.examName.orEmpty()).trim() else "",
        taskTags = if (profileId == CUSTOM_PROFILE) chosenTaskTags ?: goal?.taskTags.orEmpty() else emptyList(),
        awayFromDay = awayFrom,
        awayToDay = awayTo,
    )
    val words = draft.collectionIds.takeIf { it.isNotEmpty() }?.flatMapTo(mutableSetOf()) { plan.collectionWords[it].orEmpty() }
    val done = GoalCount.done(plan.states, draft, plan.zone, words)
    val remaining = (draft.target - done).coerceAtLeast(0)
    val overdue = plan.states.sumOf { state -> state.memory.values.count { it.dueDay < plan.today } }
    val pace = plan.secondsPerNew ?: Feasibility.SECONDS_PER_NEW_SENSE
    val assessment = Feasibility.assess(draft, remaining, plan.today, pace, overdue)
    val valid = mask and 0x7F != 0 && (!numeric || targetCount != null) &&
        (metric == GoalMetric.OPEN_PRACTICE || dayCount != null) &&
        (metric != GoalMetric.COLLECTION_COVERAGE || collection != null)

    if (pickingAway) {
        DateRangeDialog(
            initial = draft.away.takeUnless { it.isEmpty() },
            selectable = { it >= plan.today },
            confirm = "Set",
            onDismiss = { pickingAway = false },
        ) {
            awayFrom = it.first
            awayTo = it.last
            pickingAway = false
        }
    }

    ScreenColumn {
        Heading("Your plan")
        if (numeric) {
            NumberField("New words", target, { target = it })
            if (targetCount != null && targetCount > available) {
                Secondary("This source has ${ReportText.count(available, "word")}, so a larger target cannot be reached.")
            }
        }
        if (metric != GoalMetric.OPEN_PRACTICE) {
            NumberField("Days", days, { days = it })
            dayCount?.let {
                Secondary("Ends ${shortDate(plan.today + it - 1)}")
            }
        }
        SectionTitle("Minutes a day")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            (MINUTE_CHOICES + minutes).distinct().sorted().forEach { choice ->
                FilterChip(minutes == choice, { minutes = choice }, { Text("$choice") })
            }
        }

        LinkButton(if (more) "Fewer options" else "More options", onClick = { more = !more })
        if (more) {
            SectionTitle("What to count")
            ChoiceRow(
                "Words retained", metric == GoalMetric.RETAINED, { metric = GoalMetric.RETAINED },
                "Recalled on three days and again a week later.",
            )
            ChoiceRow("Words met", metric == GoalMetric.INTRODUCED, { metric = GoalMetric.INTRODUCED })
            ChoiceRow("A whole word list", metric == GoalMetric.COLLECTION_COVERAGE, { metric = GoalMetric.COLLECTION_COVERAGE })
            ChoiceRow("No target", metric == GoalMetric.OPEN_PRACTICE, { metric = GoalMetric.OPEN_PRACTICE }, "Open practice.")

            SectionTitle("Words from")
            ChoiceRow(
                "All words for this goal", collection == null, { collection = null },
                "${ReportText.number(plan.profileSize)} available",
            )
            plan.collections.forEach { (id, title) ->
                ChoiceRow(title, collection == id, { collection = id }, ReportText.count(plan.collectionSizes[id] ?: 0, "word"))
            }

            SectionTitle("Study days")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                DAY_NAMES.forEachIndexed { index, name ->
                    FilterChip(mask and (1 shl index) != 0, { mask = mask xor (1 shl index) }, { Text(name) })
                }
            }

            SectionTitle("Days away")
            Secondary("A trip or a busy spell you already know about. The plan leaves these days out.")
            val away = draft.away
            if (away.isEmpty()) {
                LinkButton("Add days away", onClick = { pickingAway = true })
            } else {
                Text("${shortDate(away.first)} to ${shortDate(away.last)}")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    LinkButton("Change days away", onClick = { pickingAway = true })
                    LinkButton("Remove days away", onClick = { awayFrom = null; awayTo = null })
                }
            }

            SectionTitle("How well to remember")
            RETENTION_CHOICES.forEach { (value, note) ->
                ChoiceRow("${(value * 100).roundToInt()}% recall at review time", retention == value, { retention = value }, note)
            }
        }

        if (valid && metric != GoalMetric.OPEN_PRACTICE) {
            Panel {
                if (assessment.feasible) {
                    Text("Your goal needs about ${assessment.newPerDayNeeded} new words per study day.")
                    val possible = ReportText.count(assessment.newPerDayPossible, "new word")
                    Secondary("With reviews, $minutes minutes a day is enough for about $possible a day.")
                } else {
                    Text("This does not fit: it needs ${assessment.newPerDayNeeded} new words a day.")
                    Text("With reviews, $minutes minutes a day is enough for about ${assessment.newPerDayPossible}.")
                    assessment.options.forEach { option ->
                        when (option) {
                            is Feasibility.Option.SmallerTarget ->
                                if (numeric) LinkButton("Aim for ${option.target} words", { target = option.target.toString() })
                            is Feasibility.Option.LaterDeadline ->
                                LinkButton("Take ${option.deadlineDay - plan.today + 1} days", {
                                    days = (option.deadlineDay - plan.today + 1).toString()
                                })
                            is Feasibility.Option.MoreMinutes ->
                                if (option.minutesPerDay <= 240) {
                                    LinkButton("Study ${option.minutesPerDay} minutes a day", { minutes = option.minutesPerDay })
                                }
                            Feasibility.Option.OpenPractice -> LinkButton("Switch to open practice", { metric = GoalMetric.OPEN_PRACTICE })
                        }
                    }
                    Secondary("You can also keep this plan and see how far you get.")
                }
            }
        }

        // Why Save is not available yet.
        if (!valid) {
            val problem = when {
                numeric && targetCount == null -> "Enter a number of words from 1 to 100,000."
                metric != GoalMetric.OPEN_PRACTICE && dayCount == null -> "Enter a number of days from 1 to 3,650."
                mask and 0x7F == 0 -> "Choose at least one study day."
                else -> "Choose a collection to cover."
            }
            Text(problem, color = MaterialTheme.colorScheme.error)
        }
        PrimaryButton("Save plan", enabled = valid, onClick = {
            scope.launch {
                graph.store.setGoal(draft.copy(goalId = draft.goalId.ifEmpty { IdSource.RANDOM.next() }))
                onSaved()
            }
        })
    }
}

private fun shortDate(day: Long): String =
    LocalDate.ofEpochDay(day).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

@Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { text -> onChange(text.filter(Char::isDigit).take(6)) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )
}
