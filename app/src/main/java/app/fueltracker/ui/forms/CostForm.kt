package app.fueltracker.ui.forms

import app.fueltracker.ui.common.launchUi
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

@Composable
fun CostForm(vm: CostViewModel, onDone: () -> Unit) {
    // Pop the back stack at most once, however many taps arrive before the screen goes away.
    var closed by remember { mutableStateOf(false) }
    val finish = { if (!closed) { closed = true; onDone() } }
    val s by vm.state.collectAsState()
    val scope = rememberCoroutineScope()
    var invalid by remember { mutableStateOf<CostField?>(null) }
    var markDone by remember { mutableStateOf<ReminderKind?>(null) }
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(vm) { vm.load() }
    LaunchedEffect(s.notFound) { if (s.notFound) finish() } // the record being edited no longer exists
    val enabled = s.loaded && !s.saving
    var confirm by remember { mutableStateOf<String?>(null) }

    fun save(confirmed: Boolean) = scope.launchUi {
        when (val r = vm.save(confirmed)) {
            is CostSaveResult.Saved -> if (r.markReminderDone != null) markDone = r.markReminderDone else finish()
            is CostSaveResult.NeedsConfirm -> confirm = r.message
            is CostSaveResult.Invalid -> invalid = r.field
            CostSaveResult.Ignored -> Unit
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(if (s.isEdit) "Edit cost" else "Add cost", style = MaterialTheme.typography.headlineMedium)
        OutlinedTextField(
            s.title, vm::onTitle, label = { Text("Title (optional)") }, singleLine = true, enabled = enabled,
            modifier = Modifier.fillMaxWidth().then(FormTarget),
        )
        NumberField(
            s.amount, { invalid = null; vm.onAmount(it) }, "Amount", enabled = enabled,
            isError = invalid == CostField.AMOUNT,
            supportingText = if (invalid == CostField.AMOUNT) "Enter an amount above 0" else null,
        )
        DateField(s.date, enabled, vm::onDate)
        NumberField(
            s.odometer, { invalid = null; vm.onOdometer(it) }, "Odometer (${s.distanceLabel}, optional)",
            decimal = false, enabled = enabled, isError = invalid == CostField.ODOMETER,
        )
        Column {
            OutlinedButton(onClick = { menu = true }, enabled = enabled, modifier = Modifier.fillMaxWidth().then(FormTarget)) {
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
            decimal = false, enabled = enabled, isError = invalid == CostField.REPEAT,
            supportingText = if (invalid == CostField.REPEAT) "Enter a whole number of months" else null,
        )
        OutlinedTextField(
            s.note, vm::onNote, label = { Text("Note (optional)") }, enabled = enabled,
            modifier = Modifier.fillMaxWidth().then(FormTarget),
        )
        FormButtons(
            enabled = enabled,
            onSave = { save(false) },
            onDelete = if (s.isEdit) ({ scope.launchUi { vm.delete(); finish() } }) else null,
            deleteQuestion = "Delete this cost?",
        )
    }

    confirm?.let { message ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { confirm = null; save(true) }, enabled = enabled, modifier = FormTarget) { Text("Save anyway") } },
            dismissButton = { TextButton(onClick = { confirm = null }, modifier = FormTarget) { Text("Cancel") } },
        )
    }

    markDone?.let { kind ->
        val name = s.reminderNames[kind] ?: "reminder"
        AlertDialog(
            onDismissRequest = { markDone = null; finish() },
            text = { Text("Mark $name as done?") },
            confirmButton = {
                TextButton(onClick = { scope.launchUi { vm.markReminderDone(kind); markDone = null; finish() } }, enabled = !s.saving, modifier = FormTarget) { Text("Mark done") }
            },
            dismissButton = { TextButton(onClick = { markDone = null; finish() }, modifier = FormTarget) { Text("Not now") } },
        )
    }
}
