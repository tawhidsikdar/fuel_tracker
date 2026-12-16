package app.fueltracker.core.model

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

enum class VehicleType { MOTORBIKE, CAR, OTHER }

enum class ReminderKind { OIL_CHANGE, SERVICE, CUSTOM }

data class Vehicle(
    val id: Long,
    val name: String,
    val type: VehicleType,
    val tankCapacityL: Double,
    val startOdometerKm: Double?,
    val archived: Boolean = false,
)

data class FillUp(
    val id: Long,
    val vehicleId: Long,
    val time: LocalDateTime,
    val odometerKm: Double,
    val litres: Double,
    val pricePerLitre: Double,
    val totalCost: Double,
    val isFull: Boolean,
    val missedPrevious: Boolean,
    val station: String?,
    val note: String?,
)

data class CostCategory(
    val id: Long,
    val name: String,
    val hidden: Boolean = false,
    val reminderKind: ReminderKind? = null,
)

data class Cost(
    val id: Long,
    val vehicleId: Long,
    val date: LocalDate,
    val categoryId: Long,
    val title: String?,
    val amount: Double,
    val odometerKm: Double?,
    val note: String?,
    val repeatEveryMonths: Int?,
    val repeatOriginId: Long?,
)

data class Reminder(
    val id: Long,
    val vehicleId: Long,
    val kind: ReminderKind,
    val name: String,
    val intervalKm: Double?,
    val intervalMonths: Int?,
    val lastDoneOdometerKm: Double?,
    val lastDoneDate: LocalDate?,
    val soonKm: Double = 300.0,
    val soonDays: Int = 14,
    val notifiedSoon: Boolean = false,
    val notifiedDue: Boolean = false,
    val snoozedUntil: LocalDate? = null,
)

data class Ride(
    val id: Long,
    val vehicleId: Long,
    val start: Instant,
    val end: Instant,
    val km: Double,
    val auto: Boolean,
    val counted: Boolean,
)

/** A span when tracking was enabled and permitted. */
data class TrackingPeriod(val start: Instant, val end: Instant?)
