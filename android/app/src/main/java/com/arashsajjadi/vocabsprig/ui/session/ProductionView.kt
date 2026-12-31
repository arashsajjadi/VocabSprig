package com.arashsajjadi.vocabsprig.ui.session

import com.arashsajjadi.vocabsprig.tutor.TutorHandoff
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
import androidx.compose.runtime.Composable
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
import com.arashsajjadi.vocabsprig.exercises.ExercisePayload
import com.arashsajjadi.vocabsprig.exercises.ExerciseType
import com.arashsajjadi.vocabsprig.exercises.Interaction
import com.arashsajjadi.vocabsprig.session.ItemView
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.theme.Spacing
import kotlinx.coroutines.delay

/**
 * Open writing and speaking. Nothing here is marked automatically: the learner compares their own attempt
 * with a model and a checklist. Typed text stays on the screen and is never stored in history.
 */
@Composable
fun ProductionView(item: ItemView.Production, position: Int, canSpeak: Boolean, model: SessionViewModel, onAskTutor: ((TutorHandoff) -> Unit)?, modifier: Modifier) {
    val exercise = item.exercise
    val payload = exercise.payload
    val spoken = exercise.type.interaction == Interaction.SPEAK || payload.speakSeconds != null
    val dialogue = exercise.type == ExerciseType.CONVERSATION && payload.opening != null
    key(position, exercise.id) {
        var text by rememberSaveable { mutableStateOf("") }
        var reviewing by rememberSaveable { mutableStateOf(false) }
        var checked by rememberSaveable { mutableStateOf("") }
        var replies by rememberSaveable { mutableStateOf(listOf<String>()) }
        var draft by rememberSaveable(replies.size) { mutableStateOf("") }
        val focus = LocalFocusManager.current
        fun reply(words: String) {
            focus.clearFocus()
            replies = replies + words
            if (replies.size >= (payload.turns ?: 1)) reviewing = true
        }
        SessionLayout(
            modifier = modifier,
            cue = {
                Secondary(item.state.step.reason.label())
                Text(payload.title ?: exercise.type.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                item.passage?.let { PassageBlock(it.title, it.text, it.kind == "listening", reviewing, canSpeak, model) }
                Text(payload.prompt, style = MaterialTheme.typography.bodyLarge)
                if (!dialogue) payload.opening?.let { Panel { Text(it) } }
                payload.sceneDescription?.let { Secondary(it) }
                if (item.targets.isNotEmpty()) Secondary("Words to use: ${item.targets.joinToString { it.lemma }}")
                payload.text?.takeIf { exercise.type != ExerciseType.PARAPHRASE || it != payload.prompt }?.let {
                    Panel { Text(it, style = MaterialTheme.typography.bodyLarge) }
                }
                val audio = payload.audio
                if (audio != null && canSpeak) AudioButtons(onPlay = { model.speak(audio) }, onSlow = { model.speak(audio, slow = true) })
            },
            answer = {
                if (dialogue) {
                    Dialogue(payload, spoken, replies, draft, { draft = it }, canSpeak && !reviewing, model)
                } else if (spoken) {
                    payload.prepSeconds?.let { Countdown("Start preparing", it, "Preparation time is over.") }
                    val seconds = payload.speakSeconds
                    Secondary(
                        "Say it aloud" + (seconds?.let { " in about $it seconds" } ?: "") +
                            ". Pronunciation scoring is unavailable, so compare by ear.",
                    )
                    seconds?.let { Countdown("Start speaking timer", it, "Time.") }
                } else {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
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
                    if (onAskTutor != null && target != null && !spoken && written.isNotBlank()) {
                        LinkButton("Check my sentence with the tutor", {
                            onAskTutor(TutorHandoff(target.id, exercise = payload.prompt, attempt = written.trim()))
                        })
                    }
                }
            },
            primary = {
                when {
                    reviewing -> PrimaryButton("Continue", onClick = { model.productionDone(spoken) })
                    dialogue && spoken -> PrimaryButton("I've replied", onClick = { reply("") })
                    dialogue -> PrimaryButton("Send reply", onClick = { reply(draft.trim()) }, enabled = draft.isNotBlank())
                    else -> PrimaryButton(
                        if (spoken) "I've said it" else "Done",
                        onClick = {
                            focus.clearFocus() // Show the checklist, not the keyboard.
                            reviewing = true
                        },
                        enabled = spoken || text.isNotBlank(),
                    )
                }
            },
            extra = { if (!reviewing) LinkButton("Skip", { model.skip() }) },
        )
    }
}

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
