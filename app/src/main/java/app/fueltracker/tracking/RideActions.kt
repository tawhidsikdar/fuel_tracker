package app.fueltracker.tracking

import app.fueltracker.core.model.Ride
import app.fueltracker.data.DataWriteLock
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import app.fueltracker.data.trackedVehicle
import app.fueltracker.notify.Checks
import app.fueltracker.notify.Notifier
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.time.Instant

/** What happens to a ride once it ends, and when it is switched between counted and "Not on bike". */
object RideActions {
    /** Rides shorter than this are discarded (§7: GPS jitter while parked, a short push of the bike). */
    const val MIN_RIDE_KM = 0.3

    /**
     * Saves a finished ride for the tracked vehicle, runs the checks, and asks about automatic rides.
     * Returns the saved ride, or null when it was too short or there is no vehicle.
     */
    suspend fun record(
        repo: Repository, prefs: Prefs, notifier: Notifier, clock: Clock,
        auto: Boolean, start: Instant, end: Instant, km: Double,
    ): Ride? {
        if (km < MIN_RIDE_KM) return null
        // Saving the ride and checking the alerts it may set off happen as one step under the data lock.
        val (saved, vehicle) = DataWriteLock.withLock {
            val p = prefs.data.first()
            val vehicle = trackedVehicle(repo.vehicles().first(), p.trackedVehicleId, p.selectedVehicleId)
                ?: return@withLock null
            val ride = Ride(0, vehicle.id, start, end, km, auto, counted = true)
            val saved = ride.copy(id = repo.saveRide(ride))
            Checks.runLocked(repo, prefs, notifier, clock)
            saved to vehicle
        } ?: return null
        if (auto) notifier.rideConfirm(saved, vehicle.name)
        return saved
    }

    /**
     * Counts a ride again, or marks it "Not on bike". Uncounting withdraws a refuel alert the ride set off
     * (see [Checks.withdrawRefuelIfBelow]); counting again runs the checks, which may send it.
     */
    suspend fun setCounted(repo: Repository, prefs: Prefs, notifier: Notifier, clock: Clock, rideId: Long, counted: Boolean) {
        DataWriteLock.withLock {
            val ride = repo.ride(rideId) ?: return@withLock
            if (ride.counted != counted) repo.saveRide(ride.copy(counted = counted))
            if (counted) Checks.runLocked(repo, prefs, notifier, clock)
            else Checks.withdrawRefuelIfBelowLocked(repo, prefs, notifier, clock, ride.vehicleId)
        }
    }
}
