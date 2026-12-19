package app.fueltracker.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.fueltracker.core.io.FuelioCsv
import app.fueltracker.core.io.ImportMerge
import app.fueltracker.core.model.Cost
import app.fueltracker.core.model.CostCategory
import app.fueltracker.core.model.FillUp
import app.fueltracker.core.model.Reminder
import app.fueltracker.core.model.ReminderKind
import app.fueltracker.core.model.Ride
import app.fueltracker.core.model.TrackingPeriod
import app.fueltracker.core.model.Vehicle
import app.fueltracker.core.model.VehicleType
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class RepositoryTest {
    private lateinit var db: AppDatabase
    private lateinit var prefs: Prefs
    private lateinit var repo: Repository

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = AppDatabase.inMemory(ctx)
        prefs = Prefs(ctx, "prefs-${UUID.randomUUID()}")
        repo = Repository(db, prefs)
    }

    @After
    fun tearDown() = db.close()

    private val vehicle = Vehicle(0, "Bike", VehicleType.MOTORBIKE, 14.0, 1000.0)

    private fun fillUp(vid: Long, odo: Double, time: LocalDateTime = LocalDateTime.of(2024, 1, 1, 10, 0)) =
        FillUp(0, vid, time, odo, 10.0, 2.0, 20.0, true, false, "Shell", "n")

    @Test
    fun savesAndReadsBackEveryType(): Unit = runBlocking {
        val vid = repo.saveVehicle(vehicle)
        assertThat(vid).isGreaterThan(0)
        assertThat(repo.vehicles().first()).containsExactly(vehicle.copy(id = vid))

        val f = fillUp(vid, 1100.0)
        val fid = repo.saveFillUp(f)
        assertThat(repo.fillUps(vid).first()).containsExactly(f.copy(id = fid))

        val cid = repo.saveCategory(CostCategory(0, "Fancy", false, ReminderKind.SERVICE))
        assertThat(repo.categories().first()).containsExactly(CostCategory(cid, "Fancy", false, ReminderKind.SERVICE))

        val c = Cost(0, vid, LocalDate.of(2024, 2, 3), cid, "t", 55.5, 1200.0, "x", 6, null)
        val coid = repo.saveCost(c)
        assertThat(repo.costs(vid).first()).containsExactly(c.copy(id = coid))

        val r = Reminder(0, vid, ReminderKind.CUSTOM, "Chain", 500.0, 2, 900.0, LocalDate.of(2024, 1, 5),
            snoozedUntil = LocalDate.of(2024, 3, 1), notifiedSoon = true)
        val rid = repo.saveReminder(r)
        assertThat(repo.reminders(vid).first()).containsExactly(r.copy(id = rid))

        val ride = Ride(0, vid, Instant.ofEpochMilli(1_700_000_000_000), Instant.ofEpochMilli(1_700_000_900_000), 12.5, true, false)
        val rideId = repo.saveRide(ride)
        assertThat(repo.rides(vid).first()).containsExactly(ride.copy(id = rideId))

        val tp = TrackingPeriod(Instant.ofEpochMilli(1000), null)
        repo.saveTrackingPeriod(tp)
        assertThat(repo.trackingPeriods().first()).containsExactly(tp)
    }

    @Test
    fun saveUpdatesWhenIdNonZero(): Unit = runBlocking {
        val vid = repo.saveVehicle(vehicle)
        assertThat(repo.saveVehicle(vehicle.copy(id = vid, name = "Renamed"))).isEqualTo(vid)
        assertThat(repo.vehicles().first().map { it.name }).containsExactly("Renamed")
    }

    @Test
    fun flowsAreSorted(): Unit = runBlocking {
        val vid = repo.saveVehicle(vehicle)
        repo.saveVehicle(vehicle.copy(name = "Alpha"))
        assertThat(repo.vehicles().first().map { it.name }).containsExactly("Alpha", "Bike").inOrder()
        repo.saveFillUp(fillUp(vid, 1.0, LocalDateTime.of(2024, 1, 1, 0, 0)))
        repo.saveFillUp(fillUp(vid, 2.0, LocalDateTime.of(2024, 3, 1, 0, 0)))
        assertThat(repo.fillUps(vid).first().map { it.odometerKm }).containsExactly(2.0, 1.0).inOrder()
        val cat = repo.saveCategory(CostCategory(0, "C"))
        repo.saveCost(Cost(0, vid, LocalDate.of(2024, 1, 1), cat, null, 1.0, null, null, null, null))
        repo.saveCost(Cost(0, vid, LocalDate.of(2024, 5, 1), cat, null, 2.0, null, null, null, null))
        assertThat(repo.costs(vid).first().map { it.amount }).containsExactly(2.0, 1.0).inOrder()
        repo.saveRide(Ride(0, vid, Instant.ofEpochSecond(10), Instant.ofEpochSecond(20), 1.0, true, true))
        repo.saveRide(Ride(0, vid, Instant.ofEpochSecond(100), Instant.ofEpochSecond(200), 2.0, true, true))
        assertThat(repo.rides(vid).first().map { it.km }).containsExactly(2.0, 1.0).inOrder()
    }

    @Test
    fun deleteByIdAndVehicleCascades(): Unit = runBlocking {
        val vid = repo.saveVehicle(vehicle)
        val other = repo.saveVehicle(vehicle.copy(name = "Other"))
        repo.saveFillUp(fillUp(vid, 1.0))
        repo.saveFillUp(fillUp(other, 1.0))
        val cat = repo.saveCategory(CostCategory(0, "C"))
        repo.saveCost(Cost(0, vid, LocalDate.of(2024, 1, 1), cat, null, 1.0, null, null, null, null))
        repo.saveReminder(Reminder(0, vid, ReminderKind.CUSTOM, "R", null, null, null, null))
        repo.saveRide(Ride(0, vid, Instant.ofEpochSecond(1), Instant.ofEpochSecond(2), 1.0, true, true))

        repo.deleteVehicle(vid)

        assertThat(repo.vehicles().first().map { it.id }).containsExactly(other)
        assertThat(repo.fillUps(vid).first()).isEmpty()
        assertThat(repo.costs(vid).first()).isEmpty()
        assertThat(repo.reminders(vid).first()).isEmpty()
        assertThat(repo.rides(vid).first()).isEmpty()
        assertThat(repo.fillUps(other).first()).hasSize(1)
        assertThat(repo.categories().first()).hasSize(1)
    }

    @Test
    fun deleteFillUpCostReminderRideCategory(): Unit = runBlocking {
        val vid = repo.saveVehicle(vehicle)
        val fid = repo.saveFillUp(fillUp(vid, 1.0))
        val cat = repo.saveCategory(CostCategory(0, "C"))
        val coid = repo.saveCost(Cost(0, vid, LocalDate.of(2024, 1, 1), cat, null, 1.0, null, null, null, null))
        val rid = repo.saveReminder(Reminder(0, vid, ReminderKind.CUSTOM, "R", null, null, null, null))
        val rideId = repo.saveRide(Ride(0, vid, Instant.ofEpochSecond(1), Instant.ofEpochSecond(2), 1.0, true, true))
        repo.deleteFillUp(fid); repo.deleteCost(coid); repo.deleteReminder(rid); repo.deleteRide(rideId)
        assertThat(repo.fillUps(vid).first()).isEmpty()
        assertThat(repo.costs(vid).first()).isEmpty()
        assertThat(repo.reminders(vid).first()).isEmpty()
        assertThat(repo.rides(vid).first()).isEmpty()
    }

    @Test
    fun seedDefaultsRunsOnceInOrder(): Unit = runBlocking {
        repo.seedDefaults()
        val cats = repo.categories().first()
        assertThat(cats.map { it.name }).containsExactly(
            "Oil change", "Service", "Repair", "Parts", "Insurance", "Tax and registration",
            "Parking", "Tolls", "Washing", "Accessories", "Other",
        ).inOrder()
        assertThat(cats.first { it.name == "Oil change" }.reminderKind).isEqualTo(ReminderKind.OIL_CHANGE)
        assertThat(cats.first { it.name == "Service" }.reminderKind).isEqualTo(ReminderKind.SERVICE)
        assertThat(cats.first { it.name == "Repair" }.reminderKind).isNull()
        repo.seedDefaults()
        assertThat(repo.categories().first()).hasSize(11)
    }

    @Test
    fun seedDefaultsLeavesNonEmptyAlone(): Unit = runBlocking {
        repo.saveCategory(CostCategory(0, "Mine"))
        repo.seedDefaults()
        assertThat(repo.categories().first().map { it.name }).containsExactly("Mine")
    }

    @Test
    fun ensureBuiltInRemindersAddsOnlyMissing(): Unit = runBlocking {
        val vid = repo.saveVehicle(vehicle)
        repo.ensureBuiltInReminders(vid)
        repo.ensureBuiltInReminders(vid)
        val rs = repo.reminders(vid).first()
        assertThat(rs).hasSize(2)
        val oil = rs.first { it.kind == ReminderKind.OIL_CHANGE }
        assertThat(oil.name).isEqualTo("Oil change")
        assertThat(oil.intervalKm).isNull(); assertThat(oil.intervalMonths).isNull()
        assertThat(oil.lastDoneOdometerKm).isNull(); assertThat(oil.lastDoneDate).isNull()
        val svc = rs.first { it.kind == ReminderKind.SERVICE }
        assertThat(svc.name).isEqualTo("Service")
        assertThat(svc.intervalKm).isEqualTo(3000.0)
        assertThat(svc.intervalMonths).isEqualTo(3)
    }

    private fun importFixture() = FuelioCsv.parse(sampleText()).vehicles.single()

    private fun sampleText() = javaClass.getResource("/fuelio/sample.csv")?.readText()
        ?: File("../core/src/test/resources/fuelio/sample.csv").readText()

    @Test
    fun applyImportInsertsAndTwiceAddsNothing(): Unit = runBlocking {
        val imported = importFixture()
        val plan = ImportMerge.plan(imported, emptyList(), emptyList(), repo.categories().first(), emptyList())
        val vid = repo.applyImport(plan)
        val fills = repo.fillUps(vid).first()
        assertThat(fills).hasSize(plan.newFillUps.size)
        assertThat(fills).isNotEmpty()
        assertThat(repo.costs(vid).first()).hasSize(plan.newCosts.size)
        assertThat(repo.reminders(vid).first().map { it.kind })
            .containsExactly(ReminderKind.OIL_CHANGE, ReminderKind.SERVICE)

        val plan2 = ImportMerge.plan(imported, fills, repo.costs(vid).first(), repo.categories().first(), emptyList())
        assertThat(plan2.newFillUps).isEmpty()
        assertThat(plan2.newCosts).isEmpty()
        assertThat(repo.applyImport(plan2)).isEqualTo(vid)
        assertThat(repo.vehicles().first()).hasSize(1)
        assertThat(repo.fillUps(vid).first()).hasSize(fills.size)
        assertThat(repo.reminders(vid).first()).hasSize(2)
    }

    @Test
    fun applyImportReusesVehicleByNameCaseInsensitive(): Unit = runBlocking {
        val imported = importFixture()
        val existing = repo.saveVehicle(vehicle.copy(name = "  " + imported.vehicle.name.uppercase() + " "))
        val plan = ImportMerge.plan(imported, emptyList(), emptyList(), emptyList(), emptyList())
        assertThat(repo.applyImport(plan)).isEqualTo(existing)
        assertThat(repo.vehicles().first()).hasSize(1)
        assertThat(repo.fillUps(existing).first()).hasSize(plan.newFillUps.size)
    }

    @Test
    fun applyImportCostsFallBackToOtherCategory(): Unit = runBlocking {
        val imported = importFixture()
        val orphan = imported.costs.first().copy(categoryId = 9999)
        val plan = ImportMerge.plan(imported.copy(costs = listOf(orphan), categories = emptyList(), sourceCategoryIds = emptyMap()),
            emptyList(), emptyList(), emptyList(), emptyList())
        val vid = repo.applyImport(plan)
        val cats = repo.categories().first()
        val other = cats.single { it.name == "Other" }
        assertThat(repo.costs(vid).first().single().categoryId).isEqualTo(other.id)
    }

    @Test
    fun applyImportOwnerCsv(): Unit = runBlocking {
        val text = javaClass.getResource("/fuelio/owner.csv")?.readText()
            ?: File("../core/src/test/resources/fuelio/owner.csv").takeIf { it.exists() }?.readText()
        assumeTrue("owner.csv not available", text != null)
        repo.seedDefaults()
        val imported = FuelioCsv.parse(text!!).vehicles.single()
        val plan = ImportMerge.plan(imported, emptyList(), emptyList(), repo.categories().first(), emptyList())
        val vid = repo.applyImport(plan)
        assertThat(repo.fillUps(vid).first()).hasSize(48)
        assertThat(repo.costs(vid).first()).hasSize(12)
        assertThat(repo.reminders(vid).first().map { it.kind })
            .containsExactly(ReminderKind.OIL_CHANGE, ReminderKind.SERVICE)
        val replan = ImportMerge.plan(imported, repo.fillUps(vid).first(), repo.costs(vid).first(), repo.categories().first(), emptyList())
        repo.applyImport(replan)
        assertThat(repo.fillUps(vid).first()).hasSize(48)
        assertThat(repo.costs(vid).first()).hasSize(12)
    }

    @Test
    fun restoreAfterExportGivesEqualData(): Unit = runBlocking {
        repo.seedDefaults()
        val vid = repo.saveVehicle(vehicle)
        repo.ensureBuiltInReminders(vid)
        repo.saveFillUp(fillUp(vid, 1100.0))
        val cat = repo.categories().first().first()
        repo.saveCost(Cost(0, vid, LocalDate.of(2024, 2, 3), cat.id, "t", 5.0, null, null, null, null))
        repo.saveRide(Ride(0, vid, Instant.ofEpochSecond(1), Instant.ofEpochSecond(2), 1.0, true, true))
        repo.saveTrackingPeriod(TrackingPeriod(Instant.ofEpochSecond(5), Instant.ofEpochSecond(9)))
        prefs.setCurrency("EUR"); prefs.setSelectedVehicleId(vid); prefs.setRefuelAlertKm(250.0)

        val backup = repo.exportBackup()
        assertThat(backup.settings["currency"]).isEqualTo("EUR")
        assertThat(Instant.parse(backup.exportedAt)).isNotNull()

        // Change everything, then restore.
        repo.deleteVehicle(vid)
        repo.saveCategory(CostCategory(0, "Junk"))
        prefs.setCurrency("USD"); prefs.setSelectedVehicleId(null)
        repo.restoreBackup(backup)

        val again = repo.exportBackup()
        assertThat(again.copy(exportedAt = "")).isEqualTo(backup.copy(exportedAt = ""))
        assertThat(prefs.data.first().currency).isEqualTo("EUR")
        assertThat(prefs.data.first().selectedVehicleId).isEqualTo(vid)
        assertThat(prefs.data.first().refuelAlertKm).isEqualTo(250.0)
    }

    // --- Repeating costs (final review I1) ---

    private suspend fun origin(vid: Long, marker: LocalDate? = null): Long = repo.saveCost(
        Cost(0, vid, LocalDate.of(2026, 1, 10), repo.categories().first().first().id, null, 30.0, null, null, 1, null,
            repeatGeneratedThrough = marker),
    )

    @Test
    fun importedRepeatingCostsGetTheImportDayAsMarker(): Unit = runBlocking {
        repo.seedDefaults()
        val imported = importFixture()
        val repeating = imported.costs.first().copy(repeatEveryMonths = 12, date = LocalDate.of(2020, 1, 1))
        val plan = ImportMerge.plan(imported.copy(costs = listOf(repeating)), emptyList(), emptyList(), repo.categories().first(), emptyList())
        val vid = repo.applyImport(plan, today = LocalDate.of(2026, 12, 19))
        val saved = repo.costs(vid).first().single()
        assertThat(saved.repeatGeneratedThrough).isEqualTo(LocalDate.of(2026, 12, 19))
        repo.generateRepeats(vid, LocalDate.of(2026, 12, 19))
        assertThat(repo.costs(vid).first()).hasSize(1) // Fuelio already exported the past occurrences as rows
    }

    @Test
    fun generateRepeatsAdvancesTheMarkerAndIgnoresAnExistingSlot(): Unit = runBlocking {
        repo.seedDefaults()
        val vid = repo.saveVehicle(vehicle)
        val oid = origin(vid)
        val cat = repo.categories().first().first().id
        // A copy already in the Feb slot (e.g. written by another path): the unique index keeps it single.
        repo.saveCost(Cost(0, vid, LocalDate.of(2026, 2, 10), cat, null, 30.0, null, null, null, oid))
        repo.generateRepeats(vid, LocalDate.of(2026, 3, 15))
        val all = repo.costs(vid).first()
        assertThat(all.filter { it.repeatOriginId == oid }.map { it.date })
            .containsExactly(LocalDate.of(2026, 2, 10), LocalDate.of(2026, 3, 10))
        assertThat(all.single { it.id == oid }.repeatGeneratedThrough).isEqualTo(LocalDate.of(2026, 3, 10))
    }

    @Test
    fun movingACopyOntoASiblingsDateKeepsItAsAPlainCost(): Unit = runBlocking {
        repo.seedDefaults()
        val vid = repo.saveVehicle(vehicle)
        val oid = origin(vid)
        repo.generateRepeats(vid, LocalDate.of(2026, 3, 15))
        val (feb, mar) = repo.costs(vid).first().filter { it.repeatOriginId == oid }.sortedBy { it.date }
        repo.saveCost(feb.copy(date = mar.date))
        val moved = repo.costs(vid).first().single { it.id == feb.id }
        assertThat(moved.date).isEqualTo(mar.date)
        assertThat(moved.repeatOriginId).isNull()
        assertThat(moved.amount).isEqualTo(30.0)
    }

    @Test
    fun restoreDetachesDuplicateCopiesInsteadOfFailing(): Unit = runBlocking {
        repo.seedDefaults()
        val vid = repo.saveVehicle(vehicle)
        val oid = origin(vid)
        val cat = repo.categories().first().first().id
        val backup = repo.exportBackup()
        val dup = Cost(50, vid, LocalDate.of(2026, 2, 10), cat, null, 30.0, null, null, null, oid)
        repo.restoreDatabase(backup.copy(costs = backup.costs + dup + dup.copy(id = 51)))
        val costs = repo.costs(vid).first()
        assertThat(costs).hasSize(3)
        assertThat(costs.single { it.id == 50L }.repeatOriginId).isEqualTo(oid)
        assertThat(costs.single { it.id == 51L }.repeatOriginId).isNull()
    }
}
