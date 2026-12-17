package app.fueltracker.ui.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fueltracker.data.DistanceUnit
import app.fueltracker.data.EconomyUnit
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import app.fueltracker.ui.common.Format
import app.fueltracker.ui.common.VehicleSwitcher
import app.fueltracker.ui.nav.TabIcons
import app.fueltracker.ui.theme.Accent
import app.fueltracker.ui.theme.Ink
import app.fueltracker.ui.theme.LocalFuelColors
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val KM_PER_MILE = 1.609344
private val GreenDot = Color(0xFF16A34A)
private val SinceFormat = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)

/** The Home tab: wires the view model's state and the vehicle switcher into [HomeContent]. */
@Composable
fun HomeScreen(
    vm: HomeViewModel,
    repository: Repository,
    prefs: Prefs,
    onOpenStats: () -> Unit,
    onOpenReminder: (Long) -> Unit,
    onAddFillUp: () -> Unit,
    onAddCost: () -> Unit,
    onOpenSettings: () -> Unit = {},
) {
    val ui by vm.ui.collectAsState()
    HomeContent(
        ui = ui,
        switcher = { VehicleSwitcher(repository, prefs) },
        onOpenStats = onOpenStats,
        onOpenReminder = onOpenReminder,
        onAddFillUp = onAddFillUp,
        onAddCost = onAddCost,
        onOpenSettings = onOpenSettings,
    )
}

/** Stateless Home layout, the approved "D · Gauge + tiles". */
@Composable
fun HomeContent(
    ui: HomeUi,
    switcher: @Composable () -> Unit,
    onOpenStats: () -> Unit,
    onOpenReminder: (Long) -> Unit,
    onAddFillUp: () -> Unit,
    onAddCost: () -> Unit,
    onOpenSettings: () -> Unit = {},
) {
    val unit = Format.distanceLabel(ui.distanceUnit)
    Box(Modifier.fillMaxSize().testTag("screen-Home")) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f, fill = false)) { switcher() }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(horizontalAlignment = Alignment.End) {
                        Text("Odometer", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            ui.odometerKm?.let { "${Format.distance(it, ui.distanceUnit)} $unit" } ?: Format.DASH,
                            style = MaterialTheme.typography.headlineLarge.copy(fontSize = 17.sp),
                        )
                    }
                    IconButton(onClick = onOpenSettings, modifier = Modifier.padding(start = 4.dp).size(48.dp)) {
                        Icon(TabIcons.Gear, contentDescription = "Settings")
                    }
                }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                if (ui.refuelAlertOn && ui.alertFired && ui.drivenSinceRefuel != null) RefuelBanner(ui, unit)
                Gauge(ui, unit)
                Tiles(ui, onOpenStats, onOpenReminder)
                Spacer(Modifier.height(96.dp)) // clear of the floating button
            }
        }
        FillUpButton(
            onClick = onAddFillUp,
            onLongClick = onAddCost,
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
        )
    }
}

@Composable
private fun RefuelBanner(ui: HomeUi, unit: String) {
    val fuel = LocalFuelColors.current
    Row(
        Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp).fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(fuel.warningTint)
            .border(BorderStroke(2.dp, Accent), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("refuel-banner"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "${Format.distance(ui.drivenSinceRefuel ?: 0.0, ui.distanceUnit)} $unit since you refuelled. Time to fill up?",
            fontSize = 14.sp,
            lineHeight = 19.sp,
        )
    }
}

@Composable
private fun Gauge(ui: HomeUi, unit: String) {
    val driven = ui.drivenSinceRefuel
    // With the alert off the ring shows fuel used instead; with no fuel estimate it is just the track.
    val progress = when {
        !ui.refuelAlertOn -> ui.fuelFraction?.let { (1.0 - it).toFloat() } ?: 0f
        driven == null || ui.alertKm <= 0.0 -> 0f
        else -> (driven / ui.alertKm).toFloat()
    }
    val toAlert = when {
        !ui.refuelAlertOn -> null
        driven == null -> "Log a fill-up to begin"
        ui.alertFired -> "Refuel alert sent"
        else -> "${Format.distance(maxOf(0.0, ui.alertKm - driven), ui.distanceUnit)} $unit to refuel alert"
    }
    Column(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        RingGauge(progress, "Distance driven since refuelling") {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 28.dp)) {
                Text(
                    driven?.let { Format.distance(it, ui.distanceUnit) } ?: Format.DASH,
                    style = MaterialTheme.typography.displayLarge.copy(fontSize = 46.sp, lineHeight = 46.sp),
                )
                Text("$unit since refuelled", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                if (toAlert != null) {
                    Text(toAlert, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
        StatusLine(ui, unit)
    }
}

@Composable
private fun StatusLine(ui: HomeUi, unit: String) {
    val (dot, text) = when (ui.trackingStatus) {
        TrackingStatus.ON -> GreenDot to buildString {
            append("GPS tracking on")
            ui.rangeKm?.let { append(" · about ${Format.distance(it, ui.distanceUnit)} $unit of fuel left") }
        }
        TrackingStatus.NO_PERMISSION -> LocalFuelColors.current.warningText to "Estimated · tracking needs permission"
        TrackingStatus.ESTIMATE_OFF -> MaterialTheme.colorScheme.onSurfaceVariant to "Estimated · tracking off"
    }
    Row(Modifier.padding(top = 4.dp).testTag("status-line"), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
        Text(text, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp))
    }
}

@Composable
private fun Tiles(ui: HomeUi, onOpenStats: () -> Unit, onOpenReminder: (Long) -> Unit) {
    val dash = Format.DASH
    val hasData = ui.since != null
    val perUnit = if (ui.distanceUnit == DistanceUnit.MI) "mi" else "km"
    val economyUnit = if (ui.economyUnit == EconomyUnit.KM_L) "km/L" else "L/100 km"
    val mileage = TileText(ui.mileage?.let { Format.economy(it, ui.economyUnit) } ?: dash, if (ui.mileage != null) economyUnit else "", "Average, full tank to full tank", false)
    val costPerDistance = ui.costPerKm?.let { if (ui.distanceUnit == DistanceUnit.MI) it * KM_PER_MILE else it }
    val cost = TileText(Format.orDash(costPerDistance), if (costPerDistance != null) "per $perUnit" else "", "All costs ÷ all $perUnit ridden", false)
    val month = TileText(
        if (hasData) Format.money(ui.spentMonth.total, ui.currency) else dash, "",
        "Fuel ${if (hasData) Format.money(ui.spentMonth.fuel, ui.currency) else dash} · other ${if (hasData) Format.money(ui.spentMonth.other, ui.currency) else dash}",
        false,
    )
    val overall = TileText(
        if (hasData) Format.money(ui.spentOverall, ui.currency) else dash, "",
        "Since ${ui.since?.format(SinceFormat) ?: dash}", false,
    )
    val oil = reminderTileText(ui.oil, ui.oilIntervalText, ui.distanceUnit)
    val service = reminderTileText(ui.service, null, ui.distanceUnit)

    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TileRow {
            Tile("Mileage", mileage, onOpenStats, Modifier.weight(1f).fillMaxHeight())
            Tile("Cost per $perUnit", cost, onOpenStats, Modifier.weight(1f).fillMaxHeight())
        }
        TileRow {
            Tile("Spent this month", month, onOpenStats, Modifier.weight(1f).fillMaxHeight())
            Tile("Spent overall", overall, onOpenStats, Modifier.weight(1f).fillMaxHeight())
        }
        TileRow {
            Tile("Oil change", oil, { ui.oilId?.let(onOpenReminder) }, Modifier.weight(1f).fillMaxHeight())
            Tile("Next service", service, { ui.serviceId?.let(onOpenReminder) }, Modifier.weight(1f).fillMaxHeight())
        }
    }
}

@Composable
private fun TileRow(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp), content = content)

/** The orange "+ Fill-up" button: a tap logs a fill-up, a long press logs a cost. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FillUpButton(onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .testTag("fab-fillup")
            .shadow(6.dp, RoundedCornerShape(26.dp))
            .clip(RoundedCornerShape(26.dp))
            .background(Accent)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = "Add cost",
                role = Role.Button,
            )
            .heightIn(min = 52.dp)
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text("+ Fill-up", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}
