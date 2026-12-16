package app.fueltracker.ui.onboarding

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.fueltracker.core.model.VehicleType
import kotlinx.coroutines.launch

private val TouchTarget = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)

@Composable
fun OnboardingScreen(vm: OnboardingViewModel, onImport: () -> Unit) {
    val s by vm.state.collectAsState()
    val scope = rememberCoroutineScope()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when (s.step) {
            OnboardingStep.WELCOME -> {
                Spacer(Modifier.height(48.dp))
                Text("Welcome to Fuel Tracker", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "Log fill-ups and costs, see your mileage, and get reminders. Everything stays on this phone.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(24.dp))
                Button(onClick = onImport, modifier = TouchTarget) { Text("Import from Fuelio") }
                OutlinedButton(onClick = { vm.go(OnboardingStep.VEHICLE) }, modifier = TouchTarget) { Text("Start fresh") }
            }

            OnboardingStep.VEHICLE -> {
                Text("Your vehicle", style = MaterialTheme.typography.headlineMedium)
                OutlinedTextField(
                    s.name, { v -> vm.update { it.copy(name = v) } },
                    label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Type", style = MaterialTheme.typography.labelLarge)
                    VehicleType.entries.forEach { t ->
                        FilterChip(
                            selected = s.type == t,
                            onClick = { vm.update { it.copy(type = t) } },
                            label = { Text(t.name.lowercase().replaceFirstChar { c -> c.uppercase() }) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        )
                    }
                }
                NumberField("Tank size (litres)", s.tankLitres) { v -> vm.update { it.copy(tankLitres = v) } }
                NumberField("Current odometer (km)", s.odometer) { v -> vm.update { it.copy(odometer = v) } }
                Button(
                    enabled = s.vehicleValid,
                    onClick = {
                        scope.launch { vm.saveVehicle(); vm.go(OnboardingStep.INTERVALS) }
                    },
                    modifier = TouchTarget,
                ) { Text("Next") }
            }

            OnboardingStep.INTERVALS -> {
                Text("Reminders", style = MaterialTheme.typography.headlineMedium)
                Text("Oil change", style = MaterialTheme.typography.titleMedium)
                NumberField("Every (km), optional", s.oilKm) { v -> vm.update { it.copy(oilKm = v) } }
                NumberField("Every (months), optional", s.oilMonths) { v -> vm.update { it.copy(oilMonths = v) } }
                Text("Service", style = MaterialTheme.typography.titleMedium)
                NumberField("Every (km)", s.serviceKm) { v -> vm.update { it.copy(serviceKm = v) } }
                NumberField("Every (months)", s.serviceMonths) { v -> vm.update { it.copy(serviceMonths = v) } }
                Button(
                    onClick = { scope.launch { vm.saveIntervals(); vm.go(OnboardingStep.TRACKING) } },
                    modifier = TouchTarget,
                ) { Text("Next") }
            }

            OnboardingStep.TRACKING -> TrackingStep(vm)
        }
    }
}

@Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value, onChange,
        label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun TrackingStep(vm: OnboardingViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refused by remember { mutableStateOf(false) }
    var finishing by remember { mutableStateOf(false) }

    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

    // Background location and activity recognition only exist as runtime permissions on API 29+.
    fun needed(p: String) = when (p) {
        Manifest.permission.ACCESS_BACKGROUND_LOCATION, Manifest.permission.ACTIVITY_RECOGNITION ->
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        Manifest.permission.POST_NOTIFICATIONS -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        else -> true
    }

    fun finish() {
        if (finishing) return
        finishing = true
        val fine = granted(Manifest.permission.ACCESS_FINE_LOCATION)
        val bg = fine && (!needed(Manifest.permission.ACCESS_BACKGROUND_LOCATION) || granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
        val act = !needed(Manifest.permission.ACTIVITY_RECOGNITION) || granted(Manifest.permission.ACTIVITY_RECOGNITION)
        scope.launch { vm.finish(fine, bg, act) }
    }

    var current by remember { mutableStateOf<String?>(null) }
    val asked = remember { mutableSetOf<String>() }
    lateinit var requestNext: () -> Unit
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok && current != Manifest.permission.POST_NOTIFICATIONS) refused = true
        requestNext()
    }
    requestNext = {
        // In order: location, then background location (only once location is granted), activity, notifications.
        val next = listOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_BACKGROUND_LOCATION,
            Manifest.permission.ACTIVITY_RECOGNITION,
            Manifest.permission.POST_NOTIFICATIONS,
        ).firstOrNull { p ->
            p !in asked && needed(p) && !granted(p) &&
                (p != Manifest.permission.ACCESS_BACKGROUND_LOCATION || granted(Manifest.permission.ACCESS_FINE_LOCATION))
        }
        if (next != null) {
            asked += next
            current = next
            launcher.launch(next)
        } else if (!refused) {
            finish()
        }
    }

    Text("Ride tracking", style = MaterialTheme.typography.headlineMedium)
    Text(
        "To count your distance automatically, the app notices when you start riding and then uses GPS only for the length of the ride. " +
            "It needs location (also in the background), activity recognition and notifications. Route points are never kept.",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (refused) {
        Text("No problem — the app will estimate your distance instead.", color = MaterialTheme.colorScheme.onSurface)
        Button(onClick = { finish() }, modifier = TouchTarget) { Text("Continue") }
    } else {
        Button(onClick = { requestNext() }, modifier = TouchTarget) { Text("Allow tracking") }
        OutlinedButton(
            onClick = { refused = true },
            modifier = TouchTarget,
            colors = ButtonDefaults.outlinedButtonColors(),
        ) { Text("Not now") }
    }
}
