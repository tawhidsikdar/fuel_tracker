package app.fueltracker.ui.reminders

import app.fueltracker.ui.common.launchUi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.fueltracker.ui.forms.DateField
import app.fueltracker.ui.forms.FormButtons
import app.fueltracker.ui.forms.FormTarget
import app.fueltracker.ui.forms.NumberField
import java.time.LocalDate

@Composable
fun ReminderEditScreen(vm: ReminderEditViewModel, onDone: () -> Unit) {
    // Pop the back stack at most once, however many taps arrive before the screen goes away.
    var closed by remember { mutableStateOf(false) }
    val finish = { if (!closed) { closed = true; onDone() } }
    val s by vm.state.collectAsState()
    val scope = rememberCoroutineScope()
    var invalid by remember { mutableStateOf<ReminderField?>(null) }
    LaunchedEffect(vm) { vm.load() }
    LaunchedEffect(s.notFound) { if (s.notFound) finish() } // the reminder being edited no longer exists
    val enabled = s.loaded && !s.saving && !s.notFound
    val intervalError = invalid == ReminderField.INTERVAL

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(if (s.isEdit) "Edit reminder" else "Add reminder", style = MaterialTheme.typography.headlineMedium)
        OutlinedTextField(
            s.name, { invalid = null; vm.onName(it) }, label = { Text("Name") }, singleLine = true, enabled = enabled,
            isError = invalid == ReminderField.NAME,
            supportingText = if (invalid == ReminderField.NAME) ({ Text("Enter a name") }) else null,
            modifier = Modifier.fillMaxWidth().then(FormTarget).testTag("reminder-name"),
        )
        NumberField(
            s.intervalKm, { invalid = null; vm.onIntervalKm(it) }, "Interval (${s.distanceLabel})", decimal = s.distanceLabel != "km", enabled = enabled,
            isError = intervalError, modifier = Modifier.testTag("reminder-interval-km"),
        )
        NumberField(
            s.intervalMonths, { invalid = null; vm.onIntervalMonths(it) }, "Interval (months)", decimal = false, enabled = enabled,
            isError = intervalError, modifier = Modifier.testTag("reminder-interval-months"),
            supportingText = if (intervalError) "Enter an interval in ${s.distanceLabel} or months" else null,
        )
        NumberField(
            s.lastOdometer, { invalid = null; vm.onLastOdometer(it) }, "Last done at (${s.distanceLabel})", decimal = s.distanceLabel != "km", enabled = enabled,
            isError = invalid == ReminderField.LAST_ODOMETER, modifier = Modifier.testTag("reminder-last-odometer"),
        )
        val lastDate = s.lastDate
        if (lastDate == null) {
            OutlinedButton(
                onClick = { vm.onLastDate(LocalDate.now()) }, enabled = enabled,
                modifier = Modifier.fillMaxWidth().then(FormTarget),
            ) { Text("Set last done date") }
        } else {
            DateField(lastDate, enabled, vm::onLastDate)
            TextButton(onClick = { vm.onLastDate(null) }, enabled = enabled, modifier = Modifier.fillMaxWidth().then(FormTarget)) {
                Text("Clear last done date")
            }
        }
        NumberField(
            s.soonKm, { invalid = null; vm.onSoonKm(it) }, "Due soon within (${s.distanceLabel})", decimal = s.distanceLabel != "km", enabled = enabled,
            isError = invalid == ReminderField.SOON_KM, modifier = Modifier.testTag("reminder-soon-km"),
        )
        NumberField(
            s.soonDays, { invalid = null; vm.onSoonDays(it) }, "Due soon within (days)", decimal = false, enabled = enabled,
            isError = invalid == ReminderField.SOON_DAYS, modifier = Modifier.testTag("reminder-soon-days"),
        )
        if (s.isEdit) {
            OutlinedButton(
                onClick = { scope.launchUi { vm.markDoneNow(); finish() } }, enabled = enabled,
                modifier = Modifier.fillMaxWidth().then(FormTarget),
            ) { Text("Mark done now") }
            OutlinedButton(
                onClick = { scope.launchUi { vm.snooze(); finish() } }, enabled = enabled,
                modifier = Modifier.fillMaxWidth().then(FormTarget),
            ) { Text("Snooze 7 days") }
        }
        FormButtons(
            enabled = enabled,
            onSave = {
                scope.launchUi {
                    when (val r = vm.save()) {
                        ReminderSaveResult.Saved -> finish()
                        is ReminderSaveResult.Invalid -> invalid = r.field
                        ReminderSaveResult.Ignored -> Unit
                    }
                }
            },
            onDelete = if (s.canDelete) ({ scope.launchUi { vm.delete(); finish() } }) else null,
        )
    }
}
