package app.fueltracker.data

import app.fueltracker.core.calc.OdometerEstimate
import app.fueltracker.core.calc.OdometerEstimator
import app.fueltracker.core.model.Cost
import app.fueltracker.core.model.FillUp
import app.fueltracker.core.model.Ride
import app.fueltracker.core.model.TrackingPeriod
import app.fueltracker.core.model.Vehicle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import java.time.Clock

/** The one place that assembles the estimator's inputs, so Home, Reminders and the daily checks agree. */
object Odometer {
    fun estimate(
        fillUps: List<FillUp>,
        costs: List<Cost>,
        rides: List<Ride>,
        periods: List<TrackingPeriod>,
        clock: Clock,
    ): OdometerEstimate? {
        val readings = OdometerEstimator.readings(fillUps, costs, clock.zone)
        return OdometerEstimator.estimate(readings, rides, periods, clock.instant(), clock.zone)
    }

    /**
     * Tracking periods say when GPS was recording rides, and rides are recorded for the tracked vehicle only.
     * Any other vehicle is estimated from its average for every day, so it gets no periods.
     */
    fun periodsFor(tracked: Boolean, periods: List<TrackingPeriod>): List<TrackingPeriod> = if (tracked) periods else emptyList()

    /** [periodsFor] as a flow: the stored periods for the tracked vehicle, none otherwise. */
    fun periodsFlow(repo: Repository, tracked: Boolean): Flow<List<TrackingPeriod>> =
        if (tracked) repo.trackingPeriods() else flowOf(emptyList())

    /** Whether [vehicleId] is the vehicle rides are recorded for, under the stored settings. */
    fun isTracked(vehicleId: Long, vehicles: List<Vehicle>, p: PrefsData): Boolean =
        trackedVehicle(vehicles, p.trackedVehicleId, p.selectedVehicleId)?.id == vehicleId

    /** The current estimate for [vehicleId] from the stored records, with tracking periods only if it is tracked. */
    suspend fun estimateNow(repo: Repository, prefs: Prefs, vehicleId: Long, clock: Clock): OdometerEstimate? {
        val tracked = isTracked(vehicleId, repo.vehicles().first(), prefs.data.first())
        return estimate(
            repo.fillUps(vehicleId).first(), repo.costs(vehicleId).first(), repo.rides(vehicleId).first(),
            periodsFor(tracked, repo.trackingPeriods().first()), clock,
        )
    }
}
