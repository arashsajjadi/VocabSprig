package com.arashsajjadi.vocabsprig.ui.common

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

/** Asks before a download that may cost money on mobile data. */
@Composable
fun MeteredDialog(bytes: Long, onDownload: () -> Unit, onDismiss: () -> Unit) {
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text("Use mobile data?") },
        text = { Text("This download is ${formatSize(bytes)}. Waiting for Wi-Fi may save you money.") },
        confirmButton = { TextButton(onClick = onDownload) { Text("Download") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Not now") } },
    )
}
