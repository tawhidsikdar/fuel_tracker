package app.fueltracker.ui.log

import app.fueltracker.ui.common.launchUi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fueltracker.data.EconomyUnit
import app.fueltracker.data.PrefsData
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import app.fueltracker.ui.common.Format
import app.fueltracker.ui.common.VehicleSwitcher
import app.fueltracker.ui.theme.LocalFuelColors
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DayFormat = DateTimeFormatter.ofPattern("d MMM", Locale.US)
private val MonthFormat = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)

const val LOG_EMPTY_TEXT = "No entries yet. Tap + to add your first fill-up."

/** The Log tab: wires the view model into [LogContent]. */
@Composable
fun LogScreen(
    vm: LogViewModel,
    repository: Repository,
    prefs: Prefs,
    onOpenFillUp: (Long) -> Unit,
    onOpenCost: (Long) -> Unit,
) {
    val filter by vm.filter.collectAsState()
    val rows by vm.rows.collectAsState()
    val categories by vm.costCategories.collectAsState()
    val settings by vm.settings.collectAsState()
    LogContent(
        rows = rows,
        filter = filter,
        categories = categories.map { it.id to it.name },
        settings = settings,
        switcher = { VehicleSwitcher(repository, prefs) },
        onFilter = vm::setFilter,
        onOpenFillUp = onOpenFillUp,
        onOpenCost = onOpenCost,
        onDelete = vm::delete,
        onUndo = vm::undoDelete,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogContent(
    /** Null while loading: nothing is drawn, so the empty state never flashes. */
    rows: List<LogRow>?,
    filter: LogFilter,
    categories: List<Pair<Long, String>>,
    settings: PrefsData,
    switcher: @Composable () -> Unit,
    onFilter: (LogFilter) -> Unit,
    onOpenFillUp: (Long) -> Unit,
    onOpenCost: (Long) -> Unit,
    onDelete: (LogRow) -> Unit,
    onUndo: () -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    fun deleted(row: LogRow) {
        onDelete(row)
        scope.launchUi {
            snackbar.currentSnackbarData?.dismiss()
            val r = snackbar.showSnackbar("Deleted", actionLabel = "Undo", duration = SnackbarDuration.Long)
            if (r == SnackbarResult.ActionPerformed) onUndo()
        }
    }
    Box(Modifier.fillMaxSize().testTag("screen-Log")) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.padding(start = 12.dp, top = 12.dp, bottom = 4.dp)) { switcher() }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.testTag("log-filters"),
            ) {
                item { Chip("All", filter == LogFilter.All) { onFilter(LogFilter.All) } }
                item { Chip("Fuel", filter == LogFilter.Fuel) { onFilter(LogFilter.Fuel) } }
                items(categories, key = { it.first }) { (id, name) ->
                    Chip(name, (filter as? LogFilter.Category)?.id == id) { onFilter(LogFilter.Category(id)) }
                }
            }
            if (rows == null) {
                Box(Modifier.fillMaxSize().testTag("log-loading"))
            } else if (rows.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(LOG_EMPTY_TEXT, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("log-empty"))
                }
            } else {
                LazyColumn(Modifier.fillMaxSize().testTag("log-list")) {
                    items(rows, key = ::rowKey) { row ->
                        when (row) {
                            is LogRow.MonthHeader -> MonthHeaderRow(row, settings.currency)
                            is LogRow.FillUpRow -> SwipeRow(
                                row,
                                onDelete = { deleted(row) },
                            ) { FillUpItem(row, settings) { onOpenFillUp(row.fillUp.id) } }
                            is LogRow.CostRow -> SwipeRow(
                                row,
                                onDelete = { deleted(row) },
                            ) { CostItem(row, settings.currency) { onOpenCost(row.cost.id) } }
                        }
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

private fun rowKey(row: LogRow): Any = when (row) {
    is LogRow.MonthHeader -> "month-${row.yearMonth}"
    is LogRow.FillUpRow -> "fillup-${row.fillUp.id}"
    is LogRow.CostRow -> "cost-${row.cost.id}"
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(label) })
}

@Composable
private fun MonthHeaderRow(h: LogRow.MonthHeader, currency: String) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("log-month-${h.yearMonth}"),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(h.yearMonth.format(MonthFormat), fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Text(Format.money(h.total, currency), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeRow(row: LogRow, onDelete: () -> Unit, content: @Composable () -> Unit) {
    val latestOnDelete by rememberUpdatedState(onDelete)
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) { latestOnDelete(); true } else false
        },
    )
    // An undone row reuses its list key, so make sure it does not come back already swiped away.
    LaunchedEffect(row) { if (state.currentValue != SwipeToDismissBoxValue.Settled) state.snapTo(SwipeToDismissBoxValue.Settled) }
    SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            Box(
                Modifier.fillMaxSize().background(LocalFuelColors.current.warningTint).padding(horizontal = 20.dp),
                contentAlignment = Alignment.CenterEnd,
            ) { Text("Delete", color = LocalFuelColors.current.warningText, fontWeight = FontWeight.Bold) }
        },
    ) { content() }
}

@Composable
private fun ItemFrame(tag: String, onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .clickable(onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) { content() }
}

@Composable
private fun FillUpItem(row: LogRow.FillUpRow, s: PrefsData, onClick: () -> Unit) {
    val f = row.fillUp
    val dist = Format.distanceLabel(s.distanceUnit)
    ItemFrame("log-fillup-${f.id}", onClick) {
        Text(f.time.toLocalDate().format(DayFormat), Modifier.padding(end = 4.dp), fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${Format.volume(f.litres, s.volumeUnit)} ${if (s.volumeUnit == app.fueltracker.data.VolumeUnit.GAL) "gal" else "L"}", fontSize = 15.sp)
                if (!f.isFull) {
                    Text(
                        "partial", fontSize = 11.sp, color = LocalFuelColors.current.warningText,
                        modifier = Modifier.background(LocalFuelColors.current.warningTint, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Text("${Format.distance(f.odometerKm, s.distanceUnit)} $dist", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(Format.money(f.totalCost, s.currency), fontSize = 15.sp, fontWeight = FontWeight.Bold)
            row.kmPerLitre?.let {
                val unit = if (s.units == EconomyUnit.KM_L) "km/L" else "L/100 km"
                Text("${Format.economy(it, s.units)} $unit", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun CostItem(row: LogRow.CostRow, currency: String, onClick: () -> Unit) {
    val c = row.cost
    ItemFrame("log-cost-${c.id}", onClick) {
        Text(c.date.format(DayFormat), Modifier.padding(end = 4.dp), fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Column(Modifier.weight(1f)) {
            Text(c.title?.takeIf { it.isNotBlank() } ?: row.categoryName, fontSize = 15.sp)
            Text(row.categoryName, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(Format.money(c.amount, currency), fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}
