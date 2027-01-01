package com.arashsajjadi.vocabsprig.ui.common

import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

private const val DAY_MS = 86_400_000L

/** Picks a range of calendar days, given and returned as epoch days, with both ends included. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateRangeDialog(
    initial: LongRange?,
    selectable: (day: Long) -> Boolean,
    confirm: String,
    onDismiss: () -> Unit,
    onPick: (LongRange) -> Unit,
) {
    val state = rememberDateRangePickerState(
        initialSelectedStartDateMillis = initial?.let { it.first * DAY_MS },
        initialSelectedEndDateMillis = initial?.let { it.last * DAY_MS },
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = selectable(Math.floorDiv(utcTimeMillis, DAY_MS))
        },
    )
    val start = state.selectedStartDateMillis
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = start != null,
                onClick = {
                    val from = Math.floorDiv(start!!, DAY_MS)
                    val to = state.selectedEndDateMillis?.let { Math.floorDiv(it, DAY_MS) } ?: from
                    onPick(from..to)
                },
            ) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) {
        DateRangePicker(state, Modifier.weight(1f))
    }
}
