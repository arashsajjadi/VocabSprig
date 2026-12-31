package com.arashsajjadi.vocabsprig.ui.common

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import android.text.format.DateFormat
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** Minutes after midnight shown and edited in the learner's 12- or 24-hour style. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeField(label: String, minute: Int, onChange: (Int) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val is24 = DateFormat.is24HourFormat(LocalContext.current)
    val time = LocalTime.of((minute / 60) % 24, minute % 60)
    NavRow(label, { open = true }, detail = formatMinute(minute, is24))
    if (open) {
        val state = rememberTimePickerState(time.hour, time.minute, is24)
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(label) },
            text = { TimeInput(state) },
            confirmButton = {
                TextButton(onClick = {
                    open = false
                    onChange(state.hour * 60 + state.minute)
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
        )
    }
}

/** A time of day, given in minutes after midnight. */
fun formatMinute(minute: Int, is24: Boolean): String =
    LocalTime.of((minute / 60) % 24, minute % 60).format(DateTimeFormatter.ofPattern(if (is24) "HH:mm" else "h:mm a"))
