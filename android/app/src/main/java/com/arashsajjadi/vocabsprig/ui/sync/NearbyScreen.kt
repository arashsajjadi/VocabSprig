package com.arashsajjadi.vocabsprig.ui.sync

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.reports.ReportText
import com.arashsajjadi.vocabsprig.sync.nearby.PairingRequest
import com.arashsajjadi.vocabsprig.sync.nearby.PeerResult
import com.arashsajjadi.vocabsprig.sync.nearby.PeerStep
import com.arashsajjadi.vocabsprig.ui.common.AppDialog
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.NavRow
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.common.SwitchRow

/** Two-way exchange with an already paired device. One side waits, the other chooses it. */
@Composable
fun NearbyScreen(graph: AppGraph, onDone: () -> Unit) {
    val model: NearbyViewModel = viewModel { NearbyViewModel(graph) }
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // After two refusals Android stops asking, so the way to the app's settings is offered.
    var refused by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        refused = !granted
        model.refresh()
    }
    val enable = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { model.refresh() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.refresh() }
    BackHandler(enabled = state.phase is NearbyPhase.Done) { onDone() }

    ScreenColumn {
        when (val phase = state.phase) {
            is NearbyPhase.Idle, is NearbyPhase.Failed -> {
                if (phase is NearbyPhase.Failed) Panel { Text(phase.message) }
                if (!state.supported) {
                    Secondary("This device has no Bluetooth. Exchange files instead: share or save your progress.")
                    return@ScreenColumn
                }
                Secondary(
                    "First pair the two devices once in Android's Bluetooth settings. Then wait on one device " +
                        "and choose it on the other.",
                )
                NavRow("Open Bluetooth settings", { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) })
                when {
                    state.needsPermission -> {
                        Secondary("VocabSprig needs the Nearby devices permission to connect. It never scans.")
                        PrimaryButton("Allow nearby devices", { model.permission?.let(permission::launch) })
                        if (refused) {
                            Secondary("If nothing happens, allow Nearby devices in the app's settings.")
                            LinkButton("Open app settings", {
                                val app = Uri.fromParts("package", context.packageName, null)
                                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app))
                            })
                        }
                    }
                    !state.bluetoothOn -> PrimaryButton(
                        "Turn on Bluetooth", { enable.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) },
                    )
                    else -> {
                        SwitchRow("Include practice sentences", state.includeConversations, model::includeConversations)
                        PrimaryButton("Wait for the other device", model::listen)
                        SectionTitle("Or choose a paired device")
                        if (state.devices.isEmpty()) Secondary("No paired devices yet.")
                        state.devices.forEach { device -> NavRow(device.name, { model.connect(device) }) }
                    }
                }
            }
            is NearbyPhase.Waiting -> Progress("Waiting for the other device to choose this one…", model::cancel)
            is NearbyPhase.Connecting -> Progress("Connecting to ${phase.name}…", model::cancel)
            is NearbyPhase.Working -> Progress(describe(phase.step), model::cancel)
            is NearbyPhase.Confirm -> {
                Progress("Waiting for you to confirm…", model::cancel)
                ConfirmPairing(phase.request, model::respond)
            }
            is NearbyPhase.Done -> Outcome(phase.result, onDone)
        }
    }
}

@Composable
private fun Progress(label: String, onCancel: () -> Unit) {
    // Turning the screen off could pause the exchange part way.
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    Text(label)
    LinearProgressIndicator(Modifier.fillMaxWidth())
    Secondary("Keep both devices close and this screen open.")
    SecondaryButton("Cancel", onCancel)
}

private fun describe(step: PeerStep) = when (step) {
    PeerStep.SECURING -> "Securing the connection…"
    PeerStep.CONFIRMING -> "Waiting for the other device to confirm…"
    PeerStep.SENDING -> "Sending your progress…"
    PeerStep.RECEIVING -> "Receiving progress…"
    PeerStep.SAVING -> "Saving…"
}

@Composable
private fun ConfirmPairing(request: PairingRequest, onAnswer: (Boolean) -> Unit) {
    AppDialog(
        onDismissRequest = { onAnswer(false) },
        title = { Text("Connect with ${request.peerName}?") },
        text = {
            androidx.compose.foundation.layout.Column {
                if (request.newDevice) {
                    Text("Check that both screens show the same two numbers.")
                    // Listed in the same order on both screens, so they compare line by line.
                    listOf("This device" to request.thisDigits, request.peerName to request.peerDigits)
                        .sortedBy { it.second }
                        .forEach { (name, digits) ->
                            Secondary(name)
                            Text(digits, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium)
                        }
                }
                if (request.combinesHistories) {
                    Text(
                        "Both devices have their own learning history (here ${ReportText.count(request.localWords, "word")}, " +
                            "there ${ReportText.count(request.peerWords, "word")}). Combining keeps everything from both. " +
                            "Continue only if both are yours.",
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onAnswer(true) }) {
                Text(if (request.combinesHistories) "Combine" else "They match")
            }
        },
        dismissButton = { TextButton(onClick = { onAnswer(false) }) { Text("Don't connect") } },
    )
}

/** Only an exchange both devices saved counts as two-way. */
@Composable
private fun Outcome(result: PeerResult, onDone: () -> Unit) {
    val received = result.received
    Panel {
        Text(
            if (result.delivered) {
                "Synced both ways with ${result.peerName}."
            } else {
                "Saved ${result.peerName}'s progress. It didn't confirm saving yours; sync again to check."
            },
        )
        Secondary("Received ${ReportText.count(received.added, "new record")}, sent ${ReportText.count(result.sent, "record")}.")
        if (received.newWords > 0) Secondary(ReportText.count(received.newWords, "new word") + " added.")
        if (received.joined) Secondary("Reminders stay on ${received.alias}. You can turn them on here in Settings.")
        if (received.conflicts > 0) Secondary(ReportText.count(received.conflicts, "record") + " set aside for review.")
        if (received.unknownWords > 0) {
            Secondary(ReportText.count(received.unknownWords, "word needs", "words need") + " a word pack this device doesn't have.")
        }
        if (received.goalChoices > 1) Secondary("Your devices had different goals. Choose one under Sync & backup.")
        if (result.keyReplaced) {
            Secondary(
                "This device now uses ${result.peerName}'s recovery key. If you wrote down the old one, write this " +
                    "one down too: Sync & backup, Show recovery key.",
            )
        }
    }
    PrimaryButton("Done", onDone)
}
