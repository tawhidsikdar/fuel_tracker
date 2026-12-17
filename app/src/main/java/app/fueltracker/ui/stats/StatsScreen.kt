package app.fueltracker.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fueltracker.data.Prefs
import app.fueltracker.data.PrefsData
import app.fueltracker.data.Repository
import app.fueltracker.ui.common.Format
import app.fueltracker.ui.common.VehicleSwitcher
import app.fueltracker.ui.theme.Accent
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val BarIdle = Color(0xFFD9D6CF)
private val MonthShort = DateTimeFormatter.ofPattern("MMM", Locale.US)
private val MonthYearShort = DateTimeFormatter.ofPattern("MMM yy", Locale.US)
private val MonthLong = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)
private val MinSlot = 44.dp
private val ChartHeight = 140.dp

/** The Stats tab: wires the view model into [StatsContent]. */
@Composable
fun StatsScreen(vm: StatsViewModel, repository: Repository, prefs: Prefs) {
    val ui by vm.ui.collectAsState()
    val metric by vm.metric.collectAsState()
    val range by vm.range.collectAsState()
    val settings by vm.settings.collectAsState()
    StatsContent(
        ui = ui, metric = metric, range = range, settings = settings,
        switcher = { VehicleSwitcher(repository, prefs) },
        onMetric = vm::setMetric, onRange = vm::setRange, onSelect = vm::selectMonth,
    )
}

private fun metricLabel(m: StatsMetric) = when (m) {
    StatsMetric.SPENDING -> "Spending"
    StatsMetric.MILEAGE -> "Mileage"
    StatsMetric.DISTANCE -> "Distance"
}

private fun rangeLabel(r: StatsRange) = when (r) {
    StatsRange.M6 -> "6 months"
    StatsRange.M12 -> "12 months"
    StatsRange.ALL -> "All"
}

private fun valueText(metric: StatsMetric, v: Double?, s: PrefsData): String = when {
    v == null -> Format.DASH
    metric == StatsMetric.SPENDING -> Format.money(v, s.currency)
    metric == StatsMetric.MILEAGE -> Format.economy(v, s.units)
    else -> "${Format.distance(v, s.distanceUnit)} ${Format.distanceLabel(s.distanceUnit)}"
}

@Composable
fun StatsContent(
    /** Null while loading: nothing is drawn. */
    ui: StatsUi?,
    metric: StatsMetric,
    range: StatsRange,
    settings: PrefsData,
    switcher: @Composable () -> Unit,
    onMetric: (StatsMetric) -> Unit,
    onRange: (StatsRange) -> Unit,
    onSelect: (YearMonth) -> Unit,
) {
    Column(Modifier.fillMaxSize().testTag("screen-Stats").verticalScroll(rememberScrollState())) {
        Box(Modifier.padding(start = 12.dp, top = 12.dp, bottom = 4.dp)) { switcher() }
        Segmented(StatsMetric.entries, metric, ::metricLabel, onMetric, "stats-metric")
        Segmented(StatsRange.entries, range, ::rangeLabel, onRange, "stats-range")
        if (ui == null) {
            Box(Modifier.fillMaxSize().testTag("stats-loading"))
            return@Column
        }
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(MonthLong.format(ui.selected), color = muted, fontSize = 13.sp)
            Text(
                valueText(metric, ui.headline, settings),
                fontSize = 34.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.testTag("stats-headline"),
            )
            val change = ui.changePct
            Text(
                if (change == null) Format.DASH else "${if (change > 0) "+" else ""}$change% vs ${MonthShort.format(ui.selected.minusMonths(1))}",
                color = muted, fontSize = 13.sp,
                modifier = Modifier.testTag("stats-change"),
            )
        }
        Chart(ui, metric, range, settings, onSelect)
        Section("Breakdown")
        if (ui.breakdown.isEmpty()) {
            Text(Format.DASH, color = muted, modifier = Modifier.padding(horizontal = 16.dp).testTag("stats-breakdown-empty"))
        }
        ui.breakdown.forEachIndexed { i, row ->
            BreakdownLine(row, metric, settings, Modifier.testTag("stats-breakdown-$i"))
        }
        Section("Totals")
        val t = ui.totals
        TotalLine("Fuel", Format.money(t.fuelMoney, settings.currency))
        TotalLine("Other costs", Format.money(t.otherCosts, settings.currency))
        TotalLine("Fuel volume", "${Format.volume(t.litres, settings.volumeUnit)} ${if (settings.volumeUnit == app.fueltracker.data.VolumeUnit.GAL) "gal" else "L"}")
        TotalLine("Distance", valueText(StatsMetric.DISTANCE, t.km.takeIf { it > 0.0 }, settings))
        TotalLine("Average price per litre", t.avgPricePerLitre?.let { Format.money(it, settings.currency) } ?: Format.DASH)
        Box(Modifier.height(24.dp))
    }
}

@Composable
private fun <T> Segmented(items: List<T>, current: T, label: (T) -> String, onPick: (T) -> Unit, tag: String) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp).testTag(tag),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items.forEach { item ->
            FilterChip(
                selected = item == current,
                onClick = { onPick(item) },
                label = { Text(label(item)) },
                modifier = Modifier.heightIn(min = 44.dp).testTag("$tag-${label(item)}"),
            )
        }
    }
}

@Composable
private fun Chart(ui: StatsUi, metric: StatsMetric, range: StatsRange, settings: PrefsData, onSelect: (YearMonth) -> Unit) {
    val max = ui.bars.mapNotNull { it.value }.maxOrNull()?.takeIf { it > 0.0 } ?: 1.0
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        val slot: Dp = maxOf(MinSlot, maxWidth / ui.bars.size)
        // Twelve or more months do not fit at 44 dp each: the chart scrolls sideways.
        val scroll = rememberScrollState()
        // Show the latest months first: jump to the end whenever the range or metric changes.
        LaunchedEffect(ui.bars.size, metric) { scroll.scrollTo(scroll.maxValue) }
        Row(Modifier.horizontalScroll(scroll).testTag("stats-chart")) {
            ui.bars.forEach { bar ->
                val isSelected = bar.yearMonth == ui.selected
                val desc = "${MonthLong.format(bar.yearMonth)}, ${if (bar.value == null) "no data" else valueText(metric, bar.value, settings)}"
                Column(
                    Modifier
                        .width(slot)
                        .height(ChartHeight + 32.dp)
                        .testTag("bar-${bar.yearMonth}")
                        .semantics { contentDescription = desc; selected = isSelected }
                        .clickable { onSelect(bar.yearMonth) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.height(ChartHeight).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                        val v = bar.value
                        if (v != null) {
                            val frac = (v / max).toFloat().coerceIn(0.02f, 1f)
                            Box(
                                Modifier.width(slot * 0.6f).fillMaxHeight(frac)
                                    .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                    .background(if (isSelected) Accent else BarIdle),
                            )
                        }
                    }
                    Text(
                        // Over many months the same month name repeats, so All shows the year too.
                        (if (range == StatsRange.ALL) MonthYearShort else MonthShort).format(bar.yearMonth), fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp))
}

@Composable
private fun BreakdownLine(row: BreakdownRow, metric: StatsMetric, settings: PrefsData, modifier: Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(row.label, fontSize = 14.sp)
            Text(valueText(metric, row.value, settings), fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(BarIdle.copy(alpha = 0.5f))) {
            Box(Modifier.fillMaxWidth(row.fraction.toFloat().coerceIn(0f, 1f)).fillMaxHeight().background(Accent))
        }
    }
}

@Composable
private fun TotalLine(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
        Text(value, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}
