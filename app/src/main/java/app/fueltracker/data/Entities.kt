package app.fueltracker.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import app.fueltracker.core.model.ReminderKind
import app.fueltracker.core.model.VehicleType
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

@Entity(tableName = "vehicle")
data class VehicleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long,
    val name: String,
    val type: VehicleType,
    val tankCapacityL: Double,
    val startOdometerKm: Double?,
    val archived: Boolean,
    val color: Int? = null,
)

@Entity(
    tableName = "fill_up",
    foreignKeys = [ForeignKey(VehicleEntity::class, ["id"], ["vehicleId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("vehicleId")],
)
data class FillUpEntity(
    @PrimaryKey(autoGenerate = true) val id: Long,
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

@Entity(tableName = "cost_category")
data class CostCategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long,
    val name: String,
    val hidden: Boolean,
    val reminderKind: ReminderKind?,
)

/**
 * No foreign key to the category: categories are hidden, never deleted. At most one repeat copy per
 * (origin, date); plain costs have a null origin and are not limited.
 */
@Entity(
    tableName = "cost",
    foreignKeys = [ForeignKey(VehicleEntity::class, ["id"], ["vehicleId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("vehicleId"), Index(value = ["repeatOriginId", "date"], unique = true)],
)
data class CostEntity(
    @PrimaryKey(autoGenerate = true) val id: Long,
    val vehicleId: Long,
    val date: LocalDate,
    val categoryId: Long,
    val title: String?,
    val amount: Double,
    val odometerKm: Double?,
    val note: String?,
    val repeatEveryMonths: Int?,
    val repeatOriginId: Long?,
    val repeatGeneratedThrough: LocalDate? = null,
)

@Entity(
    tableName = "reminder",
    foreignKeys = [ForeignKey(VehicleEntity::class, ["id"], ["vehicleId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("vehicleId")],
)
data class ReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long,
    val vehicleId: Long,
    val kind: ReminderKind,
    val name: String,
    val intervalKm: Double?,
    val intervalMonths: Int?,
    val lastDoneOdometerKm: Double?,
    val lastDoneDate: LocalDate?,
    val soonKm: Double,
    val soonDays: Int,
    val notifiedSoon: Boolean,
    val notifiedDue: Boolean,
    val snoozedUntil: LocalDate?,
)

@Entity(
    tableName = "ride",
    foreignKeys = [ForeignKey(VehicleEntity::class, ["id"], ["vehicleId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("vehicleId")],
)
data class RideEntity(
    @PrimaryKey(autoGenerate = true) val id: Long,
    val vehicleId: Long,
    @ColumnInfo(name = "startAt") val start: Instant,
    @ColumnInfo(name = "endAt") val end: Instant,
    val km: Double,
    val auto: Boolean,
    val counted: Boolean,
)

@Entity(tableName = "tracking_period")
data class TrackingPeriodEntity(
    @PrimaryKey(autoGenerate = true) val id: Long,
    @ColumnInfo(name = "startAt") val start: Instant,
    @ColumnInfo(name = "endAt") val end: Instant?,
)
