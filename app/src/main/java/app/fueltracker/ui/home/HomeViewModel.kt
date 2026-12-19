package app.fueltracker.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.fueltracker.FuelTrackerApp
import app.fueltracker.core.calc.FuelLevel
import app.fueltracker.core.calc.Mileage
import app.fueltracker.core.calc.OdometerEstimator
import app.fueltracker.core.calc.ReminderStatus
import app.fueltracker.core.calc.Spending
import app.fueltracker.core.model.Cost
import app.fueltracker.core.model.FillUp
import app.fueltracker.core.model.Reminder
import app.fueltracker.core.model.ReminderKind
import app.fueltracker.core.model.Ride
import app.fueltracker.core.model.TrackingPeriod
import app.fueltracker.core.model.Vehicle
import app.fueltracker.data.Odometer
import app.fueltracker.data.activeVehicle
import app.fueltracker.data.trackedVehicle
import app.fueltracker.data.PrefsData
import app.fueltracker.ui.common.Format
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import app.fueltracker.core.calc.ReminderState
import app.fueltracker.core.calc.SpendBreakdown
import app.fueltracker.data.DistanceUnit
import app.fueltracker.data.EconomyUnit
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import kotlinx.coroutines.flow.StateFlow
import java.time.Clock
import java.time.LocalDate

enum class TrackingStatus { ON, ESTIMATE_OFF, NO_PERMISSION }

data class HomeUi(
    val vehicleName: String = "",
    val odometerKm: Double? = null,
    val drivenSinceRefuel: Double? = null,
    val alertKm: Double = 500.0,
    val alertFired: Boolean = false,
    val refuelAlertOn: Boolean = true,
    /** Estimated fuel left as a fraction of the tank, or null when unknown. */
    val fuelFraction: Double? = null,
    val trackingStatus: TrackingStatus = TrackingStatus.ESTIMATE_OFF,
    val rangeKm: Double? = null,
    val mileage: Double? = null,
    val costPerKm: Double? = null,
    val spentMonth: SpendBreakdown = SpendBreakdown(0.0, 0.0),
    val spentOverall: Double = 0.0,
    val since: LocalDate? = null,
    val oil: ReminderState? = null,
    val oilIntervalText: String? = null,
    val service: ReminderState? = null,
    val oilId: Long? = null,
    val serviceId: Long? = null,
    val currency: String = "",
    val economyUnit: EconomyUnit = EconomyUnit.KM_L,
    val distanceUnit: DistanceUnit = DistanceUnit.KM,
)

class HomeViewModel(
    private val repo: Repository,
    private val prefs: Prefs,
    private val clock: Clock,
    private val permissions: PermissionChecker,
) : ViewModel() {

    private data class Records(
        val fillUps: List<FillUp>,
        val costs: List<Cost>,
        val reminders: List<Reminder>,
        val rides: List<Ride>,
        val periods: List<TrackingPeriod>,
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    val ui: StateFlow<HomeUi> = combine(prefs.data, repo.vehicles()) { p, vehicles ->
        val vehicle = activeVehicle(vehicles, p.selectedVehicleId)
        vehicle to (vehicle != null && vehicle.id == trackedVehicle(vehicles, p.trackedVehicleId, p.selectedVehicleId)?.id)
    }
        .distinctUntilChanged()
        .flatMapLatest { (vehicle, tracked) ->
            if (vehicle == null) {
                prefs.data.map { HomeUi(vehicleName = NO_VEHICLE, currency = it.currency, distanceUnit = it.distanceUnit, economyUnit = it.units) }
            } else {
                combine(
                    repo.fillUps(vehicle.id), repo.costs(vehicle.id), repo.reminders(vehicle.id),
                    repo.rides(vehicle.id), Odometer.periodsFlow(repo, tracked),
                ) { f, c, r, rides, periods -> Records(f, c, r, rides, periods) }
                    .combine(prefs.data) { records, p -> build(vehicle, records, p) }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUi())

    /** Everything is recomputed from the stored records on each emission; nothing is cached. */
    private fun build(vehicle: Vehicle, r: Records, p: PrefsData): HomeUi {
        val today = LocalDate.now(clock)
        val estimate = Odometer.estimate(r.fillUps, r.costs, r.rides, r.periods, clock)
        val odo = estimate?.km
        val mileage = Mileage.average(r.fillUps)
        val driven = odo?.let { OdometerEstimator.drivenSinceRefuel(it, r.fillUps) }
        val latest = r.fillUps.maxWithOrNull(compareBy<FillUp> { it.odometerKm }.thenBy { it.time })
        val alertFired = p.refuelAlertOn && latest != null &&
            (p.refuelAlertSentForFillUpId == latest.id || (driven != null && driven >= p.refuelAlertKm))
        val tracking = when {
            !p.trackingEnabled -> TrackingStatus.ESTIMATE_OFF
            permissions.trackingPermissionsGranted() -> TrackingStatus.ON
            else -> TrackingStatus.NO_PERMISSION
        }
        val fuelLeft = odo?.let { FuelLevel.estimate(vehicle.tankCapacityL, r.fillUps, it, mileage) }
        val oil = r.reminders.filter { it.kind == ReminderKind.OIL_CHANGE }.minByOrNull { it.id }
        val service = r.reminders.filter { it.kind == ReminderKind.SERVICE }.minByOrNull { it.id }
        fun status(rem: Reminder?) = rem?.let { ReminderStatus.of(it, odo, today, estimate?.avgDailyKm) }
        return HomeUi(
            vehicleName = vehicle.name,
            odometerKm = odo,
            drivenSinceRefuel = driven,
            alertKm = p.refuelAlertKm,
            alertFired = alertFired,
            trackingStatus = tracking,
            refuelAlertOn = p.refuelAlertOn,
            fuelFraction = fuelLeft?.fraction,
            rangeKm = fuelLeft?.rangeKm,
            mileage = mileage,
            costPerKm = Spending.costPerKm(r.fillUps, r.costs, vehicle.startOdometerKm),
            spentMonth = Spending.between(r.fillUps, r.costs, today.withDayOfMonth(1), today),
            spentOverall = Spending.overall(r.fillUps, r.costs).total,
            since = Spending.firstLogDate(r.fillUps, r.costs),
            oil = status(oil),
            oilIntervalText = oil?.intervalKm?.let { "Every ${Format.distance(it, p.distanceUnit)} ${Format.distanceLabel(p.distanceUnit)}" },
            service = status(service),
            oilId = oil?.id,
            serviceId = service?.id,
            currency = p.currency,
            economyUnit = p.units,
            distanceUnit = p.distanceUnit,
        )
    }

    companion object {
        const val NO_VEHICLE = "No vehicle"

        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as FuelTrackerApp
                HomeViewModel(app.container.repository, app.container.prefs, app.container.clock, app.container.permissions)
            }
        }
    }
}
