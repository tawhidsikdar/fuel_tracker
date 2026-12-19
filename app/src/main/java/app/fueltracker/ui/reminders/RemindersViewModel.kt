package app.fueltracker.ui.reminders

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.fueltracker.FuelTrackerApp
import app.fueltracker.core.calc.DueState
import app.fueltracker.core.calc.Lead
import app.fueltracker.core.calc.ReminderState
import app.fueltracker.core.calc.ReminderStatus
import app.fueltracker.core.model.Cost
import app.fueltracker.core.model.FillUp
import app.fueltracker.core.model.Reminder
import app.fueltracker.core.model.Ride
import app.fueltracker.core.model.TrackingPeriod
import app.fueltracker.data.DistanceUnit
import app.fueltracker.data.Odometer
import app.fueltracker.data.activeVehicle
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import app.fueltracker.ui.common.Format
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private val SnoozeFormat = DateTimeFormatter.ofPattern("d MMM", Locale.US)

data class ReminderRow(
    val reminder: Reminder,
    val state: ReminderState,
    /** Share of the leading dimension already used, 0..1; null when the reminder has no last-done data. */
    val used: Double?,
    val text: String,
    val warn: Boolean,
)

data class RemindersUi(val rows: List<ReminderRow>, val distanceUnit: DistanceUnit = DistanceUnit.KM)

class RemindersViewModel(
    private val repo: Repository,
    private val prefs: Prefs,
    private val clock: Clock,
) : ViewModel() {

    /** The vehicle shown, and whether it is the tracked one (only then do tracking periods apply). */
    private val vehicle = combine(prefs.data, repo.vehicles()) { p, vehicles ->
        activeVehicle(vehicles, p.selectedVehicleId)?.let { it to Odometer.isTracked(it.id, vehicles, p) }
    }
        .distinctUntilChanged()

    private class Records(
        val fillUps: List<FillUp>, val costs: List<Cost>, val reminders: List<Reminder>,
        val rides: List<Ride>, val periods: List<TrackingPeriod>,
    )

    /** Null until the first load, so the empty state never flashes. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val ui: StateFlow<RemindersUi?> = vehicle
        .flatMapLatest { shown ->
            val (v, tracked) = shown ?: return@flatMapLatest prefs.data.map { RemindersUi(emptyList(), it.distanceUnit) }
            combine(
                repo.fillUps(v.id), repo.costs(v.id), repo.reminders(v.id), repo.rides(v.id), Odometer.periodsFlow(repo, tracked),
            ) { f, c, rem, rides, periods -> Records(f, c, rem, rides, periods) }
                .combine(prefs.data) { r, p -> build(r, p.distanceUnit) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Recomputed from the stored records on every emission. */
    private fun build(r: Records, unit: DistanceUnit): RemindersUi {
        val estimate = Odometer.estimate(r.fillUps, r.costs, r.rides, r.periods, clock)
        val today = LocalDate.now(clock)
        val rows = r.reminders.map {
            val s = ReminderStatus.of(it, estimate?.km, today, estimate?.avgDailyKm)
            val snoozed = it.snoozedUntil?.takeIf { until -> today < until }
            if (snoozed != null) ReminderRow(it, s, null, "Snoozed until ${snoozed.format(SnoozeFormat)}", false)
            else ReminderRow(it, s, used(it, s), text(s, unit), s.state != DueState.OK)
        }
        return RemindersUi(rows, unit)
    }

    private fun used(r: Reminder, s: ReminderState): Double? {
        val kmLeft = s.kmLeft
        val daysLeft = s.daysLeft
        val intervalKm = r.intervalKm
        val raw = when (s.lead) {
            Lead.KM -> if (kmLeft != null && intervalKm != null && intervalKm > 0) 1 - kmLeft / intervalKm else null
            Lead.DAYS -> {
                val last = r.lastDoneDate
                val months = r.intervalMonths
                val total = if (last != null && months != null) ChronoUnit.DAYS.between(last, last.plusMonths(months.toLong())) else 0L
                if (daysLeft != null && total > 0) 1 - daysLeft.toDouble() / total else null
            }
        }
        return raw?.coerceIn(0.0, 1.0)
    }

    private fun text(s: ReminderState, unit: DistanceUnit): String = when {
        s.state == DueState.DUE -> "Due now"
        s.state == DueState.SOON -> "Due soon"
        s.kmLeft == null && s.daysLeft == null -> "Not set up"
        else -> {
            val parts = listOfNotNull(
                s.kmLeft?.let { "${Format.distance(it, unit)} ${Format.distanceLabel(unit)}" },
                s.daysLeft?.let { "$it ${if (it == 1L) "day" else "days"}" },
            )
            "${parts.joinToString(" / ")} left"
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val c = (this[APPLICATION_KEY] as FuelTrackerApp).container
                RemindersViewModel(c.repository, c.prefs, c.clock)
            }
        }
    }
}
