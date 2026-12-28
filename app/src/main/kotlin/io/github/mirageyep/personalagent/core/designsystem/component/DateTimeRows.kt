package io.github.mirageyep.personalagent.core.designsystem.component

import androidx.compose.foundation.clickable
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.TimePickerDialogDefaults
import androidx.compose.material3.TimePickerDisplayMode
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.mirageyep.personalagent.R
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** "7:30 AM" or "07:30", as the app's language writes it. */
@Composable
fun timeText(time: LocalTime): String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(time, locale) {
        DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(time)
    }
}

/** A row that shows a time of day and opens a clock to choose another. */
@Composable
fun TimeRow(title: String, time: LocalTime, onTime: (LocalTime) -> Unit, modifier: Modifier = Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    PickerRow(title, timeText(time), { open = true }, modifier)
    if (open) TimeDialog(time, onTime, onDismiss = { open = false })
}

/** The same for a date, with its day of the week. Dates before [from] cannot be chosen. */
@Composable
fun DateRow(
    title: String,
    date: LocalDate,
    from: LocalDate,
    onDate: (LocalDate) -> Unit,
    modifier: Modifier = Modifier
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val locale = LocalConfiguration.current.locales[0]
    val text =
        remember(date, locale) {
            DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale).format(date)
        }
    PickerRow(title, text, { open = true }, modifier)
    if (open) DateDialog(date, from, onDate, onDismiss = { open = false })
}

@Composable
private fun PickerRow(title: String, value: String, onClick: () -> Unit, modifier: Modifier) = RowFrame(
    title = title,
    modifier = modifier.clickable(role = Role.Button, onClick = onClick),
    supporting = value,
    trailing = {
        Icon(
            painterResource(R.drawable.ic_expand_more),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(time: LocalTime, onTime: (LocalTime) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTimePickerState(time.hour, time.minute)
    // The clock needs more height than a phone lying on its side has.
    val roomy = LocalConfiguration.current.screenHeightDp.dp >= TimePickerDialogDefaults.MinHeightForTimePicker
    var typing by rememberSaveable { mutableStateOf(false) }
    val mode = if (typing || !roomy) TimePickerDisplayMode.Input else TimePickerDisplayMode.Picker
    TimePickerDialog(
        onDismissRequest = onDismiss,
        title = { TimePickerDialogDefaults.Title(displayMode = mode) },
        modeToggleButton = {
            if (roomy) {
                TimePickerDialogDefaults.DisplayModeToggle(
                    onDisplayModeChange = { typing = !typing },
                    displayMode = mode
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
        confirmButton = {
            TextButton(
                onClick = {
                    onTime(LocalTime.of(state.hour, state.minute))
                    onDismiss()
                }
            ) { Text(stringResource(R.string.action_ok)) }
        }
    ) {
        if (mode == TimePickerDisplayMode.Input) TimeInput(state) else TimePicker(state)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateDialog(date: LocalDate, from: LocalDate, onDate: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val start = maxOf(date, from)
    val state =
        rememberDatePickerState(
            initialSelectedDateMillis = start.utcMillis(),
            yearRange = from.year..maxOf(from.year + YEARS_AHEAD, start.year),
            selectableDates =
                remember(from) {
                    object : SelectableDates {
                        override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= from.utcMillis()

                        override fun isSelectableYear(year: Int) = year >= from.year
                    }
                }
        )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
        confirmButton = {
            TextButton(
                onClick = {
                    state.selectedDateMillis?.let {
                        onDate(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate())
                    }
                    onDismiss()
                },
                enabled = state.selectedDateMillis != null
            ) { Text(stringResource(R.string.action_ok)) }
        }
    ) { DatePicker(state) }
}

/** The picker counts in days of UTC, whatever the phone's zone. */
private fun LocalDate.utcMillis() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private const val YEARS_AHEAD = 10
