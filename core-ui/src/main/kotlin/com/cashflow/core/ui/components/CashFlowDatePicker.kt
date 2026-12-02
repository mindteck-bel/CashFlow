package com.cashflow.core.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.cashflow.core.time.CashFlowDateFormatter
import java.time.LocalDate

/**
 * Reusable Material 3 date selector that always displays dates in `dd/MM/yyyy`
 * format while reading and writing canonical ISO `yyyy-MM-dd` values.
 *
 * @param allowFutureDates when false, Material 3 [SelectableDates] restricts selection
 * to today and earlier (UTC midnight millis via [CashFlowDateFormatter]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CashFlowDatePickerField(
    isoDate: String,
    onIsoDateSelected: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "dd/mm/yyyy",
    allowClear: Boolean = false,
    showQuickPresets: Boolean = false,
    allowFutureDates: Boolean = true,
) {
    var showDialog by remember { mutableStateOf(false) }
    val todayIso = remember { LocalDate.now().toString() }
    val yesterdayIso = remember { LocalDate.now().minusDays(1).toString() }
    val displayText = remember(isoDate) {
        if (isoDate.isBlank()) "" else CashFlowDateFormatter.formatDisplay(isoDate)
    }

    if (showDialog) {
        val initialMillis = remember(isoDate) {
            CashFlowDateFormatter.toUtcMillis(isoDate)
                ?: CashFlowDateFormatter.toUtcMillis(todayIso)
        }
        val selectableDates = remember(allowFutureDates, todayIso) {
            if (allowFutureDates) {
                object : SelectableDates {}
            } else {
                val maxSelectableUtcMillis = CashFlowDateFormatter.toUtcMillis(todayIso) ?: Long.MAX_VALUE
                object : SelectableDates {
                    override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                        utcTimeMillis <= maxSelectableUtcMillis
                }
            }
        }
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = initialMillis,
            selectableDates = selectableDates,
        )
        DatePickerDialog(
            onDismissRequest = { showDialog = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { millis ->
                            onIsoDateSelected(CashFlowDateFormatter.utcMillisToIso(millis))
                        }
                        showDialog = false
                    },
                ) {
                    Text("Done")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text("Cancel")
                }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }

    val fieldInteractionSource = remember { MutableInteractionSource() }
    LaunchedEffect(fieldInteractionSource) {
        fieldInteractionSource.interactions.collect { interaction ->
            if (interaction is PressInteraction.Release) {
                showDialog = true
            }
        }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        OutlinedTextField(
            value = displayText,
            onValueChange = {},
            readOnly = true,
            interactionSource = fieldInteractionSource,
            label = { Text(label) },
            placeholder = { Text(placeholder) },
            singleLine = true,
            trailingIcon = {
                Row {
                    if (allowClear && isoDate.isNotBlank()) {
                        IconButton(onClick = { onIsoDateSelected("") }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear date",
                            )
                        }
                    }
                    IconButton(onClick = { showDialog = true }) {
                        Icon(
                            imageVector = Icons.Rounded.CalendarToday,
                            contentDescription = "Pick date",
                        )
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )

        if (showQuickPresets) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = isoDate == todayIso,
                    onClick = { onIsoDateSelected(todayIso) },
                    label = { Text("Today", style = MaterialTheme.typography.labelMedium) },
                )
                FilterChip(
                    selected = isoDate == yesterdayIso,
                    onClick = { onIsoDateSelected(yesterdayIso) },
                    label = { Text("Yesterday", style = MaterialTheme.typography.labelMedium) },
                )
            }
        }
    }
}
