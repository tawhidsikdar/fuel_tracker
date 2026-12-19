package app.fueltracker.ui.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.fueltracker.core.model.ReminderKind
import app.fueltracker.core.model.Vehicle
import app.fueltracker.core.model.VehicleType
import app.fueltracker.data.AppDatabase
import app.fueltracker.data.DistanceUnit
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import app.fueltracker.testing.TestViewModels
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class VehiclesViewModelTest {
    private val vms = TestViewModels()
    private lateinit var db: AppDatabase
    private lateinit var prefs: Prefs
    private lateinit var repo: Repository
    private var trackingOff = 0

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = AppDatabase.inMemory(ctx)
        prefs = Prefs(ctx, "prefs-${UUID.randomUUID()}")
        repo = Repository(db, prefs)
    }

    @After fun tearDown() { vms.clear(); db.close() }

    private fun vm() = vms.own(VehiclesViewModel(repo, prefs) { trackingOff++ })

    private suspend fun add(name: String) = repo.saveVehicle(Vehicle(0, name, VehicleType.MOTORBIKE, 12.0, 0.0))

    @Test
    fun addVehicleWithRemindersAndSelectsWhenNoneSelected(): Unit = runBlocking {
        val vm = vm()
        vm.edit(null)
        vm.update { it.copy(name = " Pulsar ", type = VehicleType.MOTORBIKE, tank = "12", startOdometer = "2500", color = 0xFF2563EB.toInt()) }
        assertThat(vm.save()).isEqualTo(VehicleSaveResult.Saved)
        val v = repo.vehicles().first().single()
        assertThat(v.name).isEqualTo("Pulsar")
        assertThat(v.tankCapacityL).isEqualTo(12.0)
        assertThat(v.startOdometerKm).isEqualTo(2500.0)
        assertThat(v.color).isEqualTo(0xFF2563EB.toInt())
        assertThat(repo.reminders(v.id).first().map { it.kind }).containsExactly(ReminderKind.OIL_CHANGE, ReminderKind.SERVICE)
        assertThat(prefs.data.first().selectedVehicleId).isEqualTo(v.id)
    }

    @Test
    fun invalidFieldsAreRejected(): Unit = runBlocking {
        val vm = vm()
        vm.edit(null)
        vm.update { it.copy(name = " ", tank = "12", startOdometer = "0") }
        assertThat(vm.save()).isEqualTo(VehicleSaveResult.Invalid(VehicleField.NAME))
        vm.update { it.copy(name = "A", tank = "0") }
        assertThat(vm.save()).isEqualTo(VehicleSaveResult.Invalid(VehicleField.TANK))
        vm.update { it.copy(tank = "12", startOdometer = "-1") }
        assertThat(vm.save()).isEqualTo(VehicleSaveResult.Invalid(VehicleField.START_ODOMETER))
        assertThat(repo.vehicles().first()).isEmpty()
    }

    @Test
    fun editLoadsAndUpdatesInChosenUnits(): Unit = runBlocking {
        prefs.setDistanceUnit(DistanceUnit.MI)
        val id = repo.saveVehicle(Vehicle(0, "Bike", VehicleType.CAR, 40.0, 160.9344))
        val vm = vm()
        vm.edit(id)
        assertThat(vm.form.value!!.startOdometer).isEqualTo("100")
        assertThat(vm.form.value!!.name).isEqualTo("Bike")
        vm.update { it.copy(name = "Car") }
        assertThat(vm.save()).isEqualTo(VehicleSaveResult.Saved)
        val v = repo.vehicles().first().single()
        assertThat(v.name).isEqualTo("Car")
        assertThat(v.startOdometerKm).isEqualTo(160.9344)
        assertThat(repo.vehicles().first()).hasSize(1)
    }

    @Test
    fun lastActiveVehicleCannotBeArchived(): Unit = runBlocking {
        val id = add("Only")
        val other = add("Gone")
        repo.saveVehicle(repo.vehicles().first().single { it.id == other }.copy(archived = true))
        assertThat(vm().archive(id)).isFalse()
        assertThat(repo.vehicles().first().single { it.id == id }.archived).isFalse()
    }

    @Test
    fun archivingSelectedAndTrackedMovesThemToAnotherActive(): Unit = runBlocking {
        val a = add("A")
        val b = add("B")
        prefs.setSelectedVehicleId(a)
        prefs.setTrackedVehicleId(a)
        assertThat(vm().archive(a)).isTrue()
        assertThat(repo.vehicles().first().single { it.id == a }.archived).isTrue()
        val p = prefs.data.first()
        assertThat(p.selectedVehicleId).isEqualTo(b)
        assertThat(p.trackedVehicleId).isEqualTo(b)
        assertThat(trackingOff).isEqualTo(0)
    }

    @Test
    fun archivingOtherVehicleKeepsSelection(): Unit = runBlocking {
        val a = add("A")
        val b = add("B")
        prefs.setSelectedVehicleId(a)
        prefs.setTrackedVehicleId(a)
        assertThat(vm().archive(b)).isTrue()
        assertThat(prefs.data.first().selectedVehicleId).isEqualTo(a)
        assertThat(prefs.data.first().trackedVehicleId).isEqualTo(a)
    }

    @Test
    fun unarchiveMakesVehicleActive(): Unit = runBlocking {
        add("A")
        val b = add("B")
        val vm = vm()
        vm.archive(b)
        vm.unarchive(b)
        assertThat(repo.vehicles().first().single { it.id == b }.archived).isFalse()
    }
}
