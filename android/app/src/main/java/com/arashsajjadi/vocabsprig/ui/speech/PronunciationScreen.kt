package com.arashsajjadi.vocabsprig.ui.speech

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.data.content.SenseDetail
import com.arashsajjadi.vocabsprig.learning.Practice
import com.arashsajjadi.vocabsprig.learning.PracticePlan
import com.arashsajjadi.vocabsprig.learning.Skill
import com.arashsajjadi.vocabsprig.session.STARTER_COLLECTION
import com.arashsajjadi.vocabsprig.speech.PackKind
import com.arashsajjadi.vocabsprig.speech.stressCue
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.NavRow
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.common.SenseHeader
import com.arashsajjadi.vocabsprig.ui.common.rememberSpeak
import com.arashsajjadi.vocabsprig.ui.common.rememberStudyTime
import com.arashsajjadi.vocabsprig.ui.common.studying
import com.arashsajjadi.vocabsprig.ui.theme.Spacing

private class Loaded(val detail: SenseDetail?)

/**
 * U14: hear a word or a sentence, say it, and compare the two by ear. Without [senseId], words worth saying are
 * offered one after another: those learned that were hardest to say, then starter words, and [onSounds] leads
 * on to sound pairs, repeating and shadowing.
 */
@Composable
fun PronunciationScreen(graph: AppGraph, senseId: String?, onSounds: () -> Unit = {}) {
    val words by produceState<List<String>?>(null, senseId) {
        value = senseId?.let(::listOf) ?: wordsToSay(graph)
    }
    // Another open session would be resumed instead, so the way on is hidden until it is finished.
    val free by produceState(false) { value = graph.sessions.openSession() == null }
    var index by rememberSaveable(senseId) { mutableStateOf(0) }
    val word = words?.let { if (it.isEmpty()) null else it[index % it.size] }
    val loaded by produceState<Loaded?>(null, word) { word?.let { value = Loaded(graph.content.detail(it)) } }
    val recorder: RecorderViewModel = viewModel { RecorderViewModel(graph) }
    val speak = rememberSpeak(graph)
    var sentence by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(word, sentence) { recorder.bind("$word:$sentence") }
    val studyTime = rememberStudyTime(graph)
    if (words?.isEmpty() == true) {
        ScreenColumn { Secondary("There are no words to practise yet.") }
        return
    }
    val current = loaded ?: return LoadingState()

    ScreenColumn(Modifier.studying(studyTime)) {
        val detail = current.detail
        if (detail == null) {
            Secondary("This word is no longer available.")
            return@ScreenColumn
        }
        val sense = detail.sense
        SenseHeader(sense)
        stressCue(sense.arpabet)?.let { Text(it) }
        sense.definition?.let { Secondary(it) }

        val example = detail.studyExamples.firstOrNull()
        if (example != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                FilterChip(!sentence, { sentence = false }, label = { Text("Word") })
                FilterChip(sentence, { sentence = true }, label = { Text("Sentence") })
            }
        }
        val target = if (sentence && example != null) example else sense.lemma
        if (sentence && example != null) {
            Panel { Text(example, style = MaterialTheme.typography.bodyLarge) }
            Secondary("To shadow it, press Listen and speak along, a moment behind the voice.")
        }
        if (speak != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                SecondaryButton("Play", { speak(target, sense) }, Modifier.weight(1f))
                SecondaryButton("Play slowly", { graph.speech.speak(target, slow = true, word = sense) }, Modifier.weight(1f))
            }
        } else {
            SpeechOffer(graph, PackKind.VOICE)
        }
        SpeakingPanel(
            graph, recorder, maxSeconds = if (sentence) SENTENCE_SECONDS else WORD_SECONDS, model = target,
            onActive = studyTime::touch,
        )
        Secondary("There is no automatic score. Compare by ear: the stress first, then the sounds.")
        if (senseId == null) {
            if ((words?.size ?: 0) > 1) LinkButton("Another word", { index++ })
            if (speak != null && free) NavRow("Sound pairs and speaking along", onSounds, detail = "Tell close sounds apart, then speak along.")
        }
    }
}

/** Learned words, hardest to say first, then the starter words. */
private suspend fun wordsToSay(graph: AppGraph): List<String> {
    val learned = PracticePlan.words(graph.store.allSenseStates().values, Practice.OneSkill(Skill.PRONUNCIATION))
    val starter = graph.content.collectionSenseIds(STARTER_COLLECTION)
    return (learned.map { it.senseId } + starter).distinct()
}

private const val WORD_SECONDS = 6
private const val SENTENCE_SECONDS = 15
