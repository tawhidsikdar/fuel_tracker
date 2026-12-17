package app.fueltracker.ui.log

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.fueltracker.FuelTrackerApp
import app.fueltracker.core.calc.Mileage
import app.fueltracker.core.model.Cost
import app.fueltracker.core.model.CostCategory
import app.fueltracker.core.model.FillUp
import app.fueltracker.core.model.Vehicle
import app.fueltracker.data.PrefsData
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

sealed class LogFilter {
    object All : LogFilter()
    object Fuel : LogFilter()
    data class Category(val id: Long) : LogFilter()
}

sealed class LogRow {
    data class MonthHeader(val yearMonth: YearMonth, val total: Double) : LogRow()

    /** [kmPerLitre] is set only when this fill-up closes a valid full-to-full interval. */
    data class FillUpRow(val fillUp: FillUp, val kmPerLitre: Double?) : LogRow()
    data class CostRow(val cost: Cost, val categoryName: String) : LogRow()
}

class LogViewModel(private val repo: Repository, private val prefs: Prefs) : ViewModel() {

    private val vehicle: Flow<Vehicle?> = combine(prefs.data, repo.vehicles()) { p, vehicles ->
        val active = vehicles.filter { !it.archived }
        active.firstOrNull { it.id == p.selectedVehicleId } ?: active.firstOrNull()
    }.distinctUntilChanged()

    private data class Records(val fillUps: List<FillUp>, val costs: List<Cost>, val categories: List<CostCategory>)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val records: Flow<Records> = vehicle.flatMapLatest { v ->
        if (v == null) flowOf(Records(emptyList(), emptyList(), emptyList()))
        else combine(repo.fillUps(v.id), repo.costs(v.id), repo.categories()) { f, c, cat -> Records(f, c, cat) }
    }

    val settings: StateFlow<PrefsData> = prefs.data.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PrefsData())

    /** Categories that have at least one cost for this vehicle: one filter chip each. */
    val costCategories: StateFlow<List<CostCategory>> = records.map { r ->
        val used = r.costs.map { it.categoryId }.toSet()
        r.categories.filter { it.id in used }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val requested = MutableStateFlow<LogFilter>(LogFilter.All)

    private class View(val filter: LogFilter, val rows: List<LogRow>)

    /** One computation yields the effective filter and its rows together, so they can never disagree. */
    private val view: Flow<View> = combine(requested, records) { f, r ->
        // A category with no costs left cannot be selected: show All instead.
        val effective = if (f is LogFilter.Category && r.costs.none { it.categoryId == f.id }) LogFilter.All else f
        View(effective, build(r, effective))
    }

    /** The filter in effect. It follows the user's choice again if the category's costs come back (undo). */
    val filter: StateFlow<LogFilter> =
        view.map { it.filter }.distinctUntilChanged().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LogFilter.All)

    fun setFilter(f: LogFilter) { requested.value = f }

    /** Rows under [filter], newest first with month headers. Null until the first load. */
    val rows: StateFlow<List<LogRow>?> =
        view.map<View, List<LogRow>?> { it.rows }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private class Entry(val date: LocalDate, val time: LocalTime, val id: Long, val kindOrder: Int, val row: LogRow, val money: Double)

    private fun build(r: Records, filter: LogFilter): List<LogRow> {
        // km/L always comes from the whole history, so a filter never changes a tank's figure.
        val economy = Mileage.intervals(r.fillUps).associate { it.closingFillUpId to it.kmPerLitre }
        val names = r.categories.associate { it.id to it.name }
        val entries = ArrayList<Entry>()
        if (filter is LogFilter.All || filter is LogFilter.Fuel) {
            r.fillUps.forEach { f ->
                entries += Entry(f.time.toLocalDate(), f.time.toLocalTime(), f.id, 1, LogRow.FillUpRow(f, economy[f.id]), f.totalCost)
            }
        }
        if (filter is LogFilter.All || filter is LogFilter.Category) {
            r.costs.filter { filter !is LogFilter.Category || it.categoryId == filter.id }.forEach { c ->
                // A cost has no time of day, so it sorts before the fill-ups of its date.
                entries += Entry(c.date, LocalTime.MIN, c.id, 0, LogRow.CostRow(c, names[c.categoryId].orEmpty()), c.amount)
            }
        }
        val sorted = entries.sortedWith(
            compareByDescending<Entry> { it.date }.thenByDescending { it.time }.thenByDescending { it.id }.thenByDescending { it.kindOrder },
        )
        val out = ArrayList<LogRow>()
        sorted.groupBy { YearMonth.from(it.date) }.forEach { (month, group) ->
            out += LogRow.MonthHeader(month, group.sumOf { it.money })
            group.forEach { out += it.row }
        }
        return out
    }

    private val pending = MutableStateFlow<LogRow?>(null)
    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo
    private val writes = Mutex()

    /** Deletes the row's record and keeps a copy for [undoDelete]; a later delete replaces the copy. */
    fun delete(row: LogRow) {
        when (row) {
            is LogRow.FillUpRow -> viewModelScope.launch { writes.withLock { repo.deleteFillUp(row.fillUp.id) } }
            is LogRow.CostRow -> viewModelScope.launch { writes.withLock { repo.deleteCost(row.cost.id) } }
            is LogRow.MonthHeader -> return
        }
        pending.value = row
        _canUndo.value = true
    }

    /** Puts the last deleted record back with its original id and fields. */
    fun undoDelete() {
        val row = pending.value ?: return
        pending.value = null
        _canUndo.value = false
        viewModelScope.launch {
            writes.withLock {
            when (row) {
                is LogRow.FillUpRow -> repo.restoreFillUp(row.fillUp)
                is LogRow.CostRow -> repo.restoreCost(row.cost)
                is LogRow.MonthHeader -> Unit
            }
            }
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val c = (this[APPLICATION_KEY] as FuelTrackerApp).container
                LogViewModel(c.repository, c.prefs)
            }
        }
    }
}
