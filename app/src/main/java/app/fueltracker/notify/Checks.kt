package app.fueltracker.notify

import app.fueltracker.core.calc.Alerts
import app.fueltracker.core.calc.DueState
import app.fueltracker.core.calc.FuelLevel
import app.fueltracker.core.calc.Mileage
import app.fueltracker.core.calc.OdometerEstimator
import app.fueltracker.core.calc.ReminderStatus
import app.fueltracker.core.calc.Repeats
import app.fueltracker.core.model.FillUp
import app.fueltracker.core.model.Vehicle
import app.fueltracker.data.Odometer
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import app.fueltracker.data.trackedVehicle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.LocalDate

/**
 * The daily background check; also called by the tracking service. Safe to run any number of times, and
 * overlapping calls (worker and service) are serialised by a process-wide lock, so nothing is created or sent twice.
 */
object Checks {
    private val lock = Mutex()

    suspend fun runAll(repo: Repository, prefs: Prefs, notifier: Notifier, clock: Clock = Clock.systemDefaultZone()) =
        lock.withLock { run(repo, prefs, notifier, clock) }

    private suspend fun run(repo: Repository, prefs: Prefs, notifier: Notifier, clock: Clock) {
        val vehicles = repo.vehicles().first()
        val today = LocalDate.now(clock)

        // 1. Repeating costs: copies already stored are skipped by Repeats.dueCopies.
        for (v in vehicles) {
            Repeats.dueCopies(repo.costs(v.id).first(), today).forEach { repo.saveCost(it) }
        }

        val active = vehicles.filter { !it.archived }
        val settings = prefs.data.first()

        // 2 and 3. Refuel and fuel-low alerts for the tracked vehicle (else the selected one).
        val watched = trackedVehicle(vehicles, settings.trackedVehicleId, settings.selectedVehicleId)
        if (watched != null) fuelChecks(repo, prefs, notifier, clock, watched)

        // 4. Reminders of every active vehicle.
        for (v in active) reminderChecks(repo, notifier, clock, v, today)
    }

    /**
     * After a ride of [vehicleId] stops counting: if the refuel alert was sent for that vehicle's latest fill-up
     * and the distance since it, recomputed now, is below the alert distance, re-arm the alert and remove the
     * notification. The fuel-low alert is left alone. Runs under the same lock as [runAll].
     */
    suspend fun withdrawRefuelIfBelow(repo: Repository, prefs: Prefs, notifier: Notifier, clock: Clock, vehicleId: Long) =
        lock.withLock {
            val p = prefs.data.first()
            val fillUps = repo.fillUps(vehicleId).first()
            val latest = fillUps.maxWithOrNull(compareBy<FillUp> { it.odometerKm }.thenBy { it.time }) ?: return@withLock
            if (p.refuelAlertSentForFillUpId != latest.id) return@withLock
            val estimate = Odometer.estimate(
                fillUps, repo.costs(vehicleId).first(), repo.rides(vehicleId).first(), repo.trackingPeriods().first(), clock,
            )
            val driven = estimate?.let { OdometerEstimator.drivenSinceRefuel(it.km, fillUps) }
            if (driven == null || driven < p.refuelAlertKm) {
                prefs.setRefuelAlertSentForFillUpId(null)
                notifier.cancelRefuel()
            }
        }

    private suspend fun fuelChecks(repo: Repository, prefs: Prefs, notifier: Notifier, clock: Clock, v: Vehicle) {
        val fillUps = repo.fillUps(v.id).first()
        val estimate = Odometer.estimate(
            fillUps, repo.costs(v.id).first(), repo.rides(v.id).first(), repo.trackingPeriods().first(), clock,
        ) ?: return
        val p = prefs.data.first()

        val driven = OdometerEstimator.drivenSinceRefuel(estimate.km, fillUps)
        val latest = fillUps.maxWithOrNull(compareBy<FillUp> { it.odometerKm }.thenBy { it.time })
        if (p.refuelAlertOn && Alerts.shouldSendRefuel(driven, p.refuelAlertKm, latest?.id, p.refuelAlertSentForFillUpId)) {
            notifier.refuel(p.refuelAlertKm)
            prefs.setRefuelAlertSentForFillUpId(latest!!.id)
        }

        if (p.fuelLowOn) {
            val left = FuelLevel.estimate(v.tankCapacityL, fillUps, estimate.km, Mileage.average(fillUps))
            if (left != null && Alerts.shouldSendFuelLow(left.fraction, p.fuelLowFraction, latest != null && p.fuelLowSentForFillUpId == latest.id)) {
                notifier.fuelLow(left.rangeKm)
                prefs.setFuelLowSentForFillUpId(latest?.id)
            }
        }
    }

    private suspend fun reminderChecks(repo: Repository, notifier: Notifier, clock: Clock, v: Vehicle, today: LocalDate) {
        val reminders = repo.reminders(v.id).first()
        if (reminders.isEmpty()) return
        val estimate = Odometer.estimate(
            repo.fillUps(v.id).first(), repo.costs(v.id).first(), repo.rides(v.id).first(), repo.trackingPeriods().first(), clock,
        )
        for (r in reminders) {
            val status = ReminderStatus.of(r, estimate?.km, today, estimate?.avgDailyKm)
            when (Alerts.reminderNotification(status.state, r)) {
                DueState.SOON -> { notifier.reminder(r, status); repo.saveReminder(r.copy(notifiedSoon = true)) }
                DueState.DUE -> { notifier.reminder(r, status); repo.saveReminder(r.copy(notifiedDue = true)) }
                else -> Unit
            }
        }
    }
}
