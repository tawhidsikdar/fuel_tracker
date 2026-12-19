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
    version = 3,
    exportSchema = true,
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
                .addMigrations(*MIGRATIONS)
                .build()

        /** Adds the optional vehicle colour. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE vehicle ADD COLUMN color INTEGER")
            }
        }

        /**
         * Adds each repeating origin's "generated through" date: the latest of its own date and its copies'
         * dates, so no past slot is filled again. Copies that share an (origin, date) with a lower id are kept
         * as plain costs (link cleared, amount kept) so the new unique index can be created.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cost ADD COLUMN repeatGeneratedThrough INTEGER")
                db.execSQL(
                    "UPDATE cost SET repeatGeneratedThrough = MAX(date, " +
                        "COALESCE((SELECT MAX(c2.date) FROM cost c2 WHERE c2.repeatOriginId = cost.id), date)) " +
                        "WHERE repeatOriginId IS NULL AND repeatEveryMonths > 0",
                )
                db.execSQL(
                    "UPDATE cost SET repeatOriginId = NULL WHERE repeatOriginId IS NOT NULL AND id <> " +
                        "(SELECT MIN(c2.id) FROM cost c2 WHERE c2.repeatOriginId = cost.repeatOriginId AND c2.date = cost.date)",
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_cost_repeatOriginId_date` ON `cost` (`repeatOriginId`, `date`)")
            }
        }

        /** Every manual migration, in order. Never a destructive fallback: the owner's data must survive. */
        val MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3)

        fun inMemory(context: Context): AppDatabase =
            Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    }
}
