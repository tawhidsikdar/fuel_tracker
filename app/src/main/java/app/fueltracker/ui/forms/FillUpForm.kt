package app.fueltracker.ui.forms

import app.fueltracker.ui.common.launchUi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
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

@Composable
fun FillUpForm(vm: FillUpViewModel, onDone: () -> Unit) {
    // Pop the back stack at most once, however many taps arrive before the screen goes away.
    var closed by remember { mutableStateOf(false) }
    val finish = { if (!closed) { closed = true; onDone() } }
    val s by vm.state.collectAsState()
    val scope = rememberCoroutineScope()
    var invalid by remember { mutableStateOf<FillUpField?>(null) }
    var confirm by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(vm) { vm.load() }
    LaunchedEffect(s.notFound) { if (s.notFound) finish() } // the record being edited no longer exists
    val enabled = s.loaded && !s.saving

    fun save(confirmed: Boolean) = scope.launchUi {
        when (val r = vm.save(confirmed)) {
            FillUpSaveResult.Saved -> finish()
            is FillUpSaveResult.NeedsConfirm -> confirm = r.message
            is FillUpSaveResult.Invalid -> invalid = r.field
            FillUpSaveResult.Ignored -> Unit
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(if (s.isEdit) "Edit fill-up" else "Add fill-up", style = MaterialTheme.typography.headlineMedium)
        NumberField(
            s.odometer, { invalid = null; vm.onOdometer(it) }, "Odometer (${s.distanceLabel})",
            decimal = false, enabled = enabled,
            isError = invalid == FillUpField.ODOMETER,
            supportingText = if (invalid == FillUpField.ODOMETER) "Enter the odometer reading" else s.odometerHint,
        )
        val amountsError = invalid == FillUpField.LITRES
        NumberField(s.litres, { invalid = null; vm.onLitres(it) }, if (s.volumeLabel == "L") "Litres" else "Gallons", isError = amountsError, enabled = enabled)
        NumberField(s.price, { invalid = null; vm.onPrice(it) }, if (s.volumeLabel == "L") "Price per litre" else "Price per gallon", enabled = enabled)
        NumberField(
            s.total, { invalid = null; vm.onTotal(it) }, "Total cost", isError = amountsError, enabled = enabled,
            supportingText = if (amountsError) "Fill in any two of litres, price and total" else null,
        )
        DateField(s.date, enabled, vm::onDate)
        TimeField(s.time, enabled, vm::onTime)
        Column {
            OutlinedTextField(
                s.station, vm::onStation, label = { Text("Station (optional)") }, singleLine = true, enabled = enabled,
                modifier = Modifier.fillMaxWidth().then(FormTarget),
            )
            s.stationSuggestions.take(5).forEach { name ->
                Text(
                    name,
                    Modifier.fillMaxWidth().then(FormTarget).clickable { vm.onStation(name) }.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }
        LabeledSwitchRow("Full tank", s.full, enabled, vm::onFull)
        LabeledSwitchRow("Missed the previous fill-up", s.missedPrevious, enabled, vm::onMissedPrevious)
        OutlinedTextField(
            s.note, vm::onNote, label = { Text("Note (optional)") }, enabled = enabled,
            modifier = Modifier.fillMaxWidth().then(FormTarget),
        )
        FormButtons(
            enabled = enabled,
            onSave = { save(false) },
            onDelete = if (s.isEdit) ({ scope.launchUi { vm.delete(); finish() } }) else null,
            deleteQuestion = "Delete this fill-up?",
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
}
