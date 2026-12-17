package app.fueltracker.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import app.fueltracker.core.model.ReminderKind
import app.fueltracker.core.model.VehicleType
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

class Converters {
    @TypeConverter fun fromLocalDate(v: LocalDate?): Long? = v?.toEpochDay()
    @TypeConverter fun toLocalDate(v: Long?): LocalDate? = v?.let(LocalDate::ofEpochDay)

    // Fixed-width ISO (seconds always present) so the strings sort chronologically.
    @TypeConverter fun fromLocalDateTime(v: LocalDateTime?): String? = v?.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
    @TypeConverter fun toLocalDateTime(v: String?): LocalDateTime? = v?.let { LocalDateTime.parse(it) }

    @TypeConverter fun fromInstant(v: Instant?): Long? = v?.toEpochMilli()
    @TypeConverter fun toInstant(v: Long?): Instant? = v?.let(Instant::ofEpochMilli)

    @TypeConverter fun fromVehicleType(v: VehicleType?): String? = v?.name
    @TypeConverter fun toVehicleType(v: String?): VehicleType? = v?.let(VehicleType::valueOf)

    @TypeConverter fun fromReminderKind(v: ReminderKind?): String? = v?.name
    @TypeConverter fun toReminderKind(v: String?): ReminderKind? = v?.let(ReminderKind::valueOf)
}

@Database(
    entities = [
        VehicleEntity::class, FillUpEntity::class, CostCategoryEntity::class, CostEntity::class,
        ReminderEntity::class, RideEntity::class, TrackingPeriodEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun vehicles(): VehicleDao
    abstract fun fillUps(): FillUpDao
    abstract fun costs(): CostDao
    abstract fun categories(): CategoryDao
    abstract fun reminders(): ReminderDao
    abstract fun rides(): RideDao
    abstract fun trackingPeriods(): TrackingPeriodDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "fueltracker.db")
                .addMigrations(MIGRATION_1_2)
                .build()

        /** Adds the optional vehicle colour. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE vehicle ADD COLUMN color INTEGER")
            }
        }

        fun inMemory(context: Context): AppDatabase =
            Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    }
}
