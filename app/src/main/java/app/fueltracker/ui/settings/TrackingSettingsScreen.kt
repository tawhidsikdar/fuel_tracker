package app.fueltracker.ui.settings

import app.fueltracker.ui.common.launchUi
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.fueltracker.ui.common.TrackingPermissions
import app.fueltracker.ui.common.rememberTrackingPermissionRequest

private val TouchTarget = Modifier.defaultMinSize(minHeight = 48.dp)

/** Settings › Distance tracking (§5.7, §7). */
@Composable
fun TrackingSettingsScreen(vm: TrackingSettingsViewModel, onOpenRides: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ui by vm.ui.collectAsState()
    var refused by remember { mutableStateOf(false) }
    // Bumped on every resume so the permission rows are read again after a visit to the system settings.
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        vm.refresh()
        onPauseOrDispose { }
    }

    val request = rememberTrackingPermissionRequest {
        scope.launchUi { refused = !vm.setEnabled(true).await() }
    }

    Column(
        Modifier.fillMaxSize().testTag("screen-TrackingSettings").verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Distance tracking", style = MaterialTheme.typography.headlineMedium)
        val s = ui ?: return@Column

        Row(
            Modifier.fillMaxWidth().then(TouchTarget).toggleable(
                value = s.enabled, role = Role.Switch,
                onValueChange = { on ->
                    scope.launchUi {
                        refused = false
                        if (on && !vm.setEnabled(true).await()) request() else if (!on) vm.setEnabled(false).await()
                    }
                },
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Track rides automatically", Modifier.weight(1f))
            Switch(checked = s.enabled, onCheckedChange = null)
        }
        if (refused) {
            Text(
                "Some permissions are missing, so the app estimates your distance. Use Fix to allow them.",
                color = MaterialTheme.colorScheme.error,
            )
        }

        Text("Permissions", style = MaterialTheme.typography.titleMedium)
        val statuses = remember(resumes, s) { TrackingPermissions.ordered.map { it to TrackingPermissions.granted(context, it) } }
        statuses.forEach { (permission, granted) ->
            Row(Modifier.fillMaxWidth().then(TouchTarget), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(TrackingPermissions.label(permission))
                    Text(
                        if (granted) "Allowed" else "Not allowed",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (granted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                    )
                }
                if (!granted) {
                    TextButton(onClick = { TrackingPermissions.openAppSettings(context) }, modifier = TouchTarget) { Text("Fix") }
                }
            }
        }

        Text("Tracked vehicle", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            s.vehicles.forEach { v ->
                FilterChip(
                    selected = v.id == s.trackedVehicleId,
                    onClick = { vm.setTrackedVehicle(v.id) },
                    label = { Text(v.name) },
                    modifier = TouchTarget,
                )
            }
        }

        if (s.riding != null) {
            Text(if (s.riding.auto) "Tracking a detected ride" else "Tracking a ride", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = { vm.stopRide() }, modifier = TouchTarget.fillMaxWidth()) { Text("Stop") }
        } else {
            Button(onClick = { vm.startRide() }, enabled = s.enabled, modifier = TouchTarget.fillMaxWidth()) { Text("Start ride now") }
            if (!s.enabled) {
                Text("Switch tracking on to start a ride by hand.", style = MaterialTheme.typography.bodySmall)
            }
        }

        OutlinedButton(onClick = onOpenRides, modifier = TouchTarget.fillMaxWidth()) { Text("Rides (last 30 days)") }
    }
}
