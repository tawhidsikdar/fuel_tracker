package app.fueltracker.ui.forms

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import android.text.format.DateFormat
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.ZoneOffset

/** Minimum touch target height used by every tappable form control. */
internal val FormTarget = Modifier.defaultMinSize(minHeight = 48.dp)

@Composable
internal fun NumberField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    decimal: Boolean = true,
    isError: Boolean = false,
    supportingText: String? = null,
    enabled: Boolean = true,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        enabled = enabled,
        isError = isError,
        supportingText = supportingText?.takeIf { it.isNotEmpty() }?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
        modifier = modifier.fillMaxWidth().then(FormTarget),
    )
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun DateField(date: LocalDate, enabled: Boolean, onChange: (LocalDate) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, enabled = enabled, modifier = Modifier.fillMaxWidth().then(FormTarget)) {
        Text("Date: $date")
    }
    if (open) {
        val picker = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        picker.selectedDateMillis?.let { onChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                        open = false
                    },
                    modifier = FormTarget,
                ) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { open = false }, modifier = FormTarget) { Text("Cancel") } },
        ) { DatePicker(picker) }
    }
}

/** Time of day, to the minute; the button shows "Time: 08:42". */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun TimeField(time: LocalTime, enabled: Boolean, onChange: (LocalTime) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val context = LocalContext.current
    OutlinedButton(
        onClick = { open = true }, enabled = enabled,
        modifier = Modifier.fillMaxWidth().then(FormTarget).testTag("time-field"),
    ) {
        Text("Time: " + time.format(HOUR_MINUTE))
    }
    if (open) {
        val picker = rememberTimePickerState(time.hour, time.minute, is24Hour = DateFormat.is24HourFormat(context))
        AlertDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val picked = LocalTime.of(picker.hour, picker.minute)
                        // Keep the stored seconds when the minute did not change (an edit that only reopened the dialog).
                        if (picked != time.withSecond(0).withNano(0)) onChange(picked)
                        open = false
                    },
                    modifier = FormTarget,
                ) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { open = false }, modifier = FormTarget) { Text("Cancel") } },
            text = { TimePicker(picker) },
        )
    }
}

private val HOUR_MINUTE: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/** Save, and Delete when [onDelete] is given. With [deleteQuestion], Delete asks it first (Delete / Cancel). */
@Composable
internal fun FormButtons(enabled: Boolean, onSave: () -> Unit, onDelete: (() -> Unit)?, deleteQuestion: String? = null) {
    var asking by remember { mutableStateOf(false) }
    Button(onClick = onSave, enabled = enabled, modifier = Modifier.fillMaxWidth().then(FormTarget)) { Text("Save") }
    if (onDelete != null) {
        TextButton(
            onClick = { if (deleteQuestion == null) onDelete() else asking = true },
            enabled = enabled, modifier = Modifier.fillMaxWidth().then(FormTarget),
        ) {
            Text("Delete", color = MaterialTheme.colorScheme.error)
        }
        if (asking && deleteQuestion != null) {
            AlertDialog(
                onDismissRequest = { asking = false },
                text = { Text(deleteQuestion) },
                confirmButton = {
                    TextButton(onClick = { asking = false; onDelete() }, enabled = enabled, modifier = FormTarget.testTag("confirm-delete")) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = { TextButton(onClick = { asking = false }, modifier = FormTarget) { Text("Cancel") } },
            )
        }
    }
}

@Composable
internal fun LabeledSwitchRow(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().then(FormTarget).padding(vertical = 4.dp)) {
        androidx.compose.material3.Checkbox(checked, onChange, enabled = enabled)
        Text(label, Modifier.padding(start = 8.dp, top = 12.dp))
    }
}
