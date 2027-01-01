package com.arashsajjadi.vocabsprig.ui.session

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.exercises.ExercisePayload
import com.arashsajjadi.vocabsprig.exercises.ExerciseType
import com.arashsajjadi.vocabsprig.exercises.Interaction
import com.arashsajjadi.vocabsprig.session.ItemView
import com.arashsajjadi.vocabsprig.session.WritingDraft
import com.arashsajjadi.vocabsprig.tutor.TutorHandoff
import com.arashsajjadi.vocabsprig.ui.common.AppDialog
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.speech.RecorderViewModel
import com.arashsajjadi.vocabsprig.ui.speech.SpeakingPanel
import com.arashsajjadi.vocabsprig.ui.theme.Spacing
import kotlinx.coroutines.delay

/**
 * Open writing and speaking. Nothing here is marked automatically: the learner compares their own attempt
 * with a model and a checklist. Typed text is kept only until the task ends, so pausing loses nothing; it is
 * never stored in history, and a recording is dropped with the task. A spoken task can be typed instead, and
 * is then recorded as writing.
 */
@Composable
fun ProductionView(
    graph: AppGraph,
    item: ItemView.Production,
    position: Int,
    canSpeak: Boolean,
    model: SessionViewModel,
    onCheckWriting: ((TutorHandoff) -> Unit)?,
    modifier: Modifier,
) {
    val exercise = item.exercise
    val payload = exercise.payload
    val spoken = exercise.type.interaction == Interaction.SPEAK || payload.speakSeconds != null
    val dialogue = exercise.type == ExerciseType.CONVERSATION && payload.opening != null
    val recorder: RecorderViewModel = viewModel(key = "speaking") { RecorderViewModel(graph) }
    key(position, exercise.id) {
        val kept = item.draft
        var text by rememberSaveable { mutableStateOf(kept?.text.orEmpty()) }
        var reviewing by rememberSaveable { mutableStateOf(false) }
        var checked by rememberSaveable { mutableStateOf("") }
        var replies by rememberSaveable { mutableStateOf(kept?.replies.orEmpty()) }
        var draft by rememberSaveable(replies.size) {
            mutableStateOf(kept?.takeIf { it.replies.size == replies.size }?.reply.orEmpty())
        }
        // A spoken exchange saves empty replies, which must not turn it into a typed one on resuming.
        var typing by rememberSaveable {
            mutableStateOf(kept != null && (kept.replies + kept.text + kept.reply).any { it.isNotBlank() })
        }
        var confirmSkip by rememberSaveable { mutableStateOf(false) }
        var reportOpen by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(text, replies, draft) { model.saveDraft(item.token, WritingDraft(text, replies, draft)) }
        val speaking = spoken && !typing
        val unsent = (replies + text + draft).any { it.isNotBlank() }
        // One recording for each spoken reply; the last one stays for listening back during the review.
        val turn = if (dialogue) minOf(replies.size, (payload.turns ?: 1) - 1) else 0
        LaunchedEffect(turn) { recorder.bind("$position:${exercise.id}:$turn") }
        // Moving on, for example with Skip, ends any recording; turning the phone does not.
        val activity = LocalActivity.current
        DisposableEffect(Unit) { onDispose { if (activity?.isChangingConfigurations != true) recorder.discard() } }
        val typeInstead = {
            recorder.discard()
            typing = true
        }
        val focus = LocalFocusManager.current
        fun reply(words: String) {
            focus.clearFocus()
            replies = replies + words
            if (replies.size >= (payload.turns ?: 1)) reviewing = true
        }
        SessionLayout(
            modifier = modifier,
            cue = {
                if (!typingOnShortWindow()) Secondary(item.state.step.reason.label())
                Text(payload.title ?: exercise.type.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                item.passage?.let { PassageBlock(it.title, it.text, it.kind == "listening", reviewing, canSpeak, model) }
                Text(payload.prompt, style = MaterialTheme.typography.bodyLarge)
                if (!dialogue) payload.opening?.let { Panel { Text(it) } }
                payload.chart?.let { TaskChart(it) }
                if (payload.images.isEmpty()) {
                    payload.sceneDescription?.let { Secondary(it) }
                } else {
                    ScenePictures(payload.images, payload.sceneDescription)
                }
                if (item.targets.isNotEmpty()) Secondary("Words to use: ${item.targets.joinToString { it.lemma }}")
                payload.text?.takeIf { exercise.type != ExerciseType.PARAPHRASE || it != payload.prompt }?.let {
                    Panel { Text(it, style = MaterialTheme.typography.bodyLarge) }
                }
                payload.audio?.let { Recording(it, shown = payload.text, canSpeak, model) }
            },
            answer = {
                if (dialogue) {
                    Dialogue(payload, speaking, replies, draft, { draft = it }, canSpeak && !reviewing, model)
                    if (speaking) {
                        SpeakingPanel(
                            graph, recorder, REPLY_SECONDS, model = null, onTypeInstead = typeInstead,
                            onActive = model::interaction,
                        )
                    }
                } else if (speaking) {
                    payload.prepSeconds?.let { Countdown("Start preparing", it, "Preparation time is over.") }
                    val seconds = payload.speakSeconds
                    Secondary(
                        "Say it aloud" + (seconds?.let { " in about $it seconds" } ?: "") +
                            ". Pronunciation scoring unavailable: compare by ear.",
                    )
                    seconds?.let { Countdown("Start speaking timer", it, "Time.") }
                    val limit = ((seconds ?: DEFAULT_SECONDS) + SPARE_SECONDS).coerceAtMost(LONGEST_SECONDS)
                    val target = item.targets.firstOrNull()
                    SpeakingPanel(
                        graph, recorder, limit, model = null, onTypeInstead = typeInstead, onActive = model::interaction,
                        onCheck = if (reviewing && onCheckWriting != null && target != null) {
                            { words -> onCheckWriting(TutorHandoff(target.id, task = payload.prompt, attempt = words)) }
                        } else {
                            null
                        },
                    )
                } else {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        // The answer as written, while it is compared with the model answer.
                        readOnly = reviewing,
                        label = { Text("Your answer") },
                        minLines = if (LocalCompactHeight.current) 3 else 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val words = text.split(Regex("\\s+")).count { it.isNotBlank() }
                    Secondary("$words words" + (payload.minutes?.let { " · about $it minutes" } ?: ""))
                }
                if (reviewing) Revealed {
                    if (payload.points.isNotEmpty()) {
                        SectionTitle("Check your answer")
                        val done = checked.split(',').filter { it.isNotEmpty() }.toSet()
                        payload.points.forEachIndexed { index, point ->
                            val ticked = index.toString() in done
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(ticked, role = Role.Checkbox) {
                                    checked = (if (it) done + index.toString() else done - index.toString()).joinToString(",")
                                },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                            ) {
                                Checkbox(ticked, onCheckedChange = null)
                                Text(point)
                            }
                        }
                    }
                    payload.reference?.let {
                        SectionTitle(if (dialogue) "A model conversation" else "One good answer")
                        Panel { Text(it, style = MaterialTheme.typography.bodyLarge) }
                        Secondary("Yours can be quite different and still be good.")
                    }
                    val target = item.targets.firstOrNull()
                    val written = if (dialogue) replies.joinToString(" ") else text
                    if (onCheckWriting != null && target != null && !speaking && written.isNotBlank()) {
                        LinkButton("Check my writing", {
                            onCheckWriting(TutorHandoff(target.id, task = payload.prompt, attempt = written.trim()))
                        })
                    }
                }
                LinkButton("Report question", { reportOpen = true })
            },
            primary = {
                when {
                    reviewing -> PrimaryButton("Continue", onClick = {
                        recorder.discard()
                        model.productionDone(speaking)
                    })
                    dialogue && speaking -> PrimaryButton("I've replied", onClick = {
                        recorder.stop()
                        reply("")
                    })
                    dialogue -> PrimaryButton("Send reply", onClick = { reply(draft.trim()) }, enabled = draft.isNotBlank())
                    else -> PrimaryButton(
                        if (speaking) "I've said it" else "Done",
                        onClick = {
                            focus.clearFocus() // Show the checklist, not the keyboard.
                            recorder.stop()
                            reviewing = true
                        },
                        enabled = speaking || text.isNotBlank(),
                    )
                }
            },
            extra = { if (!reviewing) LinkButton("Skip", { if (unsent) confirmSkip = true else model.skip() }) },
        )
        if (confirmSkip) {
            AppDialog(
                onDismissRequest = { confirmSkip = false },
                title = { Text("Skip this task?") },
                text = { Text("What you typed is discarded.") },
                confirmButton = { TextButton(onClick = { confirmSkip = false; model.skip() }) { Text("Skip task") } },
                dismissButton = { TextButton(onClick = { confirmSkip = false }) { Text("Keep writing") } },
            )
        }
        val lost = "What you typed is discarded.".takeIf { unsent }
        if (reportOpen) ReportDialog(onDismiss = { reportOpen = false }, warning = lost) { category, note ->
            reportOpen = false
            recorder.discard()
            model.report(category, note)
        }
    }
}

private const val REPLY_SECONDS = 30
private const val DEFAULT_SECONDS = 60
private const val SPARE_SECONDS = 15
private const val LONGEST_SECONDS = 150

/** A bounded exchange: the partner's lines follow the model dialogue, so it works without a language model. */
@Composable
private fun Dialogue(
    payload: ExercisePayload,
    spoken: Boolean,
    replies: List<String>,
    draft: String,
    onDraft: (String) -> Unit,
    canSpeak: Boolean,
    model: SessionViewModel,
) {
    val partner = payload.partner ?: "Partner"
    val lines = listOfNotNull(payload.opening) + payload.followUps
    val turns = payload.turns ?: lines.size
    val turn = replies.size
    for (index in 0..minOf(turn, turns - 1)) {
        lines.getOrNull(index)?.let { line -> Panel { Text("$partner: $line") } }
        replies.getOrNull(index)?.let { reply ->
            Text("You: ${reply.ifEmpty { "(said aloud)" }}", Modifier.padding(start = Spacing.lg))
        }
    }
    if (turn >= turns) return
    lines.getOrNull(turn)?.let { line ->
        if (canSpeak) AudioButtons(onPlay = { model.speak(line) }, onSlow = { model.speak(line, slow = true) })
    }
    Secondary("Reply ${turn + 1} of $turns")
    if (!spoken) {
        OutlinedTextField(
            value = draft,
            onValueChange = onDraft,
            label = { Text("Your reply") },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Optional exam-style timer; it never cuts the learner off or affects any record. */
@Composable
private fun Countdown(label: String, seconds: Int, done: String) {
    var left by rememberSaveable { mutableIntStateOf(-1) }
    LaunchedEffect(left) {
        if (left > 0) {
            delay(1_000)
            left -= 1
        }
    }
    when {
        left < 0 -> LinkButton("$label ($seconds s)", { left = seconds })
        left > 0 -> Text("$left s", style = MaterialTheme.typography.titleLarge)
        else -> Secondary(done)
    }
}

/**
 * What to listen to; without a voice, its text instead, unless [shown] already is it. Sentences to repeat or
 * type one at a time have their own buttons.
 */
@Composable
private fun Recording(audio: String, shown: String?, canSpeak: Boolean, model: SessionViewModel) {
    if (!canSpeak) {
        if (audio == shown) {
            Secondary("Audio isn't available, so read the text above.")
        } else {
            Secondary("Audio isn't available, so the text is shown:")
            Panel { Text(audio, style = MaterialTheme.typography.bodyLarge) }
        }
        return
    }
    val sentences = audio.split("\n")
    sentences.forEachIndexed { index, sentence ->
        if (sentences.size > 1) Text("Sentence ${index + 1}", style = MaterialTheme.typography.titleSmall)
        AudioButtons(onPlay = { model.speak(sentence) }, onSlow = { model.speak(sentence, slow = true) })
    }
}
