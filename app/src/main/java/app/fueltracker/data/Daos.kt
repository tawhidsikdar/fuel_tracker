package app.fueltracker.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.LocalDate

@Dao
interface VehicleDao {
    @Query("SELECT * FROM vehicle ORDER BY name COLLATE NOCASE, id")
    fun observeAll(): Flow<List<VehicleEntity>>

    @Query("SELECT * FROM vehicle")
    suspend fun getAll(): List<VehicleEntity>

    @Insert suspend fun insert(e: VehicleEntity): Long
    @Insert suspend fun insertAll(e: List<VehicleEntity>)
    @Update suspend fun update(e: VehicleEntity)
    @Query("DELETE FROM vehicle WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM vehicle") suspend fun clear()
}

@Dao
interface FillUpDao {
    @Query("SELECT * FROM fill_up WHERE vehicleId = :vehicleId ORDER BY time DESC, id DESC")
    fun observe(vehicleId: Long): Flow<List<FillUpEntity>>

    @Query("SELECT * FROM fill_up")
    suspend fun getAll(): List<FillUpEntity>

    @Insert suspend fun insert(e: FillUpEntity): Long
    @Insert suspend fun insertAll(e: List<FillUpEntity>)
    @Update suspend fun update(e: FillUpEntity)
    @Query("DELETE FROM fill_up WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM fill_up") suspend fun clear()
}

@Dao
interface CostDao {
    @Query("SELECT * FROM cost WHERE vehicleId = :vehicleId ORDER BY date DESC, id DESC")
    fun observe(vehicleId: Long): Flow<List<CostEntity>>

    @Query("SELECT * FROM cost")
    suspend fun getAll(): List<CostEntity>

    @Query("SELECT * FROM cost WHERE vehicleId = :vehicleId")
    suspend fun getForVehicle(vehicleId: Long): List<CostEntity>

    /** Another copy of [originId] on [date], other than [exceptId]. */
    @Query("SELECT COUNT(*) FROM cost WHERE repeatOriginId = :originId AND date = :date AND id != :exceptId")
    suspend fun countCopiesOn(originId: Long, date: LocalDate, exceptId: Long): Int

    @Query("UPDATE cost SET repeatGeneratedThrough = :through WHERE id = :id")
    suspend fun setRepeatGeneratedThrough(id: Long, through: LocalDate)

    /** A repeat copy whose (origin, date) slot is already taken is skipped (the unique index is the backstop). */
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertIgnore(e: CostEntity): Long

    @Insert suspend fun insert(e: CostEntity): Long
    @Insert suspend fun insertAll(e: List<CostEntity>)
    @Update suspend fun update(e: CostEntity)
    @Query("DELETE FROM cost WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM cost") suspend fun clear()
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM cost_category ORDER BY id")
    fun observeAll(): Flow<List<CostCategoryEntity>>

    @Query("SELECT * FROM cost_category ORDER BY id")
    suspend fun getAll(): List<CostCategoryEntity>

    @Query("SELECT COUNT(*) FROM cost_category")
    suspend fun count(): Int

    @Insert suspend fun insert(e: CostCategoryEntity): Long
    @Insert suspend fun insertAll(e: List<CostCategoryEntity>)
    @Update suspend fun update(e: CostCategoryEntity)
    @Query("DELETE FROM cost_category") suspend fun clear()
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminder WHERE vehicleId = :vehicleId ORDER BY id")
    fun observe(vehicleId: Long): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminder WHERE vehicleId = :vehicleId")
    suspend fun getForVehicle(vehicleId: Long): List<ReminderEntity>

    @Query("SELECT * FROM reminder")
    suspend fun getAll(): List<ReminderEntity>

    @Query("UPDATE reminder SET notifiedSoon = 1 WHERE id = :id")
    suspend fun setNotifiedSoon(id: Long)

    @Query("UPDATE reminder SET notifiedDue = 1 WHERE id = :id")
    suspend fun setNotifiedDue(id: Long)

    @Insert suspend fun insert(e: ReminderEntity): Long
    @Insert suspend fun insertAll(e: List<ReminderEntity>)
    @Update suspend fun update(e: ReminderEntity)
    @Query("DELETE FROM reminder WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM reminder") suspend fun clear()
}

@Dao
interface RideDao {
    @Query("SELECT * FROM ride WHERE vehicleId = :vehicleId ORDER BY startAt DESC, id DESC")
    fun observe(vehicleId: Long): Flow<List<RideEntity>>

    @Query("SELECT * FROM ride")
    suspend fun getAll(): List<RideEntity>

    @Query("SELECT * FROM ride WHERE id = :id")
    suspend fun get(id: Long): RideEntity?

    @Insert suspend fun insert(e: RideEntity): Long
    @Insert suspend fun insertAll(e: List<RideEntity>)
    @Update suspend fun update(e: RideEntity)
    @Query("DELETE FROM ride WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM ride") suspend fun clear()
}

@Dao
interface TrackingPeriodDao {
    @Query("SELECT * FROM tracking_period ORDER BY startAt, id")
    fun observeAll(): Flow<List<TrackingPeriodEntity>>

    @Query("SELECT * FROM tracking_period ORDER BY startAt, id")
    suspend fun getAll(): List<TrackingPeriodEntity>

    @Insert suspend fun insert(e: TrackingPeriodEntity): Long
    @Insert suspend fun insertAll(e: List<TrackingPeriodEntity>)

    @Query("UPDATE tracking_period SET endAt = :end WHERE endAt IS NULL")
    suspend fun closeOpen(end: Instant)

    @Query("DELETE FROM tracking_period") suspend fun clear()
}
