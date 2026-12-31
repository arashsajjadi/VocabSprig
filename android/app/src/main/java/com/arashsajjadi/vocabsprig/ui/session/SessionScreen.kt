package com.arashsajjadi.vocabsprig.ui.session

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.session.ItemView
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.NoticeState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionScreen(graph: AppGraph, sessionId: String, onFinished: () -> Unit, onExit: () -> Unit) {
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
            Column {
                TopAppBar(
                    title = { Text(view?.title ?: "Lesson", maxLines = 1) },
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
        val body = Modifier.fillMaxSize().padding(padding).imePadding()
        val item = view?.item
        when {
            state.missing -> NoticeState("This session is gone", "It may have been finished already.", "Back to Today", onExit, body)
            item == null -> LoadingState("Preparing")
            item is ItemView.Study -> StudyCard(item, state.canSpeak, model, body)
            item is ItemView.Question -> QuestionView(item, view.position, state.canSpeak, model, body)
            item is ItemView.Production -> ProductionView(item, view.position, state.canSpeak, model, body)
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
