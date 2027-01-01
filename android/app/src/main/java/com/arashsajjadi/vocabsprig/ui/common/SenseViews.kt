package com.arashsajjadi.vocabsprig.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import com.arashsajjadi.vocabsprig.data.content.Sense
import com.arashsajjadi.vocabsprig.data.content.SenseDetail
import com.arashsajjadi.vocabsprig.ui.theme.Spacing
import com.arashsajjadi.vocabsprig.ui.theme.WordStyle

/** A line may otherwise break before a stress mark, splitting a transcription in two. */
private fun unbroken(ipa: String) = ipa.replace("ˈ", "\u2060ˈ").replace("ˌ", "\u2060ˌ")

/** The headword, pronunciation and grammar labels used on study cards and sense pages. */
@Composable
fun SenseHeader(sense: Sense) {
    Text(sense.lemma, Modifier.semantics { heading() }, style = WordStyle)
    // Dictionary transcriptions come from CMUdict, which describes North American English.
    val labels = listOfNotNull(sense.ipa?.let { "North American /${unbroken(it)}/" }, sense.pos, sense.register, sense.sourceLabel)
    if (labels.isNotEmpty()) Secondary(labels.joinToString("  ·  "))
}

@Composable
fun SenseBody(detail: SenseDetail, onSpeak: ((String, Sense?) -> Unit)?) {
    val sense = detail.sense
    Text(sense.definition ?: "No definition yet", style = MaterialTheme.typography.titleMedium)
    if (onSpeak != null) SecondaryButton("Play the word", onClick = { onSpeak(sense.lemma, sense) })
    sense.usageNote?.let { Secondary(it) }
    detail.studyExamples.forEach { example ->
        Panel(onClick = onSpeak?.let { speak -> { speak(example, sense) } }) {
            Text(example, style = MaterialTheme.typography.bodyLarge)
            if (onSpeak != null) Secondary("Tap to hear")
        }
    }
    if (detail.collocations.isNotEmpty()) {
        SectionTitle("Goes with")
        if (onSpeak == null) {
            // Without a voice a chip would do nothing, so the phrases are plain text.
            Text(detail.collocations.joinToString(" · "))
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                detail.collocations.forEach { phrase ->
                    AssistChip(
                        onClick = { onSpeak(phrase, sense) },
                        label = { Text(phrase) },
                        modifier = Modifier.semantics { onClick(label = "Play", action = null) },
                    )
                }
            }
        }
    }
    // Authored synonym lists include loose neighbours, so the label does not promise equivalence.
    if (detail.synonyms.isNotEmpty()) Secondary("Related: ${detail.synonyms.joinToString()}")
}
