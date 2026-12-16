package app.fueltracker.ui.home

import app.fueltracker.core.model.Cost
import app.fueltracker.core.model.FillUp
import app.fueltracker.core.model.Reminder
import app.fueltracker.core.model.ReminderKind
import app.fueltracker.core.model.Ride
import app.fueltracker.core.model.TrackingPeriod
import app.fueltracker.core.model.Vehicle
import app.fueltracker.core.model.VehicleType
import app.fueltracker.data.Repository
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * Sample data that reproduces the approved mockup's numbers. "Today" is 16 Dec 2026, UTC.
 *
 * - Four fill-ups (full 17,000 / full 17,213 / full 17,426 / partial 17,880), 5 L on each full one, so the
 *   two full-to-full intervals are 213 km on 5 L each: mileage 42.6 km/L. The latest fill-up, at 17,880 km,
 *   is partial, so driven since refuel counts from it.
 * - One counted GPS ride of 312 km after it, with tracking on throughout (calibration 1.0, no tracking-off
 *   days): estimated odometer 18,192 km, driven 312.
 * - Oil change: every 1,500 km, last done at 17,312 km: 620 km left.
 * - Service: every 3,000 km or 3 months, last done at 16,372 km on 26 Oct 2026: 1,180 km or 41 days left.
 *   Readings span 14 Nov to 10 Dec (26 days, 880 km), about 33.8 km a day, so km runs out first (lead KM).
 * - December fuel is the 500 and 600 fill-ups (1 and 10 Dec); the other cost of 250 is also in December.
 *   Overall: 3 x 500 + 600 fuel + 250 other = 2,350, since 14 Nov 2026.
 */
object HomeFixture {
    val today: LocalDate = LocalDate.of(2026, 12, 16)
    val clock: Clock = Clock.fixed(Instant.parse("2026-12-16T12:00:00Z"), ZoneOffset.UTC)

    fun fill(day: LocalDate, odo: Double, litres: Double, total: Double, full: Boolean, vehicleId: Long) = FillUp(
        0, vehicleId, LocalDateTime.of(day, java.time.LocalTime.of(10, 0)), odo, litres, total / litres, total,
        full, false, null, null,
    )

    /** Saves the mockup data for a new vehicle and returns the fill-up ids in odometer order. */
    suspend fun load(repo: Repository): Loaded {
        val vehicleId = repo.saveVehicle(Vehicle(0, "My bike", VehicleType.MOTORBIKE, 20.0, 17000.0))
        val a = repo.saveFillUp(fill(LocalDate.of(2026, 11, 14), 17000.0, 5.0, 500.0, true, vehicleId))
        val b = repo.saveFillUp(fill(LocalDate.of(2026, 11, 22), 17213.0, 5.0, 500.0, true, vehicleId))
        val c = repo.saveFillUp(fill(LocalDate.of(2026, 12, 1), 17426.0, 5.0, 500.0, true, vehicleId))
        val d = repo.saveFillUp(fill(LocalDate.of(2026, 12, 10), 17880.0, 4.0, 600.0, false, vehicleId))
        repo.saveCost(Cost(0, vehicleId, LocalDate.of(2026, 12, 5), 1, "Chain", 250.0, null, null, null, null))
        repo.saveRide(
            Ride(0, vehicleId, Instant.parse("2026-12-12T08:00:00Z"), Instant.parse("2026-12-12T20:00:00Z"), 312.0, true, true),
        )
        repo.saveTrackingPeriod(TrackingPeriod(Instant.parse("2026-11-01T00:00:00Z"), null))
        repo.ensureBuiltInReminders(vehicleId)
        return Loaded(vehicleId, listOf(a, b, c, d))
    }

    data class Loaded(val vehicleId: Long, val fillUpIds: List<Long>)

    /** Sets the built-in reminders' last-done values from the fixture description. */
    suspend fun configureReminders(repo: Repository, vehicleId: Long, reminders: List<Reminder>) {
        reminders.forEach { r ->
            when (r.kind) {
                ReminderKind.OIL_CHANGE -> repo.saveReminder(r.copy(intervalKm = 1500.0, lastDoneOdometerKm = 17312.0))
                ReminderKind.SERVICE -> repo.saveReminder(
                    r.copy(lastDoneOdometerKm = 16372.0, lastDoneDate = LocalDate.of(2026, 10, 26)),
                )
                else -> Unit
            }
        }
    }
}
