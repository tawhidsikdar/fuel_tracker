package app.fueltracker.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.fueltracker.FuelTrackerApp
import app.fueltracker.core.calc.Mileage
import app.fueltracker.core.calc.OdometerEstimator
import app.fueltracker.core.calc.Spending
import app.fueltracker.core.model.Cost
import app.fueltracker.core.model.CostCategory
import app.fueltracker.core.model.FillUp
import app.fueltracker.core.model.Vehicle
import app.fueltracker.data.Prefs
import app.fueltracker.data.PrefsData
import app.fueltracker.data.Repository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import java.time.Clock
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

enum class StatsMetric { SPENDING, MILEAGE, DISTANCE }
enum class StatsRange { M6, M12, ALL }

data class Bar(val yearMonth: YearMonth, val value: Double?)
data class BreakdownRow(val label: String, val value: Double, val fraction: Double)
data class StatsTotals(
    val fuelMoney: Double,
    val otherCosts: Double,
    val litres: Double,
    val km: Double,
    val avgPricePerLitre: Double?,
)

data class StatsUi(
    val bars: List<Bar>,
    val selected: YearMonth,
    val headline: Double?,
    val changePct: Int?,
    val breakdown: List<BreakdownRow>,
    val totals: StatsTotals,
)

private val DayFormat = DateTimeFormatter.ofPattern("d MMM", Locale.US)

class StatsViewModel(private val repo: Repository, private val prefs: Prefs, private val clock: Clock) : ViewModel() {

    private val _metric = MutableStateFlow(StatsMetric.SPENDING)
    val metric: StateFlow<StatsMetric> = _metric
    private val _range = MutableStateFlow(StatsRange.M6)
    val range: StateFlow<StatsRange> = _range

    /** The month the user tapped; null means the latest one. */
    private val requested = MutableStateFlow<YearMonth?>(null)

    fun setMetric(m: StatsMetric) { _metric.value = m }

    /** A selected month that the new range does not show is dropped, so it does not return later. */
    fun setRange(r: StatsRange) {
        _range.value = r
        val sel = requested.value
        val fixed = when (r) {
            StatsRange.M6 -> 6
            StatsRange.M12 -> 12
            StatsRange.ALL -> null
        }
        if (sel != null && fixed != null && sel.isBefore(YearMonth.now(clock).minusMonths(fixed - 1L))) requested.value = null
    }

    fun selectMonth(m: YearMonth) { requested.value = m }

    val settings: StateFlow<PrefsData> = prefs.data.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PrefsData())

    private class Records(val vehicle: Vehicle?, val fillUps: List<FillUp>, val costs: List<Cost>, val categories: List<CostCategory>)

    private val vehicle: Flow<Vehicle?> = combine(prefs.data, repo.vehicles()) { p, vehicles ->
        val active = vehicles.filter { !it.archived }
        active.firstOrNull { it.id == p.selectedVehicleId } ?: active.firstOrNull()
    }.distinctUntilChanged()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val records: Flow<Records> = vehicle.flatMapLatest { v ->
        if (v == null) flowOf(Records(null, emptyList(), emptyList(), emptyList()))
        else combine(repo.fillUps(v.id), repo.costs(v.id), repo.categories()) { f, c, cat -> Records(v, f, c, cat) }
    }

    /** Null until the first load. */
    val ui: StateFlow<StatsUi?> = combine(records, _metric, _range, requested) { r, metric, range, picked ->
        build(r, metric, range, picked)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun monthsOf(r: Records, range: StatsRange): List<YearMonth> {
        val current = YearMonth.now(clock)
        val first = when (range) {
            StatsRange.M6 -> current.minusMonths(5)
            StatsRange.M12 -> current.minusMonths(11)
            StatsRange.ALL -> Spending.firstLogDate(r.fillUps, r.costs)?.let { YearMonth.from(it) }?.takeIf { it < current } ?: current
        }
        return generateSequence(first) { it.plusMonths(1) }.takeWhile { it <= current }.toList()
    }

    private fun spending(r: Records, m: YearMonth) =
        Spending.between(r.fillUps, r.costs, m.atDay(1), m.atEndOfMonth())

    /** Σ distance / Σ litres of the valid intervals that close in [m]. */
    private fun mileage(r: Records, m: YearMonth): Double? {
        val closing = r.fillUps.associate { it.id to YearMonth.from(it.time) }
        val valid = Mileage.intervals(r.fillUps).filter { it.valid && closing[it.closingFillUpId] == m }
        val litres = valid.sumOf { it.litres }
        return if (valid.isEmpty() || litres <= 0.0) null else valid.sumOf { it.distanceKm } / litres
    }

    private fun distances(r: Records, months: List<YearMonth>): Map<YearMonth, Double?> {
        val readings = OdometerEstimator.readings(r.fillUps, r.costs, clock.zone)
            .map { YearMonth.from(it.time.atZone(clock.zone)) to it }
        return months.associateWith { m ->
            val last = readings.filter { it.first == m }.maxByOrNull { it.second.time }?.second ?: return@associateWith null
            val before = readings.filter { it.first < m }.maxByOrNull { it.second.time }?.second?.km ?: r.vehicle?.startOdometerKm
            before?.let { last.km - it }
        }
    }

    private fun build(r: Records, metric: StatsMetric, range: StatsRange, picked: YearMonth?): StatsUi {
        val months = monthsOf(r, range)
        // The distance of the first visible month needs the readings before it, so it is computed from the whole history.
        val km = distances(r, months)
        val values: Map<YearMonth, Double?> = months.associateWith { m -> valueOf(r, metric, m, km[m]) }
        val selected = picked?.takeIf { it in months } ?: months.last()
        // The previous month may lie outside the visible window, so it is computed on its own.
        val before = selected.minusMonths(1)
        val prev = if (before in months) values[before] else valueOf(r, metric, before, distances(r, listOf(before))[before])
        val sel = values[selected]
        val change = if (sel == null || prev == null || prev == 0.0) null else ((sel - prev) / prev * 100.0).roundToInt()

        val spend = months.map { spending(r, it) }
        val fuel = spend.sumOf { it.fuel }
        val litres = r.fillUps.filter { YearMonth.from(it.time) in months }.sumOf { it.litres }
        val totals = StatsTotals(
            fuelMoney = fuel,
            otherCosts = spend.sumOf { it.other },
            litres = litres,
            km = km.values.filterNotNull().sum(),
            avgPricePerLitre = if (litres > 0.0) fuel / litres else null,
        )
        return StatsUi(
            bars = months.map { Bar(it, values[it]) },
            selected = selected,
            headline = sel,
            changePct = change,
            breakdown = breakdown(r, metric, selected, km[selected]),
            totals = totals,
        )
    }

    private fun valueOf(r: Records, metric: StatsMetric, m: YearMonth, km: Double?): Double? = when (metric) {
        StatsMetric.SPENDING -> spending(r, m).takeIf { hasSpending(r, m) }?.total
        StatsMetric.MILEAGE -> mileage(r, m)
        StatsMetric.DISTANCE -> km
    }

    /** A month with only zero-value entries still counts as having data. */
    private fun hasSpending(r: Records, m: YearMonth) =
        r.fillUps.any { YearMonth.from(it.time) == m } || r.costs.any { YearMonth.from(it.date) == m }

    /** Never NaN or infinite: 0 when the denominator is not positive. */
    private fun ratio(v: Double, denominator: Double): Double =
        if (denominator > 0.0) (v / denominator).takeIf { it.isFinite() } ?: 0.0 else 0.0

    private fun breakdown(r: Records, metric: StatsMetric, m: YearMonth, km: Double?): List<BreakdownRow> = when (metric) {
        StatsMetric.SPENDING -> {
            val names = r.categories.associate { it.id to it.name }
            val rows = buildList {
                add("Fuel" to spending(r, m).fuel)
                r.costs.filter { YearMonth.from(it.date) == m }.groupBy { it.categoryId }.forEach { (id, list) ->
                    add((names[id] ?: "Other") to list.sumOf { it.amount })
                }
            }.filter { it.second > 0.0 }.sortedByDescending { it.second }
            val total = rows.sumOf { it.second }
            rows.map { BreakdownRow(it.first, it.second, ratio(it.second, total)) }
        }
        StatsMetric.MILEAGE -> {
            val byId = r.fillUps.associateBy { it.id }
            val rows = Mileage.intervals(r.fillUps)
                .mapNotNull { i -> byId[i.closingFillUpId]?.let { f -> i.kmPerLitre?.let { f to it } } }
                .filter { YearMonth.from(it.first.time) == m }
                .sortedBy { it.first.time }
            val max = rows.maxOfOrNull { it.second } ?: 1.0
            rows.map { BreakdownRow(DayFormat.format(it.first.time), it.second, ratio(it.second, max)) }
        }
        StatsMetric.DISTANCE -> if (km == null) emptyList() else listOf(BreakdownRow("km driven", km, 1.0))
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val c = (this[APPLICATION_KEY] as FuelTrackerApp).container
                StatsViewModel(c.repository, c.prefs, Clock.systemDefaultZone())
            }
        }
    }
}
