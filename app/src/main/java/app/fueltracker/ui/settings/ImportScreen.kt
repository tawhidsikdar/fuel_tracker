package app.fueltracker.ui.settings

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/** Fuelio's .csv files, including those a provider labels oddly (which the picker would otherwise grey out). */
val IMPORT_MIME_TYPES: Array<String> =
    arrayOf("text/*", "text/csv", "text/comma-separated-values", "application/csv", "application/octet-stream")

private val Target = Modifier.defaultMinSize(minHeight = 48.dp)

/** Settings › Import from Fuelio (§8). [onDone] gets the id of the first imported vehicle. */
@Composable
fun ImportScreen(vm: ImportViewModel, distanceLabel: String, onDone: (Long) -> Unit) {
    val context = LocalContext.current
    val state by vm.state.collectAsState()
    var finished by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val resolver = context.contentResolver
        vm.startLoad(uris.map { uri -> ImportFile(displayName(resolver, uri)) { readText(resolver, uri) } })
    }
    LaunchedEffect(state) {
        val s = state
        if (s is ImportState.Done && !finished) { finished = true; onDone(s.vehicleId) }
    }

    Column(
        Modifier.fillMaxSize().testTag("screen-Import").verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Import from Fuelio", style = MaterialTheme.typography.headlineMedium)
        when (val s = state) {
            ImportState.Idle, is ImportState.Done -> {
                Text(
                    "In Fuelio, export your data as CSV (one file per vehicle), then choose the files here. " +
                        "Nothing is saved until you confirm.",
                )
                Button(onClick = { pick.launch(IMPORT_MIME_TYPES) }, modifier = Target.fillMaxWidth()) {
                    Text("Choose Fuelio CSV files")
                }
            }
            ImportState.Parsing -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.padding(end = 12.dp))
                Text("Reading…")
            }
            is ImportState.Error -> {
                Text(s.message, color = MaterialTheme.colorScheme.error)
                Button(onClick = { vm.reset(); pick.launch(IMPORT_MIME_TYPES) }, modifier = Target.fillMaxWidth()) {
                    Text("Choose other files")
                }
            }
            is ImportState.Preview -> {
                s.items.forEachIndexed { i, item ->
                    PreviewCard(item, distanceLabel, invalid = s.invalidIndex == i, enabled = !s.importing,
                        onStartOdometer = { vm.onStartOdometer(i, it) }, onOilChange = { vm.onSetOilChange(i, it) })
                }
                Button(
                    onClick = { vm.startImport() },
                    enabled = !s.importing,
                    modifier = Target.fillMaxWidth(),
                ) { Text(if (s.importing) "Importing…" else "Import") }
                OutlinedButton(
                    onClick = { pick.launch(IMPORT_MIME_TYPES) },
                    enabled = !s.importing,
                    modifier = Target.fillMaxWidth(),
                ) { Text("Choose other files") }
            }
        }
    }
}

@Composable
private fun PreviewCard(
    item: ImportPreviewItem,
    distanceLabel: String,
    invalid: Boolean,
    enabled: Boolean,
    onStartOdometer: (String) -> Unit,
    onOilChange: (Boolean) -> Unit,
) {
    var showWarnings by rememberSaveable(item.fileName, item.vehicleName) { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth().testTag("import-card")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(item.vehicleName, style = MaterialTheme.typography.titleMedium)
            Text(
                if (item.existingVehicleId != null) "Adds to your vehicle \"${item.vehicleName}\"" else "New vehicle",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(item.summaryText)
            item.duplicatesText?.let { Text(it) }
            if (item.warnings.isNotEmpty()) {
                val n = item.warnings.size
                Text(
                    "$n warning${if (n == 1) "" else "s"} ${if (showWarnings) "▾" else "▸"}",
                    color = MaterialTheme.colorScheme.error,
                    modifier = Target.fillMaxWidth().clickable(role = Role.Button) { showWarnings = !showWarnings }
                        .padding(vertical = 12.dp),
                )
                if (showWarnings) item.warnings.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
            }
            OutlinedTextField(
                value = item.startOdometer,
                onValueChange = onStartOdometer,
                label = { Text("Odometer when you got it ($distanceLabel)") },
                supportingText = { Text(if (invalid) "Enter a number, 0 or more" else "Used for cost per $distanceLabel") },
                isError = invalid,
                singleLine = true,
                enabled = enabled,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Target.fillMaxWidth(),
            )
            item.oilChangeText?.let { text ->
                Row(
                    Target.fillMaxWidth().toggleable(item.setOilChange, enabled, Role.Checkbox, onOilChange),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = item.setOilChange, onCheckedChange = null, enabled = enabled)
                    Text(text, Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}

private fun displayName(resolver: ContentResolver, uri: Uri): String =
    runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment ?: "file"

private fun readText(resolver: ContentResolver, uri: Uri): String =
    (resolver.openInputStream(uri) ?: throw java.io.FileNotFoundException(uri.toString()))
        .bufferedReader(Charsets.UTF_8).use { it.readText() }
