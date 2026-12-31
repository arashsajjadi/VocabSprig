package com.arashsajjadi.vocabsprig.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.session.ActivityTimer
import kotlinx.coroutines.launch

fun studyTimer(graph: AppGraph): ActivityTimer = ActivityTimer(graph.clock::nowMs) { from, to ->
    graph.scope.launch { graph.store.recordStudyInterval(from, to) }
}

/**
 * Records the study time on a screen outside lessons, such as checking sentences. Put [studying] on its
 * content and call [ActivityTimer.touch] for input that touches nothing, such as typing.
 */
@Composable
fun rememberStudyTime(graph: AppGraph): ActivityTimer {
    val timer = remember(graph) { studyTimer(graph) }
    LifecycleResumeEffect(timer) {
        timer.touch()
        onPauseOrDispose { timer.pause() }
    }
    return timer
}

/** Touching or scrolling anywhere counts as studying. */
fun Modifier.studying(timer: ActivityTimer): Modifier = pointerInput(timer) {
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent(PointerEventPass.Initial)
            timer.touch()
        }
    }
}
