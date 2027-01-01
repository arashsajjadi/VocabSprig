package com.arashsajjadi.vocabsprig.ui.session

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.exercises.Closeness
import com.arashsajjadi.vocabsprig.exercises.ExerciseType
import com.arashsajjadi.vocabsprig.exercises.Interaction
import com.arashsajjadi.vocabsprig.exercises.Response
import com.arashsajjadi.vocabsprig.learning.AnswerResult
import com.arashsajjadi.vocabsprig.learning.Rating
import com.arashsajjadi.vocabsprig.learning.Reason
import com.arashsajjadi.vocabsprig.learning.TierProbe
import com.arashsajjadi.vocabsprig.session.Feedback
import com.arashsajjadi.vocabsprig.session.ItemView
import com.arashsajjadi.vocabsprig.tutor.TutorHandoff
import com.arashsajjadi.vocabsprig.ui.common.AppDialog
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.theme.LocalStatusColors
import com.arashsajjadi.vocabsprig.ui.theme.Spacing
import kotlinx.coroutines.launch

@Composable
fun QuestionView(
    graph: AppGraph,
    item: ItemView.Question,
    position: Int,
    canSpeak: Boolean,
    model: SessionViewModel,
    onCheckWriting: ((TutorHandoff) -> Unit)?,
    modifier: Modifier,
) {
    val exercise = item.exercise
    val interaction = exercise.type.interaction
    if (interaction == Interaction.WRITE || interaction == Interaction.SPEAK || interaction == Interaction.DIALOGUE) {
        val production = ItemView.Production(exercise, item.state, listOfNotNull(item.sense), item.passage)
        ProductionView(graph, production, position, canSpeak, model, onCheckWriting, modifier)
        return
    }
    // Keyed by item and attempt so typed input survives rotation but not the next question.
    key(position, exercise.id, item.state.attemptIndex) {
        var choice by rememberSaveable { mutableIntStateOf(item.state.choice ?: -1) }
        var typed by rememberSaveable {
            mutableStateOf(item.state.typed ?: if (interaction == Interaction.CORRECTION) exercise.payload.text.orEmpty() else "")
        }
        var arranged by rememberSaveable { mutableStateOf(item.state.arranged.joinToString(",")) }
        var explainOpen by rememberSaveable { mutableStateOf(false) }
        var reportOpen by rememberSaveable { mutableStateOf(false) }
        val answered = item.feedback != null
        val order = arranged.split(',').mapNotNull { it.toIntOrNull() }
        var matched by rememberSaveable {
            mutableStateOf(item.state.matched.entries.joinToString(",") { "${it.key}:${it.value}" })
        }
        val matches = matched.split(',').filter { ':' in it }
            .associate { pair -> pair.substringBefore(':').toInt() to pair.substringAfter(':').toInt() }
        // Guided recall and a retry of a missed gap offer the words to choose from. Both are practice only.
        val scaffold = interaction == Interaction.TYPED && exercise.payload.options.isNotEmpty() &&
            (item.state.step.guided || item.state.attemptIndex > 1)
        val options = exercise.payload.options
        // Shown in this item's own order, so the place of an answer gives nothing away.
        val optionOrder = item.state.order.takeIf { it.size == options.size && it.toSet() == options.indices.toSet() }
            ?: options.indices.toList()

        fun response(): Response? = if (scaffold) choice.takeIf { it >= 0 }?.let(Response::Choice) else when (interaction) {
            Interaction.CHOICE -> if (choice >= 0) Response.Choice(choice) else null
            Interaction.TYPED, Interaction.DICTATION, Interaction.CORRECTION ->
                typed.takeIf { it.isNotBlank() }?.let(Response::Typed)
            Interaction.ORDER -> if (order.size == exercise.payload.parts.size) Response.Order(order) else null
            Interaction.MATCH -> if (matches.size == exercise.payload.parts.size) Response.Matches(matches) else null
            else -> null
        }
        // The starting-point check shows no result after a question, so it moves on rather than "checks".
        val placement = item.state.step.reason == Reason.PLACEMENT
        var guessed by rememberSaveable { mutableStateOf(false) }
        fun check() = response()?.let { model.answer(it, guessed) } ?: Unit

        val audio = exercise.payload.audio
        // Showing the words of an audio-only item would give its answer away, so it can only be skipped.
        val unheard = audio != null && !canSpeak && !answered && exercise.type.usesAudio
        SessionLayout(
            modifier = modifier,
            cue = {
                if (!typingOnShortWindow()) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        // The check's title says why each word is here.
                        if (placement) Spacer(Modifier.weight(1f))
                        else Secondary(item.state.step.reason.label(), Modifier.weight(1f))
                        QuestionMenu(
                            graph, canSpeak,
                            onExplain = { explainOpen = !explainOpen },
                            onReport = { reportOpen = true },
                        )
                    }
                    if (explainOpen) Secondary(item.state.step.reason.explain())
                }
                item.passage?.let { PassageBlock(it.title, it.text, it.kind == "listening", answered, canSpeak, model) }
                val prompt = if (item.state.step.guided && scaffold) "Which word fits the gap?" else exercise.payload.prompt
                Text(prompt, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                val shownText = exercise.payload.text?.takeIf {
                    interaction != Interaction.CORRECTION && exercise.type != ExerciseType.DICTATION
                }
                if (audio != null) {
                    when {
                        canSpeak -> AudioButtons(
                            onPlay = { model.speak(audio, word = item.sense) },
                            onSlow = { model.speak(audio, slow = true, word = item.sense) },
                        )
                        unheard -> Secondary("Audio isn't available, so skip this one. Skipping doesn't count against you.")
                        !exercise.type.usesAudio -> Secondary("Audio isn't available, so the text is shown: $audio")
                    }
                } else if (placement && canSpeak) {
                    // Placement offers the question by ear too; hearing it changes nothing that is measured.
                    val spoken = shownText ?: exercise.payload.prompt
                    AudioButtons(onPlay = { model.speak(spoken) }, onSlow = { model.speak(spoken, slow = true) })
                }
                shownText?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
                // A word not yet taught is asked for with its meaning and first letter, so that one answer fits.
                if (item.state.step.cue) {
                    val definition = item.sense?.definition.takeIf { exercise.type != ExerciseType.DEFINITION_RECALL }
                    definition?.let { Secondary("Meaning: $it") }
                    exercise.payload.accepted.firstOrNull()?.take(1)?.let { Secondary("Starts with “$it”.") }
                } else if (exercise.type == ExerciseType.CLOZE && interaction == Interaction.TYPED && !scaffold) {
                    // Many words fit most sentences; with the meaning, one answer does.
                    item.sense?.definition?.takeIf { it !in exercise.payload.prompt }?.let { Secondary("Meaning: $it") }
                }
            },
            answer = {
                if (unheard) {
                    Unit
                } else if (scaffold) {
                    Choices(options, optionOrder, choice, answered, exercise.payload.correct, onSelect = { choice = it })
                } else when (interaction) {
                    Interaction.CHOICE -> Choices(
                        options, optionOrder, choice, answered, exercise.payload.correct,
                        onSelect = { choice = it },
                    )
                    Interaction.TYPED, Interaction.DICTATION -> AnswerField(
                        typed, { typed = it; model.interaction() }, enabled = !answered,
                        label = if (interaction == Interaction.DICTATION) "Type what you hear" else "Your answer",
                        singleLine = interaction == Interaction.TYPED,
                        onDone = ::check,
                    )
                    Interaction.CORRECTION -> AnswerField(
                        typed, { typed = it; model.interaction() }, enabled = !answered, label = "Corrected sentence", singleLine = false,
                        onDone = ::check,
                    )
                    Interaction.ORDER -> OrderAnswer(
                        exercise.payload.parts, item.state.order.ifEmpty { exercise.payload.parts.indices.toList() },
                        order, enabled = !answered,
                        onChange = { arranged = it.joinToString(",") },
                    )
                    Interaction.MATCH -> MatchAnswer(
                        definitions = exercise.payload.parts,
                        terms = exercise.payload.options,
                        shown = item.state.order.ifEmpty { exercise.payload.parts.indices.toList() },
                        chosen = if (answered) item.state.matched else matches,
                        answered = answered,
                        onChoose = { definition, term ->
                            // A term fits one meaning only, so choosing it again moves it.
                            val next = matches.filterValues { it != term }.filterKeys { it != definition } + (definition to term)
                            matched = next.entries.joinToString(",") { "${it.key}:${it.value}" }
                        },
                    )
                    else -> Unit
                }
                val synonym = item.state.synonymTried
                if (!answered && synonym != null) {
                    val first = exercise.payload.accepted.firstOrNull()?.take(1).orEmpty()
                    Secondary(
                        "“$synonym” fits the meaning, but this question is about a word starting with “$first”. Try again.",
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                if (placement) {
                    // Offered, never asked for: a lucky pick then counts neither way.
                    Row(
                        Modifier.fillMaxWidth().toggleable(guessed, role = Role.Checkbox, onValueChange = { guessed = it }),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        Checkbox(checked = guessed, onCheckedChange = null)
                        Text("I guessed this one", Modifier.padding(vertical = Spacing.sm))
                    }
                }
                val hint = exercise.payload.hint
                if (item.state.hintUsed && synonym == null && hint != null) Secondary("Hint: $hint")
                item.feedback?.let { Revealed { FeedbackSummary(it) } }
            },
            primary = {
                val feedback = item.feedback
                when {
                    feedback != null -> FeedbackActions(feedback, onProceed = { model.proceed(it) }, onRetry = { model.retry() })
                    unheard -> SecondaryButton("Skip", onClick = { model.skip() })
                    else -> {
                        val label = when {
                            !placement -> "Check answer"
                            // Only the last possible question is known to be the last before it is answered.
                            position >= TierProbe.MAX_PROMPTS -> "Finish"
                            else -> "Next"
                        }
                        PrimaryButton(label, onClick = ::check, enabled = response() != null)
                        if (interaction == Interaction.CORRECTION) {
                            SecondaryButton("No change needed", onClick = { model.answer(Response.Unchanged) })
                        }
                    }
                }
            },
            extra = {
                if (item.feedback == null && !unheard) {
                    if (exercise.payload.hint != null && !item.state.hintUsed && !item.state.step.cue &&
                        !scaffold && item.state.hintAllowed
                    ) {
                        LinkButton("Hint", { model.hint() })
                    }
                    LinkButton("I don't know", { model.answer(Response.DontKnow) })
                    LinkButton("Skip", { model.skip() })
                }
            },
        )
        if (reportOpen) ReportDialog(onDismiss = { reportOpen = false }) { category, note ->
            reportOpen = false
            model.report(category, note)
        }
    }
}

@Composable
fun AudioButtons(onPlay: () -> Unit, onSlow: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        androidx.compose.material3.FilledTonalButton(onClick = onPlay, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Default.PlayArrow, contentDescription = null)
            Text("Play")
        }
        TextButton(onClick = onSlow, modifier = Modifier.heightIn(min = 48.dp)) { Text("Play slowly") }
    }
}

@Composable
internal fun PassageBlock(
    title: String,
    text: String,
    listening: Boolean,
    answered: Boolean,
    canSpeak: Boolean,
    model: SessionViewModel,
) {
    Panel {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (listening && canSpeak) {
            AudioButtons(onPlay = { model.speak(text) }, onSlow = { model.speak(text, slow = true) })
            if (answered) PassageText(text) else Secondary("Listen, then answer. The transcript appears afterwards.")
        } else {
            if (listening) Secondary("Audio isn't available, so this is shown as text.")
            PassageText(text)
        }
    }
}

/** What is wanted now and then, kept out of the way of the question. */
@Composable
private fun QuestionMenu(graph: AppGraph, canSpeak: Boolean, onExplain: () -> Unit, onReport: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val settings by graph.settings.flow.collectAsStateWithLifecycle(null)
    val scope = rememberCoroutineScope()
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Default.MoreVert, "Question options") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Why this question?") }, onClick = { open = false; onExplain() })
            val autoPlay = settings?.autoPlayAudio
            if (canSpeak && autoPlay != null) {
                DropdownMenuItem(
                    text = { Text("Play audio automatically") },
                    // Read out as on or off; the tick alone said nothing when it was off.
                    modifier = Modifier.semantics { toggleableState = ToggleableState(autoPlay) },
                    trailingIcon = { if (autoPlay) Icon(Icons.Default.Check, contentDescription = null) },
                    onClick = {
                        open = false
                        scope.launch { graph.settings.update { it.copy(autoPlayAudio = !autoPlay) } }
                    },
                )
            }
            // A speed saved by an earlier version has no other control; "Play slowly" covers a slower replay.
            val rate = settings?.speechRate
            if (canSpeak && rate != null && rate != 1f) {
                DropdownMenuItem(
                    text = { Text("Normal speech speed") },
                    onClick = {
                        open = false
                        scope.launch { graph.settings.update { it.copy(speechRate = 1f) } }
                    },
                )
            }
            DropdownMenuItem(text = { Text("Report a problem") }, onClick = { open = false; onReport() })
        }
    }
}

@Composable
private fun Choices(
    options: List<String>,
    order: List<Int>,
    selected: Int,
    answered: Boolean,
    correct: Int?,
    onSelect: (Int) -> Unit,
) {
    val status = LocalStatusColors.current
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        order.forEach { index ->
            val option = options[index]
            val isCorrect = answered && index == correct
            val isWrong = answered && index == selected && index != correct
            val border = when {
                isCorrect -> BorderStroke(2.dp, status.success)
                isWrong -> BorderStroke(2.dp, status.error)
                index == selected -> BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                else -> BorderStroke(1.dp, status.boundary)
            }
            Surface(
                shape = MaterialTheme.shapes.medium,
                // A wrong choice keeps a plain ground: a tinted one read as chosen well.
                color = if (index == selected && !isWrong) MaterialTheme.colorScheme.secondaryContainer
                else MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth().border(border, MaterialTheme.shapes.medium)
                    .selectable(selected = index == selected, enabled = !answered, role = Role.RadioButton) { onSelect(index) },
            ) {
                val compact = LocalCompactHeight.current
                val padding = Modifier.padding(horizontal = Spacing.sm, vertical = if (compact) Spacing.xs else Spacing.md)
                Row(padding.heightIn(min = 32.dp), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    val style = if (LocalCompactHeight.current) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge
                    Text(option, Modifier.weight(1f), style = style)
                    if (isCorrect) Icon(Icons.Default.Check, "Correct answer", tint = status.success)
                    if (isWrong) Icon(Icons.Default.Close, "Your answer, not correct", tint = status.error)
                }
            }
        }
    }
}

@Composable
private fun AnswerField(
    value: String,
    onChange: (String) -> Unit,
    enabled: Boolean,
    label: String,
    singleLine: Boolean,
    onDone: () -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        enabled = enabled,
        label = { Text(label) },
        singleLine = singleLine,
        modifier = Modifier.fillMaxWidth(),
        // Autocorrect would answer the spelling question for the learner.
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Text,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
    )
}

@Composable
private fun OrderAnswer(parts: List<String>, display: List<Int>, chosen: List<Int>, enabled: Boolean, onChange: (List<Int>) -> Unit) {
    Panel {
        if (chosen.isEmpty()) Secondary("Tap the parts in order.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            chosen.forEach { index ->
                InputChip(
                    selected = true, enabled = enabled, onClick = { onChange(chosen - index) },
                    label = { Text(parts[index]) },
                )
            }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        display.filterNot { it in chosen }.forEach { index ->
            SuggestionChip(enabled = enabled, onClick = { onChange(chosen + index) }, label = { Text(parts[index]) })
        }
    }
    if (enabled && chosen.isNotEmpty()) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            LinkButton("Undo", { onChange(chosen.dropLast(1)) })
            LinkButton("Reset", { onChange(emptyList()) })
        }
    }
}

@Composable
private fun FeedbackSummary(feedback: Feedback) {
    val status = LocalStatusColors.current
    val correct = feedback.result == AnswerResult.CORRECT
    // Saying you don't know is an honest answer, not a mistake, so it is shown without error colours.
    val unknown = feedback.result == AnswerResult.DONT_KNOW
    Panel(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        val headline = when (feedback.result) {
            AnswerResult.CORRECT -> "Correct"
            AnswerResult.DONT_KNOW -> "Here is the answer"
            else -> if (feedback.closeness == Closeness.SPELLING) "Almost: check the spelling" else "Not yet"
        }
        val tone = when {
            correct -> status.success
            unknown -> MaterialTheme.colorScheme.onSurface
            else -> status.error
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
            if (!unknown) {
                Icon(if (correct) Icons.Default.Check else Icons.Default.Close, contentDescription = null, tint = tone)
            }
            Text(headline, style = MaterialTheme.typography.titleMedium, color = tone)
        }
        if (!correct) feedback.correctAnswer?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
        if (feedback.missed.isNotEmpty()) Secondary("Missed: ${feedback.missed.joinToString()}")
        feedback.explanation?.takeIf { it != feedback.correctAnswer }?.let { Secondary(it) }
        if (feedback.closerLook.isNotEmpty()) {
            Text(
                when {
                    feedback.keepsSlipping -> "This one keeps slipping. Look at how it is used:"
                    feedback.closerLook.size > 1 -> "Look at how it is used:"
                    else -> "Another example:"
                },
            )
            feedback.closerLook.forEach { Secondary(it) }
        }
    }
}

@Composable
private fun FeedbackActions(feedback: Feedback, onProceed: (Rating?) -> Unit, onRetry: () -> Unit) {
    // With a hardware keyboard, a second Enter should continue rather than land on the close button.
    val next = remember { FocusRequester() }
    LaunchedEffect(Unit) { next.requestFocus() }
    PrimaryButton("Continue", onClick = { onProceed(null) }, modifier = Modifier.focusRequester(next))
    if (feedback.canRate) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            SecondaryButton("That was hard", onClick = { onProceed(Rating.Hard) }, modifier = Modifier.weight(1f))
            SecondaryButton("That was easy", onClick = { onProceed(Rating.Easy) }, modifier = Modifier.weight(1f))
        }
    } else if (feedback.canRetry) {
        SecondaryButton("Try again (practice)", onClick = onRetry)
    }
}

@Composable
internal fun ReportDialog(onDismiss: () -> Unit, warning: String? = null, onSubmit: (String, String?) -> Unit) {
    var note by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("wrong_answer") }
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text("Report this question") },
        text = {
            Column {
                listOf(
                    "wrong_answer" to "The answer is wrong",
                    "ambiguous" to "More than one answer fits",
                    "language" to "Unnatural or incorrect English",
                    "other" to "Something else",
                ).forEach { (value, label) ->
                    com.arashsajjadi.vocabsprig.ui.common.ChoiceRow(label, category == value, { category = value })
                }
                OutlinedTextField(note, { note = it }, label = { Text("Note (optional)") }, modifier = Modifier.fillMaxWidth())
                Secondary("Reported questions stop counting. Nothing is sent anywhere, except to your own devices when you sync.")
                warning?.let { Text(it) }
            }
        },
        confirmButton = { TextButton(onClick = { onSubmit(category, note.ifBlank { null }) }) { Text("Report") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Each meaning offers the words; the chosen word stays marked, and after checking, right or wrong. */
@Composable
private fun MatchAnswer(
    definitions: List<String>,
    terms: List<String>,
    shown: List<Int>,
    chosen: Map<Int, Int>,
    answered: Boolean,
    onChoose: (definition: Int, term: Int) -> Unit,
) {
    val status = LocalStatusColors.current
    val order = terms.indices.sortedBy { terms[it].lowercase() }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        for (definition in shown) {
            Panel {
                Text(definitions[definition], style = MaterialTheme.typography.bodyLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    for (term in order) {
                        FilterChip(
                            selected = chosen[definition] == term,
                            onClick = { onChoose(definition, term) },
                            enabled = !answered,
                            label = { Text(terms[term]) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
                if (answered) {
                    val right = chosen[definition] == definition
                    Text(
                        if (right) "Correct" else "Correct word: ${terms[definition]}",
                        color = if (right) status.success else status.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}
