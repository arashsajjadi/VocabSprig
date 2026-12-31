package com.arashsajjadi.vocabsprig.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.arashsajjadi.vocabsprig.AppGraph
import kotlinx.coroutines.delay

private const val READING_MS = 1_500L

/**
 * A meaning left in view long enough to read counts as seen, so a first check of an untaught word waits a day.
 * Scrolling past it does not.
 */
@Composable
fun RecordReading(graph: AppGraph, senseId: String) {
    LaunchedEffect(senseId) {
        delay(READING_MS)
        if (graph.store.senseState(senseId).instructedAtMs == null) graph.store.expose(senseId)
    }
}
