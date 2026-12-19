package app.fueltracker.data

import app.fueltracker.core.model.Cost
import app.fueltracker.core.model.CostCategory
import app.fueltracker.core.model.FillUp
import app.fueltracker.core.model.Reminder
import app.fueltracker.core.model.Ride
import app.fueltracker.core.model.TrackingPeriod
import app.fueltracker.core.model.Vehicle

fun Vehicle.toEntity() = VehicleEntity(id, name, type, tankCapacityL, startOdometerKm, archived, color)
fun VehicleEntity.toModel() = Vehicle(id, name, type, tankCapacityL, startOdometerKm, archived, color)

fun FillUp.toEntity() =
    FillUpEntity(id, vehicleId, time, odometerKm, litres, pricePerLitre, totalCost, isFull, missedPrevious, station, note)

fun FillUpEntity.toModel() =
    FillUp(id, vehicleId, time, odometerKm, litres, pricePerLitre, totalCost, isFull, missedPrevious, station, note)

fun CostCategory.toEntity() = CostCategoryEntity(id, name, hidden, reminderKind)
fun CostCategoryEntity.toModel() = CostCategory(id, name, hidden, reminderKind)

fun Cost.toEntity() =
    CostEntity(id, vehicleId, date, categoryId, title, amount, odometerKm, note, repeatEveryMonths, repeatOriginId, repeatGeneratedThrough)

fun CostEntity.toModel() =
    Cost(id, vehicleId, date, categoryId, title, amount, odometerKm, note, repeatEveryMonths, repeatOriginId, repeatGeneratedThrough)

fun Reminder.toEntity() = ReminderEntity(
    id, vehicleId, kind, name, intervalKm, intervalMonths, lastDoneOdometerKm, lastDoneDate,
    soonKm, soonDays, notifiedSoon, notifiedDue, snoozedUntil,
)

fun ReminderEntity.toModel() = Reminder(
    id, vehicleId, kind, name, intervalKm, intervalMonths, lastDoneOdometerKm, lastDoneDate,
    soonKm, soonDays, notifiedSoon, notifiedDue, snoozedUntil,
)

fun Ride.toEntity() = RideEntity(id, vehicleId, start, end, km, auto, counted)
fun RideEntity.toModel() = Ride(id, vehicleId, start, end, km, auto, counted)

fun TrackingPeriod.toEntity() = TrackingPeriodEntity(0, start, end)
fun TrackingPeriodEntity.toModel() = TrackingPeriod(start, end)
