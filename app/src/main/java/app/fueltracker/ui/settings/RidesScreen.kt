package app.fueltracker.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.fueltracker.core.model.Ride
import app.fueltracker.data.DistanceUnit
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DateFormat = DateTimeFormatter.ofPattern("EEE d MMM", Locale.US)
private val TimeFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

/** The last 30 days of rides; the switch says whether a ride counts (on) or was "Not on bike" (off). */
@Composable
fun RidesScreen(vm: RidesViewModel, distanceUnit: DistanceUnit, zone: ZoneId = ZoneId.systemDefault()) {
    val rides by vm.rides.collectAsState()
    Box(Modifier.fillMaxSize().testTag("screen-Rides")) {
        val list = rides ?: return@Box
        if (list.isEmpty()) {
            Text("No rides in the last 30 days.", Modifier.align(Alignment.Center), color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Box
        }
        LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
            item { Text("Rides (last 30 days)", Modifier.padding(16.dp), style = MaterialTheme.typography.headlineMedium) }
            items(list, key = { it.id }) { ride ->
                RideRow(ride, distanceUnit, zone) { vm.setCounted(ride.id, it) }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun RideRow(ride: Ride, unit: DistanceUnit, zone: ZoneId, onCounted: (Boolean) -> Unit) {
    val start = ride.start.atZone(zone)
    val end = ride.end.atZone(zone)
    val distance = if (unit == DistanceUnit.MI) ride.km / 1.609344 else ride.km
    val label = if (unit == DistanceUnit.MI) "mi" else "km"
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp)
            .toggleable(value = ride.counted, role = Role.Switch, onValueChange = onCounted)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("ride-${ride.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("${DateFormat.format(start)}, ${TimeFormat.format(start)}–${TimeFormat.format(end)}")
            Text(
                String.format(Locale.US, "%.1f %s · %s · %s", distance, label, if (ride.auto) "auto" else "manual",
                    if (ride.counted) "counted" else "not on bike"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = ride.counted, onCheckedChange = null)
    }
}
