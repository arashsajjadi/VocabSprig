package com.arashsajjadi.vocabsprig.ui.sync

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.learning.GoalMetric
import com.arashsajjadi.vocabsprig.learning.GoalSpec
import com.arashsajjadi.vocabsprig.reports.ReportText
import com.arashsajjadi.vocabsprig.sync.ExportOptions
import com.arashsajjadi.vocabsprig.sync.PeerOverview
import com.arashsajjadi.vocabsprig.sync.SyncOverview
import com.arashsajjadi.vocabsprig.sync.format.TransferKind
import com.arashsajjadi.vocabsprig.ui.common.LinkButton
import com.arashsajjadi.vocabsprig.ui.common.LoadingState
import com.arashsajjadi.vocabsprig.ui.common.NavRow
import com.arashsajjadi.vocabsprig.ui.common.Panel
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.common.SectionTitle
import com.arashsajjadi.vocabsprig.ui.common.SwitchRow
import com.arashsajjadi.vocabsprig.ui.common.ValueRow
import com.arashsajjadi.vocabsprig.ui.common.loadOnResume
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Sync and backup: exchange with another device, encrypted backups and restoring them, and the devices this
 * one has exchanged with. Deleting data is kept apart, under About.
 */
@Composable
fun DevicesScreen(graph: AppGraph, onNearby: () -> Unit, onImport: () -> Unit) {
    var version by remember { mutableIntStateOf(0) }
    val loaded by loadOnResume(version) {
        val found = graph.sync.engine.overview()
        val titles = found.goalChoices.associate { goal ->
            goal.profileId to runCatching { graph.content.profile(goal.profileId)?.title }.getOrNull().orEmpty()
        }
        Devices(found, titles, graph.sync.backups.safetyCopyAt())
    }
    val scope = rememberCoroutineScope()
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    var keyCode by remember { mutableStateOf<String?>(null) }
    var keyIsNew by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<PeerOverview?>(null) }
    var sharing by rememberSaveable { mutableStateOf(false) }
    var includeChats by rememberSaveable { mutableStateOf(false) }
    var undoing by remember { mutableStateOf(false) }
    val devices = loaded ?: return LoadingState()
    val overview = devices.sync

    fun act(action: suspend () -> Unit) {
        scope.launch {
            attempt({ message = it }, action)
            version++
        }
    }

    ScreenColumn {
        message?.let { Panel { Text(it) } }
        Attention(graph, devices, ::act) { message = it }

        SectionTitle("Sync")
        PrimaryButton("Connect a device nearby", onNearby)
        SecondaryButton("Send progress as a file", { sharing = !sharing })
        if (sharing) ShareProgress(graph) { message = it; version++ }
        SecondaryButton("Import a file", onImport)

        SectionTitle("Back up")
        Secondary("Your history, your own words and settings, encrypted with your recovery key.")
        SwitchRow("Include practice sentences", includeChats, { includeChats = it })
        ExportControls(
            graph, TransferKind.BACKUP, suggestedTitle = "VocabSprig backup ${LocalDate.now()}",
            shareLabel = "Share backup",
            write = { output -> graph.sync.backups.create(output, graph.sync.keys.primaryOrCreate(), includeChats) },
            onMessage = { message = it },
        )
        NavRow("Show recovery key", {
            act {
                keyIsNew = false
                keyCode = withContext(Dispatchers.IO) { graph.sync.keys.primaryOrCreate().code() }
            }
        }, "Needed to open your files on another device")

        SectionTitle("Restore")
        NavRow("Restore from a backup", onImport, "You'll see what changes before anything is replaced")
        devices.safetyCopyAt?.let {
            NavRow("Undo the last restore", { undoing = true }, "Safety copy from ${dateTime(it)}")
        }

        SectionTitle("This device")
        DeviceName(overview.deviceName) { name -> act { graph.sync.engine.rename(name) } }
        ValueRow("Learning records", overview.events.toString())

        if (overview.peers.isNotEmpty()) {
            SectionTitle("Other devices")
            overview.peers.forEach { peer ->
                PeerPanel(
                    peer,
                    onRemove = { removing = peer },
                    onForget = { act { graph.sync.engine.forget(peer.originId) } },
                )
            }
        }
    }

    keyCode?.let {
        val title = if (keyIsNew) "Your new recovery key" else "Your recovery key"
        RecoveryKeyDialog(it, { keyCode = null }, title)
    }
    if (undoing) {
        ConfirmDialog(
            "Undo the last restore?",
            "Your data and settings from before the restore come back. What you studied, chatted about or " +
                "deleted since the restore is kept.",
            confirm = "Undo restore",
            onConfirm = {
                undoing = false
                act {
                    graph.sync.backups.undoRestore()
                    message = "The restore was undone."
                }
            },
            onDismiss = { undoing = false },
        )
    }
    removing?.let { peer ->
        RemoveDialog(peer, onDismiss = { removing = null }) { newKey ->
            removing = null
            act {
                graph.sync.engine.revoke(peer.originId)
                if (newKey) {
                    // Shown at once: files made from now on open only with it.
                    keyIsNew = true
                    keyCode = withContext(Dispatchers.IO) {
                        graph.sync.keys.rotate()
                        graph.sync.keys.primaryOrCreate().code()
                    }
                }
                message = "Removed ${peer.alias}. Also remove this device there, under Sync & backup."
            }
        }
    }
}

private data class Devices(val sync: SyncOverview, val profileTitles: Map<String, String>, val safetyCopyAt: Long?)

/** Things only the learner can settle. */
@Composable
private fun Attention(
    graph: AppGraph,
    devices: Devices,
    act: (suspend () -> Unit) -> Unit,
    onMessage: (String) -> Unit,
) {
    val overview = devices.sync
    if (overview.goalChoices.size > 1) {
        Panel {
            Text("Your devices have different goals. Which one should both follow?")
            Secondary("The most recent is in use until you choose. Your history is kept either way.")
            overview.goalChoices.asReversed().forEach { goal ->
                SecondaryButton(
                    describe(goal, goal.examName.ifBlank { devices.profileTitles[goal.profileId].orEmpty() }),
                    { act { graph.store.setGoal(goal) } },
                )
            }
        }
    }
    if (overview.conflicts > 0) {
        Panel {
            Text(ReportText.count(overview.conflicts, "record didn't match what's already here and was", "records didn't match what's already here and were") + " set aside.")
            Secondary("Nothing was overwritten and none of it counts against you.")
            LinkButton("Discard set-aside records", { act { graph.sync.engine.discardConflicts() } })
        }
    }
    if (overview.unknownWords > 0) {
        Panel {
            Text(ReportText.count(overview.unknownWords, "word") + " can't be shown on this device yet.")
            Secondary("Their history is kept. Install the same word pack as on your other device, or update the app.")
        }
    }
    if (overview.doubtfulTimes > 0) {
        Panel {
            Text(ReportText.count(overview.doubtfulTimes, "record has", "records have") + " a time that can't be right.")
            Secondary("Check the date and time on your devices. These records are kept but don't move your schedule.")
            LinkButton("Check again", {
                act {
                    graph.store.rebuild()
                    onMessage("Checked again.")
                }
            })
        }
    }
}

@Composable
private fun DeviceName(current: String, onRename: (String) -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable(current) { mutableStateOf(current) }
    if (editing) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(60) },
            label = { Text("Device name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        LinkButton("Save name", { editing = false; onRename(name) })
    } else {
        ValueRow("Name", current)
        LinkButton("Rename", { editing = true })
    }
}

@Composable
private fun PeerPanel(peer: PeerOverview, onRemove: () -> Unit, onForget: () -> Unit) {
    Panel {
        Text(peer.alias)
        Secondary(
            when {
                peer.revoked -> "Removed. It must be confirmed again before connecting."
                peer.paired -> "Paired"
                else -> "Exchanged by file"
            },
        )
        peer.lastExchangeAt?.let { ValueRow("Last exchange", dateTime(it)) }
        ValueRow(
            "Not yet confirmed there",
            if (peer.unconfirmed == 0L) "Nothing" else ReportText.count(peer.unconfirmed.toInt(), "record"),
        )
        if (peer.paired && !peer.revoked) LinkButton("Remove", onRemove) else LinkButton("Forget", onForget)
    }
}

@Composable
private fun RemoveDialog(peer: PeerOverview, onDismiss: () -> Unit, onRemove: (newKey: Boolean) -> Unit) {
    var newKey by remember { mutableStateOf(false) }
    ConfirmDialog(
        title = "Remove ${peer.alias}?",
        message = "It will have to be confirmed again before it can connect. To stop it connecting from its side, " +
            "remove this device there too, and unpair in Android's Bluetooth settings if you no longer use it.",
        confirm = "Remove",
        onConfirm = { onRemove(newKey) },
        onDismiss = onDismiss,
    ) {
        SwitchRow(
            "Also make a new recovery key", newKey, { newKey = it },
            detail = "Files made from now on can't be opened with the old one",
        )
    }
}

@Composable
private fun ShareProgress(graph: AppGraph, onMessage: (String) -> Unit) {
    var includeChats by rememberSaveable { mutableStateOf(false) }
    Panel {
        SwitchRow("Include practice sentences", includeChats, { includeChats = it })
        ExportControls(
            graph, TransferKind.SYNC, suggestedTitle = "VocabSprig progress", shareLabel = "Share",
            write = { output ->
                val key = graph.sync.keys.primaryOrCreate()
                graph.sync.engine.export(output, key, ExportOptions(includeConversations = includeChats))
            },
            onMessage = onMessage,
        )
        Secondary("The file is encrypted. The other device needs your recovery key once to open it.")
    }
}

private fun describe(goal: GoalSpec, profileTitle: String): String {
    val what = when (goal.metric) {
        GoalMetric.RETAINED -> "Keep ${goal.target} words"
        GoalMetric.INTRODUCED -> "Meet ${goal.target} words"
        GoalMetric.COLLECTION_COVERAGE -> "Cover a list"
        GoalMetric.OPEN_PRACTICE -> "Open practice"
    }
    val deadline = goal.deadlineDay?.let { " by ${LocalDate.ofEpochDay(it)}" }.orEmpty()
    val profile = profileTitle.ifBlank { "Goal" }
    return "$profile: $what$deadline, ${goal.minutesPerDay} min a day"
}
