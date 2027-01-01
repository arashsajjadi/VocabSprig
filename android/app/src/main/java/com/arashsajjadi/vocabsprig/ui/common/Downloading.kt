package com.arashsajjadi.vocabsprig.ui.common

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

/**
 * Asks before a download that may cost money. With no network at all it says so: the download would start on
 * whatever connects first, mobile data included.
 */
@Composable
fun MeteredDialog(bytes: Long, connected: Boolean, onDownload: () -> Unit, onDismiss: () -> Unit) {
    val size = formatSize(bytes)
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (connected) "Use mobile data?" else "You're offline") },
        text = {
            Text(
                if (connected) "This download is $size. Waiting for Wi-Fi may save you money."
                else "This download is $size. It starts once you're connected, even on mobile data.",
            )
        },
        confirmButton = {
            TextButton(onClick = onDownload) { Text(if (connected) "Download" else "Download when connected") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Not now") } },
    )
}
