package app.fueltracker.data

import app.fueltracker.core.calc.OdometerEstimate
import app.fueltracker.core.calc.OdometerEstimator
import app.fueltracker.core.model.Cost
import app.fueltracker.core.model.FillUp
import app.fueltracker.core.model.Ride
import app.fueltracker.core.model.TrackingPeriod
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
}
