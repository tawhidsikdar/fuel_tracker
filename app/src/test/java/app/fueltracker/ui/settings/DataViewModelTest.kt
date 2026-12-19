package app.fueltracker.ui.settings

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import app.fueltracker.core.io.Backup
import app.fueltracker.core.model.FillUp
import app.fueltracker.core.model.TrackingPeriod
import app.fueltracker.core.model.Vehicle
import app.fueltracker.core.model.VehicleType
import app.fueltracker.data.AppDatabase
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.runBlocking
import app.fueltracker.testing.TestViewModels
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.UUID

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class DataViewModelTest {
    private val vms = TestViewModels()
    private lateinit var db: AppDatabase
    private lateinit var prefs: Prefs
    private lateinit var repo: Repository
    private val files = HashMap<String, String>()
    private val restoredTracking = mutableListOf<Boolean>()
    private val clock = Clock.fixed(Instant.parse("2026-12-17T10:00:00Z"), ZoneOffset.UTC)

    private val docs = object : DocumentStore {
        override suspend fun write(uri: Uri, text: String) { files[uri.toString()] = text }
        override suspend fun read(uri: Uri): String = files[uri.toString()] ?: throw java.io.FileNotFoundException(uri.toString())
    }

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

    private fun vm() = vms.own(DataViewModel(repo, prefs, docs, clock) { restoredTracking += it })

    private fun uri(name: String) = Uri.parse("content://test/$name")

    private suspend fun bike(): Long {
        val id = repo.saveVehicle(Vehicle(0, "Bike", VehicleType.MOTORBIKE, 12.0, 0.0))
        prefs.setSelectedVehicleId(id)
        repo.saveFillUp(FillUp(0, id, LocalDateTime.of(2026, 1, 5, 8, 0), 1000.0, 10.0, 120.0, 1200.0, true, false, null, null))
        return id
    }

    @Test
    fun fileNamesCarryTheDate() {
        val vm = vm()
        assertThat(vm.fillUpsFileName()).isEqualTo("fuel-tracker-fillups-2026-12-17.csv")
        assertThat(vm.costsFileName()).isEqualTo("fuel-tracker-costs-2026-12-17.csv")
        assertThat(vm.backupFileName()).isEqualTo("fuel-tracker-backup-2026-12-17.json")
    }

    @Test
    fun exportsTheActiveVehiclesCsv(): Unit = runBlocking {
        bike()
        val vm = vm()
        vm.exportFillUps(uri("f.csv")).join()
        vm.exportCosts(uri("c.csv")).join()
        assertThat(files["content://test/f.csv"]).startsWith("date,odometer_km,litres")
        assertThat(files["content://test/f.csv"]).contains("2026-01-05 08:00,1000,10,120,1200,true,false,,")
        assertThat(files["content://test/c.csv"]).isEqualTo("date,category,amount,odometer_km,note,repeat_every_months\n")
        assertThat(vm.message.value).isEqualTo("Costs exported")
    }

    @Test
    fun backupThenRestoreReplacesData(): Unit = runBlocking {
        val id = bike()
        val vm = vm()
        vm.backup(uri("b.json")).join()
        assertThat(vm.message.value).isEqualTo("Backup saved")
        repo.saveVehicle(Vehicle(0, "Extra", VehicleType.CAR, 40.0, 0.0))
        vm.restore(uri("b.json")).join()
        assertThat(vm.message.value).isEqualTo("Backup restored")
        assertThat(repo.vehicles().first().map { it.name }).containsExactly("Bike")
        assertThat(repo.fillUps(id).first()).hasSize(1)
        assertThat(restoredTracking).containsExactly(false)
    }

    @Test
    fun restoreClosesOpenTrackingPeriodAtBackupTime(): Unit = runBlocking {
        bike()
        prefs.setTrackingEnabled(true)
        repo.saveTrackingPeriod(TrackingPeriod(Instant.parse("2026-12-01T00:00:00Z"), null))
        val data = repo.exportBackup().copy(exportedAt = "2026-12-10T00:00:00Z")
        files["content://test/b.json"] = Backup.encode(data)
        vm().restore(uri("b.json")).join()
        assertThat(repo.trackingPeriods().first().single().end).isEqualTo(Instant.parse("2026-12-10T00:00:00Z"))
        assertThat(restoredTracking).containsExactly(true)
    }

    @Test
    fun newerBackupIsRefusedAndNothingChanges(): Unit = runBlocking {
        bike()
        files["content://test/new.json"] = """{"version":99,"something":"else"}"""
        val vm = vm()
        vm.restore(uri("new.json")).join()
        assertThat(vm.message.value).isEqualTo("Backup is from a newer app version")
        assertThat(repo.vehicles().first()).hasSize(1)
        assertThat(restoredTracking).isEmpty()
    }

    @Test
    fun corruptBackupGivesFriendlyError(): Unit = runBlocking {
        bike()
        files["content://test/bad.json"] = "{not json"
        val vm = vm()
        vm.restore(uri("bad.json")).join()
        assertThat(vm.message.value).isEqualTo("This file isn't a Fuel Tracker backup")
        files["content://test/wrong.json"] = """{"version":1}"""
        vm.restore(uri("wrong.json")).join()
        assertThat(vm.message.value).isEqualTo("This file isn't a Fuel Tracker backup")
        assertThat(repo.vehicles().first()).hasSize(1)
    }

    @Test
    fun unreadableFileGivesError(): Unit = runBlocking {
        val vm = vm()
        vm.restore(uri("missing.json")).join()
        assertThat(vm.message.value).isEqualTo("Couldn't read the file")
    }

    @Test
    fun badDateInBackupGivesFriendlyError(): Unit = runBlocking {
        val id = bike()
        val good = Backup.encode(repo.exportBackup())
        files["content://test/date.json"] = good.replace("2026-01-05T08:00", "not-a-date")
        assertThat(files["content://test/date.json"]).contains("not-a-date")
        val vm = vm()
        vm.restore(uri("date.json")).join()
        assertThat(vm.message.value).isEqualTo("This file isn't a Fuel Tracker backup")
        assertThat(repo.fillUps(id).first()).hasSize(1)
    }

    @Test
    fun providerRejectingTheWriteGivesFriendlyError(): Unit = runBlocking {
        bike()
        val failing = object : DocumentStore {
            override suspend fun write(uri: Uri, text: String) = throw IllegalArgumentException("Invalid mode: wt")
            override suspend fun read(uri: Uri): String = throw UnsupportedOperationException()
        }
        val vm = vms.own(DataViewModel(repo, prefs, failing, clock) { restoredTracking += it })
        vm.backup(uri("b.json")).join()
        assertThat(vm.message.value).isEqualTo("Couldn't save the file")
        vm.restore(uri("b.json")).join()
        assertThat(vm.message.value).isEqualTo("Couldn't read the file")
    }

    @Test
    fun restoreIsNotTiedToTheCallersScope(): Unit = runBlocking {
        bike()
        val vm = vm()
        vm.backup(uri("b.json")).join()
        repo.saveVehicle(Vehicle(0, "Extra", VehicleType.CAR, 40.0, 0.0))
        val caller = CoroutineScope(Job() + Dispatchers.Unconfined) // starts at once, then is cancelled
        caller.launch { vm.restore(uri("b.json")) }
        caller.cancel()
        val final = withTimeout(10_000) { vm.message.first { it != null && it != "Backup saved" } }
        assertThat(final).isEqualTo("Backup restored")
        assertThat(repo.vehicles().first().map { it.name }).containsExactly("Bike")
        assertThat(restoredTracking).containsExactly(false)
    }

    @Test
    fun settingsFailureAfterDataRestoredIsReportedAccurately(): Unit = runBlocking {
        bike()
        val vm = vms.own(DataViewModel(repo, prefs, docs, clock, restoreSettings = { throw java.io.IOException("disk full") }) {
            restoredTracking += it
        })
        vm.backup(uri("b.json")).join()
        repo.saveVehicle(Vehicle(0, "Extra", VehicleType.CAR, 40.0, 0.0))
        vm.restore(uri("b.json")).join()
        assertThat(vm.message.value).isEqualTo("Data restored, but settings could not be restored")
        assertThat(repo.vehicles().first().map { it.name }).containsExactly("Bike")
        assertThat(restoredTracking).hasSize(1) // tracking still brought in line
    }
}
