package app.fueltracker.ui.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.fueltracker.FuelioFixtures
import app.fueltracker.core.model.Reminder
import app.fueltracker.core.model.ReminderKind
import app.fueltracker.core.model.Vehicle
import app.fueltracker.core.model.VehicleType
import app.fueltracker.data.AppDatabase
import app.fueltracker.data.DistanceUnit
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import app.fueltracker.ui.home.HomeViewModel
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import app.fueltracker.testing.TestViewModels
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ImportViewModelTest {
    private val vms = TestViewModels()
    private lateinit var db: AppDatabase
    private lateinit var prefs: Prefs
    private lateinit var repo: Repository

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = AppDatabase.inMemory(ctx)
        prefs = Prefs(ctx, "prefs-${UUID.randomUUID()}")
        repo = Repository(db, prefs)
    }

    @After
    fun tearDown() {
        vms.clear() // before closing the database: cancels the view models' flows
        db.close()
        Dispatchers.resetMain()
    }

    private val sample get() = FuelioFixtures.text("sample.csv")

    private fun newVm() = vms.own(ImportViewModel(repo, prefs))

    private fun file(text: String, name: String = "sample.csv") = ImportFile(name) { text }

    private suspend fun preview(vararg texts: String): Pair<ImportViewModel, ImportState.Preview> {
        val vm = newVm()
        vm.load(texts.mapIndexed { i, t -> file(t, "file$i.csv") })
        return vm to (vm.state.value as ImportState.Preview)
    }

    @Test
    fun startsIdle() {
        assertThat(newVm().state.value).isEqualTo(ImportState.Idle)
    }

    @Test
    fun sampleGivesPreviewWithSummary(): Unit = runBlocking {
        val (_, p) = preview(sample)
        val item = p.items.single()
        assertThat(p.plans).hasSize(1)
        val s = p.plans.single().summary
        assertThat(s.fillUps).isEqualTo(6)
        assertThat(s.costs).isEqualTo(4)
        assertThat(s.categories).isEqualTo(3)
        assertThat(s.duplicatesSkipped).isEqualTo(0)
        assertThat(s.totalKm).isEqualTo(1600.0)
        assertThat(item.vehicleName).isEqualTo("Sample bike")
        assertThat(item.summaryText).isEqualTo("6 fill-ups, 4 costs, Jan 2026 – Mar 2026")
        assertThat(item.duplicatesText).isNull()
        assertThat(item.warnings).isEmpty()
        assertThat(item.existingVehicleId).isNull()
    }

    @Test
    fun confirmImportsRowsAndEndsDone(): Unit = runBlocking {
        val (vm, _) = preview(sample)
        vm.confirm()
        val done = vm.state.value as ImportState.Done
        assertThat(repo.fillUps(done.vehicleId).first()).hasSize(6)
        assertThat(repo.costs(done.vehicleId).first()).hasSize(4)
        assertThat(repo.reminders(done.vehicleId).first().map { it.kind })
            .containsExactly(ReminderKind.OIL_CHANGE, ReminderKind.SERVICE)
    }

    @Test
    fun reimportShowsNothingNewAndAddsNothing(): Unit = runBlocking {
        val (first, _) = preview(sample)
        first.confirm()
        val vid = (first.state.value as ImportState.Done).vehicleId

        val (vm, p) = preview(sample)
        val item = p.items.single()
        assertThat(item.existingVehicleId).isEqualTo(vid)
        assertThat(item.duplicatesText).isEqualTo("0 new, 10 duplicates skipped")
        vm.confirm()
        assertThat((vm.state.value as ImportState.Done).vehicleId).isEqualTo(vid)
        assertThat(repo.vehicles().first()).hasSize(1)
        assertThat(repo.fillUps(vid).first()).hasSize(6)
        assertThat(repo.costs(vid).first()).hasSize(4)
    }

    @Test
    fun importAfterLocalEntriesKeepsThem(): Unit = runBlocking {
        val (first, _) = preview(sample)
        first.confirm()
        val vid = (first.state.value as ImportState.Done).vehicleId
        val local = repo.fillUps(vid).first().first().copy(id = 0, odometerKm = 2900.0, time = java.time.LocalDateTime.of(2026, 4, 2, 9, 0))
        repo.saveFillUp(local)
        val (vm, _) = preview(sample)
        vm.confirm()
        assertThat(repo.fillUps(vid).first()).hasSize(7)
    }

    @Test
    fun nonFuelioFileIsAnError(): Unit = runBlocking {
        val vm = newVm()
        vm.load(listOf(file("date,amount\n2026-01-01,5\n", "bank.csv")))
        assertThat(vm.state.value).isEqualTo(ImportState.Error("This doesn't look like a Fuelio CSV export"))
    }

    @Test
    fun unreadableFileIsAnError(): Unit = runBlocking {
        val vm = newVm()
        vm.load(listOf(ImportFile("gone.csv") { throw java.io.IOException("gone") }))
        assertThat(vm.state.value).isEqualTo(ImportState.Error("Couldn't read gone.csv"))
    }

    @Test
    fun warningsAreListed(): Unit = runBlocking {
        val (_, p) = preview(sample + "\"## Tyres\"\n\"Size\"\n\"17\"\n")
        assertThat(p.items.single().warnings).containsExactly("Skipped unknown section \"Tyres\"")
    }

    @Test
    fun startOdometerPrefilledZeroAndSaved(): Unit = runBlocking {
        val (vm, p) = preview(sample)
        assertThat(p.items.single().startOdometer).isEqualTo("0")
        vm.onStartOdometer(0, "2500")
        vm.confirm()
        val vid = (vm.state.value as ImportState.Done).vehicleId
        assertThat(repo.vehicles().first().single { it.id == vid }.startOdometerKm).isEqualTo(2500.0)
    }

    @Test
    fun startOdometerDefaultZeroIsSaved(): Unit = runBlocking {
        val (vm, _) = preview(sample)
        vm.confirm()
        val vid = (vm.state.value as ImportState.Done).vehicleId
        assertThat(repo.vehicles().first().single { it.id == vid }.startOdometerKm).isEqualTo(0.0)
    }

    @Test
    fun startOdometerPrefilledFromExistingVehicle(): Unit = runBlocking {
        repo.saveVehicle(Vehicle(0, "sample BIKE ", VehicleType.MOTORBIKE, 12.0, 750.0))
        val (_, p) = preview(sample)
        assertThat(p.items.single().startOdometer).isEqualTo("750")
    }

    @Test
    fun invalidStartOdometerBlocksImport(): Unit = runBlocking {
        val (vm, _) = preview(sample)
        vm.onStartOdometer(0, "-5")
        vm.confirm()
        val p = vm.state.value as ImportState.Preview
        assertThat(p.invalidIndex).isEqualTo(0)
        assertThat(repo.vehicles().first()).isEmpty()
    }

    @Test
    fun oilChangeOptionCheckedAndApplied(): Unit = runBlocking {
        val (vm, p) = preview(sample)
        val item = p.items.single()
        assertThat(item.oilChangeText).isEqualTo("Set oil change reminder from last oil change (1,100 km, 10 Jan 2026)")
        assertThat(item.setOilChange).isTrue()
        vm.confirm()
        val vid = (vm.state.value as ImportState.Done).vehicleId
        val oil = repo.reminders(vid).first().single { it.kind == ReminderKind.OIL_CHANGE }
        assertThat(oil.lastDoneOdometerKm).isEqualTo(1100.0)
        assertThat(oil.lastDoneDate).isEqualTo(LocalDate.of(2026, 1, 10))
    }

    @Test
    fun oilChangeOptionClearsSentFlagsOnExistingReminder(): Unit = runBlocking {
        val vid = repo.saveVehicle(Vehicle(0, "Sample bike", VehicleType.MOTORBIKE, 12.0, 0.0))
        repo.saveReminder(Reminder(0, vid, ReminderKind.OIL_CHANGE, "Oil change", 2000.0, null, 100.0, LocalDate.of(2025, 1, 1), notifiedSoon = true, notifiedDue = true))
        val (vm, _) = preview(sample)
        vm.confirm()
        val oil = repo.reminders(vid).first().single { it.kind == ReminderKind.OIL_CHANGE }
        assertThat(oil.lastDoneOdometerKm).isEqualTo(1100.0)
        assertThat(oil.lastDoneDate).isEqualTo(LocalDate.of(2026, 1, 10))
        assertThat(oil.intervalKm).isEqualTo(2000.0)
        assertThat(oil.notifiedSoon).isFalse()
        assertThat(oil.notifiedDue).isFalse()
        assertThat(repo.reminders(vid).first().map { it.kind }).containsExactly(ReminderKind.OIL_CHANGE, ReminderKind.SERVICE)
    }

    @Test
    fun oilChangeOptionUncheckedLeavesReminder(): Unit = runBlocking {
        val (vm, _) = preview(sample)
        vm.onSetOilChange(0, false)
        vm.confirm()
        val vid = (vm.state.value as ImportState.Done).vehicleId
        val oil = repo.reminders(vid).first().single { it.kind == ReminderKind.OIL_CHANGE }
        assertThat(oil.lastDoneOdometerKm).isNull()
        assertThat(oil.lastDoneDate).isNull()
    }

    @Test
    fun oilChangeOptionHiddenWithoutOilChange(): Unit = runBlocking {
        val noOil = sample.replace("\"Oil change\",\"2026-01-10 09:00\"", "\"Chain lube\",\"2026-01-10 09:00\"")
        val (_, p) = preview(noOil)
        assertThat(p.items.single().oilChangeText).isNull()
    }

    @Test
    fun oilChangeTextFollowsDistanceUnit(): Unit = runBlocking {
        prefs.setDistanceUnit(DistanceUnit.MI)
        val (_, p) = preview(sample)
        assertThat(p.items.single().oilChangeText).isEqualTo("Set oil change reminder from last oil change (684 mi, 10 Jan 2026)")
    }

    @Test
    fun severalFilesGiveOneCardEachAndMatchByName(): Unit = runBlocking {
        val existing = repo.saveVehicle(Vehicle(0, "Old car", VehicleType.CAR, 40.0, 0.0))
        repo.saveVehicle(Vehicle(0, "Second bike", VehicleType.MOTORBIKE, 10.0, 0.0, archived = true))
        val second = sample.replace("\"Sample bike\"", "\"Second bike\"")
        val third = sample.replace("\"Sample bike\"", "\" old CAR\"")
        val (vm, p) = preview(sample, second, third)
        assertThat(p.items.map { it.vehicleName }).containsExactly("Sample bike", "Second bike", "old CAR").inOrder()
        // An archived vehicle with the same name is not matched: a new one is made.
        assertThat(p.items.map { it.existingVehicleId }).containsExactly(null, null, existing).inOrder()
        vm.confirm()
        val vehicles = repo.vehicles().first()
        assertThat(vehicles).hasSize(4)
        val active = vehicles.filter { !it.archived }
        assertThat(active.map { it.name }).containsExactly("Sample bike", "Second bike", "Old car")
        active.forEach { v -> assertThat(repo.fillUps(v.id).first()).hasSize(6) }
        active.filter { it.id != existing }.forEach { v ->
            assertThat(repo.reminders(v.id).first().map { it.kind }).containsExactly(ReminderKind.OIL_CHANGE, ReminderKind.SERVICE)
        }
    }

    @Test
    fun firstImportSelectsAndTracksVehicle(): Unit = runBlocking {
        val (vm, _) = preview(sample)
        vm.confirm()
        val vid = (vm.state.value as ImportState.Done).vehicleId
        val p = prefs.data.first()
        assertThat(p.selectedVehicleId).isEqualTo(vid)
        assertThat(p.trackedVehicleId).isEqualTo(vid)
    }

    @Test
    fun importKeepsExistingSelection(): Unit = runBlocking {
        val mine = repo.saveVehicle(Vehicle(0, "Mine", VehicleType.MOTORBIKE, 12.0, 0.0))
        prefs.setSelectedVehicleId(mine)
        prefs.setTrackedVehicleId(mine)
        val (vm, _) = preview(sample)
        vm.confirm()
        val p = prefs.data.first()
        assertThat(p.selectedVehicleId).isEqualTo(mine)
        assertThat(p.trackedVehicleId).isEqualTo(mine)
    }

    @Test
    fun confirmTwiceAtOnceImportsOnce(): Unit = runBlocking {
        val (vm, _) = preview(sample)
        listOf(async { vm.confirm() }, async { vm.confirm() }).awaitAll()
        vm.confirm()
        assertThat(repo.vehicles().first()).hasSize(1)
        assertThat(repo.fillUps(repo.vehicles().first().single().id).first()).hasSize(6)
    }

    @Test
    fun unknownCategoryIsNotDuplicatedOnReimport(): Unit = runBlocking {
        val orphan = sample.replace("\"Misc\",\"2026-02-10 10:00\",\"\",\"2\"", "\"Misc\",\"2026-02-10 10:00\",\"\",\"77\"")
        val (first, p1) = preview(orphan)
        assertThat(p1.items.single().warnings.single()).contains("unknown category 77")
        first.confirm()
        val vid = (first.state.value as ImportState.Done).vehicleId
        val (again, p2) = preview(orphan)
        assertThat(p2.items.single().duplicatesText).isEqualTo("0 new, 10 duplicates skipped")
        again.confirm()
        assertThat(repo.costs(vid).first()).hasSize(4)
    }

    @Test
    fun ownerCsvFullImport(): Unit = runBlocking {
        val owner = FuelioFixtures.file("owner.csv")
        assumeTrue("owner.csv not available", owner != null && owner.exists())
        repo.seedDefaults()
        val text = owner!!.readText()
        val (vm, p) = preview(text)
        val item = p.items.single()
        assertThat(p.plans.single().summary.fillUps).isEqualTo(48)
        assertThat(p.plans.single().summary.costs).isEqualTo(12)
        assertThat(item.oilChangeText).isEqualTo("Set oil change reminder from last oil change (16,700 km, 17 Oct 2026)")
        assertThat(item.setOilChange).isTrue()
        vm.confirm()
        val vid = (vm.state.value as ImportState.Done).vehicleId
        assertThat(repo.fillUps(vid).first()).hasSize(48)
        assertThat(repo.costs(vid).first()).hasSize(12)
        val oil = repo.reminders(vid).first().single { it.kind == ReminderKind.OIL_CHANGE }
        assertThat(oil.lastDoneOdometerKm).isEqualTo(16700.0)
        assertThat(oil.lastDoneDate).isEqualTo(LocalDate.of(2026, 10, 17))

        val (again, p2) = preview(text)
        assertThat(p2.plans.single().summary.fillUps).isEqualTo(0)
        assertThat(p2.plans.single().summary.costs).isEqualTo(0)
        again.confirm()
        assertThat(repo.fillUps(vid).first()).hasSize(48)
        assertThat(repo.costs(vid).first()).hasSize(12)

        val clock = Clock.fixed(LocalDate.of(2026, 12, 17).atStartOfDay().toInstant(ZoneOffset.UTC), ZoneOffset.UTC)
        val home = vms.own(HomeViewModel(repo, prefs, clock) { false })
        val ui = withTimeout(10_000) { home.ui.first { it.mileage != null } }
        assertThat(ui.mileage!!).isWithin(0.05).of(41.44)
        // Spec §8: with a starting odometer of 0 the catch-up costs count, giving 5.51 per km.
        assertThat(ui.costPerKm!!).isWithin(0.005).of(5.51)
    }

    @Test
    fun loadIsNotTiedToTheCallersScope(): Unit = runBlocking {
        val vm = newVm()
        val gate = java.util.concurrent.CountDownLatch(1)
        val caller = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Job() + Dispatchers.Unconfined)
        caller.launch { vm.startLoad(listOf(ImportFile("slow.csv") { gate.await(); sample })) }
        withTimeout(5_000) { vm.state.first { it == ImportState.Parsing } }
        caller.cancel() // e.g. the screen rotated away
        gate.countDown()
        val p = withTimeout(10_000) { vm.state.first { it is ImportState.Preview } } as ImportState.Preview
        assertThat(p.items.single().vehicleName).isEqualTo("Sample bike")
    }

    @Test
    fun importIsNotTiedToTheCallersScope(): Unit = runBlocking {
        val (vm, _) = preview(sample)
        val caller = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Job() + Dispatchers.Unconfined)
        caller.launch { vm.startImport() }
        caller.cancel()
        val done = withTimeout(10_000) { vm.state.first { it is ImportState.Done } } as ImportState.Done
        assertThat(repo.fillUps(done.vehicleId).first()).hasSize(6)
    }

    @Test
    fun parserExceptionGivesError(): Unit = runBlocking {
        val vm = vms.own(ImportViewModel(repo, prefs, parse = { throw IllegalStateException("boom") }))
        vm.load(listOf(file(sample)))
        assertThat(vm.state.value).isEqualTo(ImportState.Error("Couldn't read sample.csv as a Fuelio CSV export"))
    }

    @Test
    fun reimportWithSameOilChangeKeepsSentFlags(): Unit = runBlocking {
        val (first, _) = preview(sample)
        first.confirm()
        val vid = (first.state.value as ImportState.Done).vehicleId
        val oil = repo.reminders(vid).first().single { it.kind == ReminderKind.OIL_CHANGE }
        repo.saveReminder(oil.copy(intervalKm = 1000.0, notifiedSoon = true, snoozedUntil = LocalDate.of(2026, 12, 25)))
        val (again, p) = preview(sample)
        assertThat(p.items.single().setOilChange).isTrue()
        again.confirm()
        val after = repo.reminders(vid).first().single { it.kind == ReminderKind.OIL_CHANGE }
        assertThat(after.notifiedSoon).isTrue()
        assertThat(after.snoozedUntil).isEqualTo(LocalDate.of(2026, 12, 25))
    }

    @Test
    fun pickerAcceptsMislabelledCsv() {
        assertThat(IMPORT_MIME_TYPES.toList())
            .containsAtLeast("text/*", "text/csv", "text/comma-separated-values", "application/octet-stream")
    }
}
