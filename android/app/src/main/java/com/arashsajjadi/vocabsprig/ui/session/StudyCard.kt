package com.arashsajjadi.vocabsprig.ui.session

import com.arashsajjadi.vocabsprig.data.content.Sense
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import com.arashsajjadi.vocabsprig.session.ItemView
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.common.SenseHeader
import com.arashsajjadi.vocabsprig.ui.theme.Spacing

/**
 * A word being taught: its meaning, one example and up to two common combinations, with the rest on request and a
 * shortcut for a word the learner already knows.
 */
@Composable
fun StudyCard(
    item: ItemView.Study,
    canSpeak: Boolean,
    model: SessionViewModel,
    onPronounce: (String) -> Unit,
    /** Absent without a checker, which would make the link lead nowhere. */
    onAskTutor: ((String) -> Unit)?,
    modifier: Modifier,
    voiceOffer: @Composable () -> Unit = {},
) {
    val detail = item.detail
    val sense = detail.sense
    var more by rememberSaveable(sense.id) { mutableStateOf(false) }
    SessionLayout(
        modifier = modifier,
        cue = {
            Secondary(listOfNotNull(item.reason.label(), detail.topics.firstOrNull()?.title).joinToString(" · "))
            SenseHeader(sense)
            if (canSpeak) {
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    SecondaryButton("Play", onClick = { model.speak(sense.lemma, word = sense) }, modifier = Modifier.weight(1f))
                    SecondaryButton("Play slowly", onClick = { model.speak(sense.lemma, slow = true, word = sense) },
                        modifier = Modifier.weight(1f))
                }
            }
        },
        answer = {
            Text(sense.definition ?: "No definition yet", style = MaterialTheme.typography.titleMedium)
            // Below the meaning, so that the offer never pushes it off a small screen.
            if (!canSpeak) voiceOffer()
            detail.studyExamples.firstOrNull()?.let { Example(it, sense, canSpeak, model) }
            if (detail.collocations.isNotEmpty()) Text("Goes with: ${detail.collocations.take(2).joinToString()}")
            if (more) {
                detail.studyExamples.drop(1).forEach { Example(it, sense, canSpeak, model) }
                if (detail.collocations.size > 2) Secondary("Also: ${detail.collocations.drop(2).joinToString()}")
                sense.usageNote?.let { Secondary(it) }
                if (sense.forms.isNotEmpty()) Secondary("Forms: ${sense.forms.joinToString()}")
                // Authored synonym lists include loose neighbours, so the label does not promise equivalence.
                if (detail.synonyms.isNotEmpty()) Secondary("Related: ${detail.synonyms.joinToString()}")
            }
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                // Side by side when both labels fit at this text size, otherwise one under the other.
                val half = Modifier.weight(1f).widthIn(min = HALF_ROW * LocalDensity.current.fontScale)
                SecondaryButton(
                    if (item.saved) "Saved ✓" else "Save",
                    onClick = { model.save(sense.id, !item.saved) },
                    modifier = half.semantics { toggleableState = ToggleableState(item.saved) },
                )
                val hasMore = detail.studyExamples.size > 1 || detail.collocations.size > 2 || sense.usageNote != null ||
                    detail.synonyms.isNotEmpty() || sense.forms.isNotEmpty()
                if (hasMore && !more) SecondaryButton("More examples", onClick = { more = true }, modifier = half)
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                LinkButton("Pronunciation practice", onClick = { onPronounce(sense.id) })
                onAskTutor?.let { ask -> LinkButton("Use it in a sentence", onClick = { ask(sense.id) }) }
            }
            LinkButton("I know this word: check me later", onClick = { model.claimKnown() })
        },
        primary = { PrimaryButton(if (item.moreCards) "Next word" else "Practise", onClick = { model.studied() }) },
    )
}

/** The narrowest button that shows "More examples" well at the normal text size. */
private val HALF_ROW = 144.dp

@Composable
private fun Example(text: String, sense: Sense, canSpeak: Boolean, model: SessionViewModel) {
    Panel(onClick = if (canSpeak) ({ model.speak(text, word = sense) }) else null) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
        if (canSpeak) Secondary("Tap to hear")
    }
}
