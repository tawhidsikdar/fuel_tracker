package app.fueltracker.ui.settings

import app.fueltracker.ui.common.launchUi
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.fueltracker.data.DistanceUnit
import app.fueltracker.data.EconomyUnit
import app.fueltracker.data.PrefsData
import app.fueltracker.data.VolumeUnit
import app.fueltracker.ui.common.Format
import app.fueltracker.ui.common.Units
import kotlinx.coroutines.launch

private val Target = Modifier.defaultMinSize(minHeight = 48.dp)

/** Settings (§5.7). */
@Composable
fun SettingsScreen(
    vm: SettingsViewModel,
    data: DataViewModel,
    onOpenVehicles: () -> Unit,
    onOpenTracking: () -> Unit,
    onOpenImport: () -> Unit,
) {
    val p by vm.ui.collectAsState()
    Column(
        Modifier.fillMaxSize().testTag("screen-Settings").verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium)
        LinkRow("Vehicles", "Add, edit or archive", onOpenVehicles)
        HorizontalDivider()
        val prefs = p ?: return@Column
        UnitsSection(vm, prefs)
        HorizontalDivider()
        CurrencySection(vm, prefs)
        HorizontalDivider()
        RefuelAlertSection(vm, prefs)
        HorizontalDivider()
        LinkRow("Distance tracking", if (prefs.trackingEnabled) "On" else "Off", onOpenTracking)
        HorizontalDivider()
        DataSection(data, onOpenImport)
        HorizontalDivider()
        AboutSection()
    }
}

@Composable
private fun SectionTitle(text: String) = Text(text, style = MaterialTheme.typography.titleMedium)

@Composable
private fun LinkRow(title: String, subtitle: String, onClick: () -> Unit) {
    Column(
        Target.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun <T> ChoiceRow(label: String, options: List<Pair<T, String>>, selected: T, onSelect: suspend (T) -> Unit) {
    val scope = rememberCoroutineScope()
    Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, text) ->
            FilterChip(
                selected = value == selected,
                onClick = { scope.launchUi { onSelect(value) } },
                label = { Text(text) },
                modifier = Target,
            )
        }
    }
}

@Composable
private fun UnitsSection(vm: SettingsViewModel, p: PrefsData) {
    SectionTitle("Units")
    ChoiceRow("Distance", listOf(DistanceUnit.KM to "km", DistanceUnit.MI to "miles"), p.distanceUnit, vm::setDistanceUnit)
    ChoiceRow("Volume", listOf(VolumeUnit.L to "litres", VolumeUnit.GAL to "US gallons"), p.volumeUnit, vm::setVolumeUnit)
    ChoiceRow("Fuel economy", listOf(EconomyUnit.KM_L to "km/L", EconomyUnit.L_100KM to "L/100 km"), p.units, vm::setEconomyUnit)
}

@Composable
private fun CurrencySection(vm: SettingsViewModel, p: PrefsData) {
    val scope = rememberCoroutineScope()
    var text by rememberSaveable { mutableStateOf(p.currency) }
    SectionTitle("Currency")
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = text, onValueChange = { text = it }, singleLine = true,
            label = { Text("Symbol or code") },
            supportingText = { Text("Empty uses your phone's region" + (regionCurrency()?.let { " ($it)" } ?: "")) },
            modifier = Modifier.weight(1f).then(Target),
        )
        TextButton(
            onClick = { scope.launchUi { vm.setCurrency(text); text = text.trim() } },
            enabled = text.trim() != p.currency,
            modifier = Target.padding(start = 8.dp),
        ) { Text("Save") }
    }
}

@Composable
private fun SwitchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Target.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** A number field with a Save button; [save] returns false for an invalid value. */
@Composable
private fun NumberSetting(initial: String, label: String, error: String, enabled: Boolean, save: suspend (String) -> Boolean) {
    val scope = rememberCoroutineScope()
    var text by remember(initial) { mutableStateOf(initial) }
    var invalid by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = text, onValueChange = { text = it; invalid = false }, singleLine = true, enabled = enabled,
            label = { Text(label) }, isError = invalid,
            supportingText = if (invalid) ({ Text(error) }) else null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.weight(1f).then(Target),
        )
        TextButton(
            onClick = { scope.launchUi { invalid = !save(text) } },
            enabled = enabled && text != initial,
            modifier = Target.padding(start = 8.dp),
        ) { Text("Save") }
    }
}

@Composable
private fun RefuelAlertSection(vm: SettingsViewModel, p: PrefsData) {
    val scope = rememberCoroutineScope()
    val unit = Format.distanceLabel(p.distanceUnit)
    SectionTitle("Refuel alert")
    SwitchRow("Every so many $unit since a fill-up", p.refuelAlertOn) { scope.launchUi { vm.setRefuelAlertOn(it) } }
    NumberSetting(
        Units.distanceField(p.refuelAlertKm, p.distanceUnit), "Distance ($unit)", "Enter a number above 0",
        p.refuelAlertOn, vm::setRefuelAlertDistance,
    )
    SwitchRow("When estimated fuel left drops below a level", p.fuelLowOn) { scope.launchUi { vm.setFuelLowOn(it) } }
    NumberSetting(
        Units.field(p.fuelLowFraction * 100, converted = true), "Fuel left (%)", "Enter a number between 0 and 100",
        p.fuelLowOn, vm::setFuelLowPercent,
    )
}

@Composable
private fun DataSection(vm: DataViewModel, onOpenImport: () -> Unit) {
    val message by vm.message.collectAsState()
    val busy by vm.busy.collectAsState()
    var confirmRestore by remember { mutableStateOf(false) }

    val saveCosts = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) vm.exportCosts(uri)
    }
    // Fill-ups first, then the costs file is offered straight after.
    val saveFillUps = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) {
            vm.exportFillUps(uri) // runs in the view model; the costs file is offered straight away
            saveCosts.launch(vm.costsFileName())
        }
    }
    val saveBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.backup(uri)
    }
    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.restore(uri)
    }

    SectionTitle("Data")
    LinkRow("Import from Fuelio", "Bring in your Fuelio history from its CSV export", onOpenImport)
    OutlinedButton(onClick = { vm.clearMessage(); saveFillUps.launch(vm.fillUpsFileName()) }, enabled = !busy, modifier = Target.fillMaxWidth()) {
        Text("Export CSV")
    }
    OutlinedButton(onClick = { vm.clearMessage(); saveBackup.launch(vm.backupFileName()) }, enabled = !busy, modifier = Target.fillMaxWidth()) {
        Text("Back up")
    }
    OutlinedButton(onClick = { vm.clearMessage(); confirmRestore = true }, enabled = !busy, modifier = Target.fillMaxWidth()) {
        Text("Restore")
    }
    message?.let { Text(it, modifier = Modifier.testTag("data-message")) }

    if (confirmRestore) {
        AlertDialog(
            onDismissRequest = { confirmRestore = false },
            title = { Text("Restore from a backup?") },
            text = { Text("This replaces all data in the app.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRestore = false
                    openBackup.launch(arrayOf("application/json", "application/octet-stream", "text/*"))
                }, modifier = Target) { Text("Choose backup") }
            },
            dismissButton = { TextButton(onClick = { confirmRestore = false }, modifier = Target) { Text("Cancel") } },
        )
    }
}

@Composable
private fun AboutSection() {
    val context = LocalContext.current
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
    }
    val licences = remember {
        runCatching { context.assets.list("licenses")?.sorted() }.getOrNull().orEmpty()
    }
    var open by remember { mutableStateOf<String?>(null) }
    SectionTitle("About")
    Text("Fuel Tracker $version. All data stays on this phone.")
    licences.forEach { name ->
        Text(
            name.removeSuffix(".txt").replace('-', ' '),
            color = MaterialTheme.colorScheme.primary,
            modifier = Target.fillMaxWidth().clickable(role = Role.Button) { open = name }.padding(vertical = 12.dp),
        )
    }
    open?.let { name ->
        val text = remember(name) {
            runCatching { context.assets.open("licenses/$name").bufferedReader().use { it.readText() } }.getOrDefault("")
        }
        AlertDialog(
            onDismissRequest = { open = null },
            title = { Text(name.removeSuffix(".txt")) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(text, style = MaterialTheme.typography.bodySmall) } },
            confirmButton = { TextButton(onClick = { open = null }, modifier = Target) { Text("Close") } },
        )
    }
}

private fun regionCurrency(): String? =
    runCatching { java.util.Currency.getInstance(java.util.Locale.getDefault()).getSymbol(java.util.Locale.getDefault()) }.getOrNull()
