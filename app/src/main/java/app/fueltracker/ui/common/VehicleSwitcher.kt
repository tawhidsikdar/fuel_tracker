package app.fueltracker.ui.common

import app.fueltracker.ui.common.launchUi
import app.fueltracker.data.activeVehicle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import app.fueltracker.core.model.Vehicle
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository

private val Chevron: ImageVector = ImageVector.Builder("Chevron", 24.dp, 24.dp, 24f, 24f).path(
    fill = SolidColor(androidx.compose.ui.graphics.Color.Black),
) {
    moveTo(7f, 10f); lineTo(12f, 15f); lineTo(17f, 10f); close()
}.build()

/** Vehicle name plus a chevron; tapping opens a list of the non-archived vehicles. */
@Composable
fun VehicleSwitcher(repository: Repository, prefs: Prefs, modifier: Modifier = Modifier) {
    val vehicles by repository.vehicles().collectAsState(initial = emptyList())
    val data by prefs.data.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    val active = vehicles.filter { !it.archived }
    val selected: Vehicle? = activeVehicle(vehicles, data?.selectedVehicleId)
    var open by remember { mutableStateOf(false) }

    Row(
        modifier.defaultMinSize(minHeight = 48.dp).clickable { open = true }.padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(selected?.name ?: "No vehicle", style = MaterialTheme.typography.titleMedium)
        Icon(Chevron, contentDescription = "Switch vehicle")
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            active.forEach { v ->
                DropdownMenuItem(
                    text = { Text(v.name) },
                    onClick = {
                        open = false
                        scope.launchUi { prefs.setSelectedVehicleId(v.id) }
                    },
                )
            }
        }
    }
}
