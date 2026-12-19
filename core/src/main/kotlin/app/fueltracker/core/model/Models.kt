package app.fueltracker.core.model

import app.fueltracker.core.io.InstantSerializer
import app.fueltracker.core.io.LocalDateSerializer
import app.fueltracker.core.io.LocalDateTimeSerializer
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

@Serializable
enum class VehicleType { MOTORBIKE, CAR, OTHER }

@Serializable
enum class ReminderKind { OIL_CHANGE, SERVICE, CUSTOM }

@Serializable
data class Vehicle(
    val id: Long,
    val name: String,
    val type: VehicleType,
    val tankCapacityL: Double,
    val startOdometerKm: Double?,
    val archived: Boolean = false,
    /** Optional ARGB colour shown next to the vehicle's name. */
    val color: Int? = null,
)

@Serializable
data class FillUp(
    val id: Long,
    val vehicleId: Long,
    @Serializable(with = LocalDateTimeSerializer::class) val time: LocalDateTime,
    val odometerKm: Double,
    val litres: Double,
    val pricePerLitre: Double,
    val totalCost: Double,
    val isFull: Boolean,
    val missedPrevious: Boolean,
    val station: String?,
    val note: String?,
)

@Serializable
data class CostCategory(
    val id: Long,
    val name: String,
    val hidden: Boolean = false,
    val reminderKind: ReminderKind? = null,
)

@Serializable
data class Cost(
    val id: Long,
    val vehicleId: Long,
    @Serializable(with = LocalDateSerializer::class) val date: LocalDate,
    val categoryId: Long,
    val title: String?,
    val amount: Double,
    val odometerKm: Double?,
    val note: String?,
    val repeatEveryMonths: Int?,
    val repeatOriginId: Long?,
    /**
     * On a repeating origin: the last occurrence date already generated (or deliberately skipped). Only slots
     * after it are generated, so deleted or moved copies never come back. Null on copies, on non-repeating
     * costs, and on origins from before this field existed (see [app.fueltracker.core.calc.Repeats.generatedThrough]).
     */
    @Serializable(with = LocalDateSerializer::class) val repeatGeneratedThrough: LocalDate? = null,
)

@Serializable
data class Reminder(
    val id: Long,
    val vehicleId: Long,
    val kind: ReminderKind,
    val name: String,
    val intervalKm: Double?,
    val intervalMonths: Int?,
    val lastDoneOdometerKm: Double?,
    @Serializable(with = LocalDateSerializer::class) val lastDoneDate: LocalDate?,
    val soonKm: Double = 300.0,
    val soonDays: Int = 14,
    val notifiedSoon: Boolean = false,
    val notifiedDue: Boolean = false,
    @Serializable(with = LocalDateSerializer::class) val snoozedUntil: LocalDate? = null,
)

@Serializable
data class Ride(
    val id: Long,
    val vehicleId: Long,
    @Serializable(with = InstantSerializer::class) val start: Instant,
    @Serializable(with = InstantSerializer::class) val end: Instant,
    val km: Double,
    val auto: Boolean,
    val counted: Boolean,
)

/** A span when tracking was enabled and permitted. */
@Serializable
data class TrackingPeriod(@Serializable(with = InstantSerializer::class) val start: Instant, @Serializable(with = InstantSerializer::class) val end: Instant?)
