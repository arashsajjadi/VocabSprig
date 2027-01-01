package com.arashsajjadi.vocabsprig.ui.sync

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.sync.format.TransferException
import com.arashsajjadi.vocabsprig.sync.format.TransferKind
import com.arashsajjadi.vocabsprig.sync.nearby.PeerDeclinedException
import com.arashsajjadi.vocabsprig.ui.common.AppDialog
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal fun dateTime(ms: Long): String = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
    .format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

/** What went wrong and, where it helps, what to do next. */
internal fun failureMessage(error: Throwable): String = when (error) {
    is TransferException -> error.message.orEmpty()
    is PeerDeclinedException ->
        if (error.byPeer) "The other device declined. Nothing was exchanged." else "Declined. Nothing was exchanged."
    is SecurityException -> "The app wasn't allowed to do that. Check the nearby devices permission or choose the file again."
    is IOException -> "The connection or file stopped part way. Nothing already saved is lost; try again."
    else -> "That didn't work: ${error.message ?: error.javaClass.simpleName}"
}

/** Runs [action], turning a failure into a message rather than a crash. */
internal suspend fun attempt(onFailure: (String) -> Unit, action: suspend () -> Unit) {
    try {
        action()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        onFailure(failureMessage(e))
    }
}

@Composable
internal fun ConfirmDialog(
    title: String,
    message: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmEnabled: Boolean = true,
    extra: @Composable () -> Unit = {},
) {
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            androidx.compose.foundation.layout.Column {
                Text(message)
                extra()
            }
        },
        confirmButton = { TextButton(onClick = onConfirm, enabled = confirmEnabled) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Shows the recovery key, with what it protects and what losing it means. */
@Composable
internal fun RecoveryKeyDialog(code: String, onDismiss: () -> Unit, title: String = "Your recovery key") {
    val context = LocalContext.current
    var copied by remember(code) { mutableStateOf(false) }
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            androidx.compose.foundation.layout.Column {
                // Lines break between groups, never inside one, so it can be copied down by hand.
                Text(
                    code.split('-').chunked(4).joinToString("\n") { it.joinToString("-") },
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.titleLarge,
                )
                Secondary(
                    "Progress and backup files open only with this key. Write it down or keep it in a password " +
                        "manager, away from the files. Anyone with a file and this key can read it. If it's lost, " +
                        "nobody can open the files, including us.",
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        // Android 13 and later announce a copy themselves; the button says it everywhere.
        dismissButton = {
            TextButton(onClick = { copySecret(context, code); copied = true }) { Text(if (copied) "Copied" else "Copy") }
        },
    )
}

private fun copySecret(context: Context, text: String) {
    val clip = ClipData.newPlainText("VocabSprig recovery key", text)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    }
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
}

/**
 * Makes an encrypted file and hands it over through the share sheet or saves it where the learner chooses.
 * Either way the app can't know whether it arrives, so it never says it did.
 */
@Composable
internal fun ExportControls(
    graph: AppGraph,
    kind: TransferKind,
    suggestedTitle: String,
    shareLabel: String,
    write: suspend (OutputStream) -> Unit,
    onMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var title by rememberSaveable(suggestedTitle) { mutableStateOf(suggestedTitle) }
    var busy by remember { mutableStateOf(false) }
    // A file only proves itself where it is opened, so neither message claims it arrived.
    val (saved, shared) = when (kind) {
        TransferKind.SYNC -> "Saved. Import it on the other device; it asks for your recovery key once." to
            "Sending is one-way. For both devices to match, import the file there and send its updates back."
        TransferKind.BACKUP -> "Backup saved. Keep your recovery key somewhere else." to
            "Check that the backup arrived where you sent it, and keep your recovery key somewhere else."
    }

    fun whileBusy(action: suspend () -> Unit) {
        scope.launch {
            busy = true
            attempt(onMessage, action)
            busy = false
        }
    }

    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(kind.mimeType)) { uri ->
        if (uri != null) {
            whileBusy {
                withContext(Dispatchers.IO) {
                    val output = context.contentResolver.openOutputStream(uri, "wt")
                        ?: throw IOException("The file couldn't be written")
                    output.use { write(it) }
                }
                onMessage(saved)
            }
        }
    }

    OutlinedTextField(
        value = title,
        onValueChange = { title = it.take(60) },
        label = { Text("File name") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    PrimaryButton(shareLabel, {
        whileBusy {
            val file = graph.sync.files.create(title, kind)
            withContext(Dispatchers.IO) { file.outputStream().use { write(it) } }
            context.startActivity(graph.sync.files.shareIntent(file, kind))
            onMessage(shared)
        }
    }, enabled = !busy)
    SecondaryButton("Save to a file", {
        saver.launch("${com.arashsajjadi.vocabsprig.sync.share.TransferFiles.safeName(title)}.${kind.extension}")
    }, enabled = !busy)
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
}
