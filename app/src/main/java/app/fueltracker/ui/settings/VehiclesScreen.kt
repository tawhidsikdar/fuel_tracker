package app.fueltracker.ui.settings

import app.fueltracker.ui.common.launchUi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.fueltracker.core.model.Vehicle
import app.fueltracker.core.model.VehicleType

private val Target = Modifier.defaultMinSize(minHeight = 48.dp)

/** Optional vehicle colours (ARGB). */
private val Palette = listOf(0xFFFF5A1F, 0xFF2563EB, 0xFF16A34A, 0xFF9333EA, 0xFF111111, 0xFFDC2626).map { it.toInt() }
private val ColorNames = listOf("Orange", "Blue", "Green", "Purple", "Black", "Red")

/** Settings › Vehicles (§5.7). */
@Composable
fun VehiclesScreen(vm: VehiclesViewModel) {
    val scope = rememberCoroutineScope()
    val vehicles by vm.vehicles.collectAsState()
    val form by vm.form.collectAsState()
    var notice by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier.fillMaxSize().testTag("screen-Vehicles").verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Vehicles", style = MaterialTheme.typography.headlineMedium)
        val list = vehicles ?: return@Column
        list.forEach { v ->
            VehicleRow(
                v,
                onEdit = { scope.launchUi { vm.edit(v.id) } },
                onArchive = {
                    scope.launchUi {
                        notice = if (v.archived) { vm.unarchive(v.id); null }
                        else if (!vm.archive(v.id)) "Your last active vehicle can't be archived" else null
                    }
                },
            )
        }
        notice?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(onClick = { scope.launchUi { vm.edit(null) } }, modifier = Target.fillMaxWidth()) { Text("Add vehicle") }
    }

    form?.let { f -> VehicleDialog(vm, f) }
}

@Composable
private fun VehicleRow(v: Vehicle, onEdit: () -> Unit, onArchive: () -> Unit) {
    Row(Target.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).then(Target).clickable(role = Role.Button, onClick = onEdit),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(14.dp).clip(CircleShape)
                    .background(v.color?.let { Color(it) } ?: Color.Transparent)
                    .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
            )
            Column(Modifier.padding(start = 12.dp)) {
                Text(v.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    (if (v.archived) "Archived · " else "") + v.type.label(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        TextButton(onClick = onArchive, modifier = Target) { Text(if (v.archived) "Unarchive" else "Archive") }
    }
}

private fun VehicleType.label() = when (this) {
    VehicleType.MOTORBIKE -> "Motorbike"
    VehicleType.CAR -> "Car"
    VehicleType.OTHER -> "Other"
}

@Composable
private fun VehicleDialog(vm: VehiclesViewModel, f: VehicleForm) {
    val scope = rememberCoroutineScope()
    var invalid by remember { mutableStateOf<VehicleField?>(null) }
    AlertDialog(
        onDismissRequest = { vm.close() },
        title = { Text(if (f.id == 0L) "Add vehicle" else "Edit vehicle") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    f.name, { v -> invalid = null; vm.update { it.copy(name = v) } }, label = { Text("Name") },
                    singleLine = true, isError = invalid == VehicleField.NAME, modifier = Target.fillMaxWidth(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VehicleType.entries.forEach { t ->
                        FilterChip(f.type == t, { vm.update { it.copy(type = t) } }, { Text(t.label()) }, modifier = Target)
                    }
                }
                OutlinedTextField(
                    f.tank, { v -> invalid = null; vm.update { it.copy(tank = v) } },
                    label = { Text("Tank capacity (${f.volumeLabel})") }, singleLine = true,
                    isError = invalid == VehicleField.TANK,
                    supportingText = if (invalid == VehicleField.TANK) ({ Text("Enter a number above 0") }) else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Target.fillMaxWidth(),
                )
                OutlinedTextField(
                    f.startOdometer, { v -> invalid = null; vm.update { it.copy(startOdometer = v) } },
                    label = { Text("Starting odometer (${f.distanceLabel})") }, singleLine = true,
                    isError = invalid == VehicleField.START_ODOMETER,
                    supportingText = { Text(if (invalid == VehicleField.START_ODOMETER) "Enter a number, 0 or more" else "When you got it") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Target.fillMaxWidth(),
                )
                Text("Colour (optional)", color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Palette.forEachIndexed { i, c ->
                        val selected = f.color == c
                        Box(
                            Modifier.size(48.dp)
                                .semantics { contentDescription = ColorNames[i] + if (selected) ", selected" else "" }
                                .clickable(role = Role.RadioButton) { vm.update { it.copy(color = if (selected) null else c) } },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier.size(if (selected) 36.dp else 28.dp).clip(CircleShape).background(Color(c))
                                    .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    scope.launchUi {
                        when (val r = vm.save()) {
                            is VehicleSaveResult.Invalid -> invalid = r.field
                            else -> Unit
                        }
                    }
                },
                enabled = !f.saving,
                modifier = Target,
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = { vm.close() }, modifier = Target) { Text("Cancel") } },
    )
}
