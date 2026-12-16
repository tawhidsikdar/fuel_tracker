package app.fueltracker.ui.forms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.fueltracker.core.model.ReminderKind
import kotlinx.coroutines.launch

@Composable
fun CostForm(vm: CostViewModel, onDone: () -> Unit) {
    val s by vm.state.collectAsState()
    val scope = rememberCoroutineScope()
    var invalid by remember { mutableStateOf<CostField?>(null) }
    var markDone by remember { mutableStateOf<ReminderKind?>(null) }
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(vm) { vm.load() }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(if (s.isEdit) "Edit cost" else "Add cost", style = MaterialTheme.typography.headlineMedium)
        OutlinedTextField(
            s.title, vm::onTitle, label = { Text("Title (optional)") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().then(FormTarget),
        )
        NumberField(
            s.amount, { invalid = null; vm.onAmount(it) }, "Amount",
            isError = invalid == CostField.AMOUNT,
            supportingText = if (invalid == CostField.AMOUNT) "Enter an amount above 0" else null,
        )
        DateField(s.date, vm::onDate)
        NumberField(
            s.odometer, { invalid = null; vm.onOdometer(it) }, "Odometer (km, optional)",
            decimal = false, isError = invalid == CostField.ODOMETER,
        )
        Column {
            OutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth().then(FormTarget)) {
                Text("Category: " + (s.categories.firstOrNull { it.id == s.categoryId }?.name ?: "—"))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                s.categories.forEach { c ->
                    DropdownMenuItem(text = { Text(c.name) }, onClick = { vm.onCategory(c.id); menu = false }, modifier = FormTarget)
                }
            }
        }
        NumberField(
            s.repeatMonths, { invalid = null; vm.onRepeatMonths(it) }, "Repeat every N months (optional)",
            decimal = false, isError = invalid == CostField.REPEAT,
            supportingText = if (invalid == CostField.REPEAT) "Enter a whole number of months" else null,
        )
        OutlinedTextField(
            s.note, vm::onNote, label = { Text("Note (optional)") },
            modifier = Modifier.fillMaxWidth().then(FormTarget),
        )
        FormButtons(
            onSave = {
                scope.launch {
                    when (val r = vm.save()) {
                        is CostSaveResult.Saved -> if (r.markReminderDone != null) markDone = r.markReminderDone else onDone()
                        is CostSaveResult.Invalid -> invalid = r.field
                    }
                }
            },
            onDelete = if (s.isEdit) ({ scope.launch { vm.delete(); onDone() } }) else null,
        )
    }

    markDone?.let { kind ->
        val name = s.reminderNames[kind] ?: "reminder"
        AlertDialog(
            onDismissRequest = { markDone = null; onDone() },
            text = { Text("Mark $name as done?") },
            confirmButton = {
                TextButton(onClick = { scope.launch { vm.markReminderDone(kind); markDone = null; onDone() } }, modifier = FormTarget) { Text("Mark done") }
            },
            dismissButton = { TextButton(onClick = { markDone = null; onDone() }, modifier = FormTarget) { Text("Not now") } },
        )
    }
}
