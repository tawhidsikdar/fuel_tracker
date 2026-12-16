package app.fueltracker.ui.forms

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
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

@Composable
internal fun FormButtons(enabled: Boolean, onSave: () -> Unit, onDelete: (() -> Unit)?) {
    Button(onClick = onSave, enabled = enabled, modifier = Modifier.fillMaxWidth().then(FormTarget)) { Text("Save") }
    if (onDelete != null) {
        TextButton(onClick = onDelete, enabled = enabled, modifier = Modifier.fillMaxWidth().then(FormTarget)) {
            Text("Delete", color = MaterialTheme.colorScheme.error)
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
