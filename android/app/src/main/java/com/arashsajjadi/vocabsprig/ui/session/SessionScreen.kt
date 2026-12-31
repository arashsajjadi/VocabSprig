package com.arashsajjadi.vocabsprig.ui.session

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.tutor.TutorHandoff
import com.arashsajjadi.vocabsprig.tutor.TutorStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.arashsajjadi.vocabsprig.session.ItemView
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.NoticeState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionScreen(
    graph: AppGraph,
    sessionId: String,
    onFinished: () -> Unit,
    onExit: () -> Unit,
    onCheckWriting: (TutorHandoff) -> Unit,
    onPronounce: (String) -> Unit,
) {
    // Offered in the lesson only when a model is installed, so it never adds clutter without one.
    val checkerReady by produceState(false) {
        value = withContext(Dispatchers.IO) { graph.tutor.service.status() is TutorStatus.Ready }
    }
    val checkWriting = onCheckWriting.takeIf { checkerReady }
    val model: SessionViewModel = viewModel(key = sessionId) { SessionViewModel(graph, sessionId) }
    val state by model.state.collectAsStateWithLifecycle()
    var confirmStop by rememberSaveable { mutableStateOf(false) }

    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> model.onForeground()
                Lifecycle.Event.ON_PAUSE -> model.onBackground()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    BackHandler { confirmStop = true }
    if (state.finished) LaunchedEffect(sessionId) { onFinished() }

    val view = state.view
    Scaffold(
        topBar = {
            // Short windows give the height to the question, and typing in one leaves no room for a bar at all.
            val density = LocalDensity.current
            val windowHeight = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
            val typing = WindowInsets.ime.getBottom(density) > 0
            if (!(typing && windowHeight < 480.dp)) Column {
                val short = windowHeight < 700.dp
                TopAppBar(
                    title = {
                        Text(view?.title ?: "Lesson", maxLines = 1, style = if (short) MaterialTheme.typography.titleMedium else LocalTextStyle.current)
                    },
                    expandedHeight = if (short) 48.dp else TopAppBarDefaults.TopAppBarExpandedHeight,
                    actions = {
                        IconButton(onClick = { confirmStop = true }) { Icon(Icons.Default.Close, "Stop for today") }
                    },
                )
                if (view != null && view.total > 0) {
                    LinearProgressIndicator(
                        progress = { (view.position - 1).toFloat() / view.total },
                        modifier = Modifier.fillMaxWidth().semantics {
                            contentDescription = "Item ${view.position} of ${view.total}"
                        },
                        drawStopIndicator = {},
                    )
                }
            }
        },
    ) { padding ->
        // Scrolling and tapping anywhere count as studying, so only real idle time is left out.
        val body = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()
            .pointerInput(model) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        model.interaction()
                    }
                }
            }
        val item = view?.item
        when {
            state.missing -> NoticeState("This session is gone", "It may have been finished already.", "Back to Today", onExit, body)
            item == null -> LoadingState("Preparing")
            item is ItemView.Study -> StudyCard(item, state.canSpeak, model, onPronounce, body)
            item is ItemView.Question -> QuestionView(graph, item, view.position, state.canSpeak, model, checkWriting, body)
            item is ItemView.Production -> ProductionView(graph, item, view.position, state.canSpeak, model, checkWriting, body)
        }
    }

    if (confirmStop) {
        AlertDialog(
            onDismissRequest = { confirmStop = false },
            title = { Text("Stop for today?") },
            text = {
                Text(
                    "Everything you have answered is saved, and unanswered items are not counted against you. " +
                        "Pause to continue later from Today.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmStop = false
                    model.stop(onFinished)
                }) { Text("Stop") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { confirmStop = false }) { Text("Keep going") }
                    TextButton(onClick = {
                        confirmStop = false
                        model.pause(onExit)
                    }) { Text("Pause") }
                }
            },
        )
    }
}
