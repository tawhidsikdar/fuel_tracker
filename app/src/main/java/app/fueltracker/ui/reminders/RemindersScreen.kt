package app.fueltracker.ui.reminders

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import app.fueltracker.ui.common.VehicleSwitcher
import app.fueltracker.ui.theme.LocalFuelColors

/** The Reminders tab. */
@Composable
fun RemindersScreen(
    vm: RemindersViewModel,
    repository: Repository,
    prefs: Prefs,
    onOpen: (Long) -> Unit,
    onAdd: () -> Unit,
) {
    val ui by vm.ui.collectAsState()
    Box(Modifier.fillMaxSize().testTag("screen-Reminders")) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.padding(start = 12.dp, top = 12.dp, bottom = 4.dp)) { VehicleSwitcher(repository, prefs) }
            val rows = ui?.rows
            if (rows != null) {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize().testTag("reminders-list"),
                ) {
                    items(rows, key = { it.reminder.id }) { row -> ReminderItem(row) { onOpen(row.reminder.id) } }
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = onAdd,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
        ) { Text("Add reminder") }
    }
}

@Composable
private fun ReminderItem(row: ReminderRow, onClick: () -> Unit) {
    val fuel = LocalFuelColors.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (row.warn) fuel.warningTint else MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("reminder-row-${row.reminder.id}").clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(row.reminder.name, style = MaterialTheme.typography.titleMedium)
            Text(
                row.text,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (row.warn) FontWeight.Bold else FontWeight.Normal,
                color = if (row.warn) fuel.warningText else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("reminder-status-${row.reminder.id}"),
            )
            row.used?.let {
                LinearProgressIndicator(
                    progress = { it.toFloat() },
                    color = if (row.warn) fuel.warningText else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth().testTag("reminder-progress-${row.reminder.id}"),
                )
            }
        }
    }
}
