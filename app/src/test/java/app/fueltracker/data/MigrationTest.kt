package app.fueltracker.data

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/** Each manual migration against the exported schemas (app/schemas), and the full chain 1 -> current. */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    private val dbName = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    private fun day(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d).toEpochDay()

    @Test
    fun migrate1To2AddsVehicleColour() {
        helper.createDatabase(dbName, 1).use { db ->
            db.execSQL("INSERT INTO vehicle (id, name, type, tankCapacityL, startOdometerKm, archived) VALUES (1, 'Bike', 'MOTORBIKE', 14.0, 100.0, 0)")
        }
        helper.runMigrationsAndValidate(dbName, 2, true, AppDatabase.MIGRATION_1_2).use { db ->
            db.query("SELECT name, color FROM vehicle").use { c ->
                assertThat(c.moveToFirst()).isTrue()
                assertThat(c.getString(0)).isEqualTo("Bike")
                assertThat(c.isNull(1)).isTrue()
            }
        }
    }

    @Test
    fun migrate2To3SetsRepeatMarkersAndDetachesDuplicateCopies() {
        helper.createDatabase(dbName, 2).use { db ->
            db.execSQL("INSERT INTO vehicle (id, name, type, tankCapacityL, startOdometerKm, archived) VALUES (1, 'Bike', 'MOTORBIKE', 14.0, 100.0, 0)")
            fun cost(id: Int, date: Long, every: Int?, origin: Int?) = db.execSQL(
                "INSERT INTO cost (id, vehicleId, date, categoryId, title, amount, odometerKm, note, repeatEveryMonths, repeatOriginId) " +
                    "VALUES ($id, 1, $date, 1, NULL, 10.0, NULL, NULL, ${every ?: "NULL"}, ${origin ?: "NULL"})",
            )
            cost(1, day(2026, 1, 5), 1, null)  // origin with copies
            cost(2, day(2026, 2, 5), null, 1)
            cost(3, day(2026, 3, 5), null, 1)
            cost(4, day(2026, 3, 5), null, 1)  // duplicate of 3
            cost(5, day(2026, 4, 1), 12, null) // origin without copies
            cost(6, day(2026, 4, 2), null, null) // plain cost
        }
        helper.runMigrationsAndValidate(dbName, 3, true, AppDatabase.MIGRATION_2_3).use { db ->
            db.query("SELECT id, repeatOriginId, repeatGeneratedThrough FROM cost ORDER BY id").use { c ->
                val rows = mutableMapOf<Int, Pair<Long?, Long?>>()
                while (c.moveToNext()) {
                    rows[c.getInt(0)] = (if (c.isNull(1)) null else c.getLong(1)) to (if (c.isNull(2)) null else c.getLong(2))
                }
                assertThat(rows[1]).isEqualTo(null to day(2026, 3, 5))
                assertThat(rows[2]).isEqualTo(1L to null)
                assertThat(rows[3]).isEqualTo(1L to null)
                assertThat(rows[4]).isEqualTo(null to null) // kept as a plain cost, amount not lost
                assertThat(rows[5]).isEqualTo(null to day(2026, 4, 1))
                assertThat(rows[6]).isEqualTo(null to null)
            }
        }
    }

    @Test
    fun migrateFrom1ToCurrentOpensWithRoom(): Unit = runBlocking {
        helper.createDatabase(dbName, 1).use { db ->
            db.execSQL("INSERT INTO vehicle (id, name, type, tankCapacityL, startOdometerKm, archived) VALUES (1, 'Bike', 'MOTORBIKE', 14.0, 100.0, 0)")
        }
        val room = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java, dbName)
            .addMigrations(*AppDatabase.MIGRATIONS)
            .build()
        try {
            assertThat(room.vehicles().getAll().single().name).isEqualTo("Bike")
        } finally {
            room.close()
        }
    }
}
