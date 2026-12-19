package app.fueltracker.notify

import app.fueltracker.core.calc.Alerts
import app.fueltracker.core.calc.DueState
import app.fueltracker.core.calc.FuelLevel
import app.fueltracker.core.calc.Mileage
import app.fueltracker.core.calc.OdometerEstimator
import app.fueltracker.core.calc.ReminderStatus
import app.fueltracker.core.model.FillUp
import app.fueltracker.core.model.Vehicle
import app.fueltracker.data.DataWriteLock
import app.fueltracker.data.Odometer
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import app.fueltracker.data.trackedVehicle
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.time.LocalDate

/**
 * The daily background check; also called by the tracking service. Safe to run any number of times, and
 * overlapping calls (worker, service, restore, import) are serialised by [DataWriteLock], so nothing is created or
 * sent twice and no stale snapshot is written back.
 */
object Checks {
    suspend fun runAll(repo: Repository, prefs: Prefs, notifier: Notifier, clock: Clock = Clock.systemDefaultZone()) =
        DataWriteLock.withLock { runLocked(repo, prefs, notifier, clock) }

    /** [runAll] for a caller that already holds [DataWriteLock]. */
    suspend fun runLocked(repo: Repository, prefs: Prefs, notifier: Notifier, clock: Clock) {
        val vehicles = repo.vehicles().first()
        val today = LocalDate.now(clock)

        // 1. Repeating costs: only slots after each origin's "generated through" date (Repeats.due).
        for (v in vehicles) repo.generateRepeats(v.id, today)

        val active = vehicles.filter { !it.archived }
        val settings = prefs.data.first()

        // 2 and 3. Refuel and fuel-low alerts for the tracked vehicle (else the selected one).
        val watched = trackedVehicle(vehicles, settings.trackedVehicleId, settings.selectedVehicleId)
        if (watched != null) fuelChecks(repo, prefs, notifier, clock, watched)

        // 4. Reminders of every active vehicle.
        for (v in active) reminderChecks(repo, prefs, notifier, clock, v, today)
    }

    /**
     * After a ride of [vehicleId] stops counting: if the refuel alert was sent for that vehicle's latest fill-up
     * and the distance since it, recomputed now, is below the alert distance, re-arm the alert and remove the
     * notification. The fuel-low alert is left alone. Runs under [DataWriteLock], like [runAll].
     */
    suspend fun withdrawRefuelIfBelow(repo: Repository, prefs: Prefs, notifier: Notifier, clock: Clock, vehicleId: Long) =
        DataWriteLock.withLock { withdrawRefuelIfBelowLocked(repo, prefs, notifier, clock, vehicleId) }

    /** [withdrawRefuelIfBelow] for a caller that already holds [DataWriteLock]. */
    suspend fun withdrawRefuelIfBelowLocked(repo: Repository, prefs: Prefs, notifier: Notifier, clock: Clock, vehicleId: Long) {
        val p = prefs.data.first()
        val fillUps = repo.fillUps(vehicleId).first()
        val latest = fillUps.maxWithOrNull(compareBy<FillUp> { it.odometerKm }.thenBy { it.time }) ?: return
        if (p.refuelAlertSentForFillUpId != latest.id) return
        val estimate = Odometer.estimateNow(repo, prefs, vehicleId, clock)
        val driven = estimate?.let { OdometerEstimator.drivenSinceRefuel(it.km, fillUps) }
        if (driven == null || driven < p.refuelAlertKm) {
            prefs.setRefuelAlertSentForFillUpId(null)
            notifier.cancelRefuel()
        }
    }

    private suspend fun fuelChecks(repo: Repository, prefs: Prefs, notifier: Notifier, clock: Clock, v: Vehicle) {
        val fillUps = repo.fillUps(v.id).first()
        val estimate = Odometer.estimateNow(repo, prefs, v.id, clock) ?: return
        val p = prefs.data.first()

        val driven = OdometerEstimator.drivenSinceRefuel(estimate.km, fillUps)
        val latest = fillUps.maxWithOrNull(compareBy<FillUp> { it.odometerKm }.thenBy { it.time })
        if (p.refuelAlertOn && Alerts.shouldSendRefuel(driven, p.refuelAlertKm, latest?.id, p.refuelAlertSentForFillUpId)) {
            notifier.refuel(p.refuelAlertKm)
            prefs.setRefuelAlertSentForFillUpId(latest!!.id)
        } else if (!p.refuelAlertOn || driven == null || driven < p.refuelAlertKm) {
            // The alert no longer applies (switched off, distance raised past what was ridden, a newer fill-up):
            // a notification still showing is stale. Sending stays once per fill-up, so this never re-arms it.
            notifier.cancelRefuel()
        }

        if (p.fuelLowOn) {
            val left = FuelLevel.estimate(v.tankCapacityL, fillUps, estimate.km, Mileage.average(fillUps))
            if (left != null && Alerts.shouldSendFuelLow(left.fraction, p.fuelLowFraction, latest != null && p.fuelLowSentForFillUpId == latest.id)) {
                notifier.fuelLow(left.rangeKm)
                prefs.setFuelLowSentForFillUpId(latest?.id)
            }
        }
    }

    private suspend fun reminderChecks(repo: Repository, prefs: Prefs, notifier: Notifier, clock: Clock, v: Vehicle, today: LocalDate) {
        val reminders = repo.reminders(v.id).first()
        if (reminders.isEmpty()) return
        val estimate = Odometer.estimateNow(repo, prefs, v.id, clock)
        for (r in reminders) {
            val status = ReminderStatus.of(r, estimate?.km, today, estimate?.avgDailyKm)
            when (Alerts.reminderNotification(status.state, r)) {
                // Only the flag is written: a whole-row write from this snapshot could undo an edit made meanwhile.
                DueState.SOON -> { notifier.reminder(r, status); repo.markReminderNotified(r.id, DueState.SOON) }
                DueState.DUE -> { notifier.reminder(r, status); repo.markReminderNotified(r.id, DueState.DUE) }
                else -> Unit
            }
        }
    }
}
