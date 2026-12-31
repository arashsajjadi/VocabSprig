package com.arashsajjadi.vocabsprig.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arashsajjadi.vocabsprig.AppGraph

/** Starts the phone's voice and returns a way to read text aloud, or null when no voice can. */
@Composable
fun rememberSpeak(graph: AppGraph): ((String) -> Unit)? {
    LaunchedEffect(Unit) { graph.speaker.start() }
    val available by graph.speech.canSpeak.collectAsStateWithLifecycle(false)
    return if (available) ({ text -> graph.speech.speak(text) }) else null
}
