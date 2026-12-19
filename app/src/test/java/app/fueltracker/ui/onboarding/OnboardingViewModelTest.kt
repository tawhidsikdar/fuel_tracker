package app.fueltracker.ui.onboarding

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.fueltracker.core.model.ReminderKind
import app.fueltracker.core.model.VehicleType
import app.fueltracker.data.AppDatabase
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
class OnboardingViewModelTest {
    private val vms = TestViewModels()
    private lateinit var db: AppDatabase
    private lateinit var prefs: Prefs
    private lateinit var repo: Repository
    private lateinit var vm: OnboardingViewModel

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = AppDatabase.inMemory(ctx)
        prefs = Prefs(ctx, "prefs-${UUID.randomUUID()}")
        repo = Repository(db, prefs)
        vm = vms.own(OnboardingViewModel(repo, prefs))
    }

    @After fun tearDown() { vms.clear(); db.close() }

    @Test
    fun defaultsAreMotorbikeAndServicePrefilled() {
        val s = vm.state.value
        assertThat(s.type).isEqualTo(VehicleType.MOTORBIKE)
        assertThat(s.serviceKm).isEqualTo("3000")
        assertThat(s.serviceMonths).isEqualTo("3")
        assertThat(s.oilKm).isEmpty()
        assertThat(s.oilMonths).isEmpty()
    }

    @Test
    fun vehicleStepSavesVehicleRemindersAndPrefs(): Unit = runBlocking {
        vm.update { it.copy(name = "Honda", tankLitres = "12.5", odometer = "18645") }
        val id = vm.saveVehicle()
        val v = repo.vehicles().first().single()
        assertThat(v.id).isEqualTo(id)
        assertThat(v.name).isEqualTo("Honda")
        assertThat(v.type).isEqualTo(VehicleType.MOTORBIKE)
        assertThat(v.tankCapacityL).isEqualTo(12.5)
        assertThat(v.startOdometerKm).isEqualTo(18645.0)
        assertThat(repo.reminders(id).first().map { it.kind }).containsExactly(ReminderKind.OIL_CHANGE, ReminderKind.SERVICE)
        val p = prefs.data.first()
        assertThat(p.selectedVehicleId).isEqualTo(id)
        assertThat(p.trackedVehicleId).isEqualTo(id)
    }

    @Test
    fun intervalStepWritesServiceAndOil(): Unit = runBlocking {
        vm.update { it.copy(name = "Honda", tankLitres = "12", odometer = "100") }
        val id = vm.saveVehicle()
        vm.update { it.copy(oilKm = "5000", oilMonths = "6") }
        vm.saveIntervals()
        val r = repo.reminders(id).first().associateBy { it.kind }
        assertThat(r.getValue(ReminderKind.SERVICE).intervalKm).isEqualTo(3000.0)
        assertThat(r.getValue(ReminderKind.SERVICE).intervalMonths).isEqualTo(3)
        assertThat(r.getValue(ReminderKind.OIL_CHANGE).intervalKm).isEqualTo(5000.0)
        assertThat(r.getValue(ReminderKind.OIL_CHANGE).intervalMonths).isEqualTo(6)
    }

    @Test
    fun emptyOilIntervalsStayNull(): Unit = runBlocking {
        vm.update { it.copy(name = "Honda", tankLitres = "12", odometer = "100") }
        val id = vm.saveVehicle()
        vm.saveIntervals()
        val oil = repo.reminders(id).first().first { it.kind == ReminderKind.OIL_CHANGE }
        assertThat(oil.intervalKm).isNull()
        assertThat(oil.intervalMonths).isNull()
    }

    @Test
    fun finishEnablesTrackingOnlyWhenAllThreeGranted(): Unit = runBlocking {
        vm.finish(location = true, background = true, activity = false)
        assertThat(prefs.data.first().trackingEnabled).isFalse()
        assertThat(prefs.data.first().onboardingDone).isTrue()
        vm.finish(location = true, background = true, activity = true)
        assertThat(prefs.data.first().trackingEnabled).isTrue()
    }

    @Test
    fun continuingAfterImportLoadsVehicleAndGoesToIntervals(): Unit = runBlocking {
        val id = repo.saveVehicle(app.fueltracker.core.model.Vehicle(0, "Pulsar", VehicleType.MOTORBIKE, 12.0, 2500.0, color = 7))
        repo.ensureBuiltInReminders(id)
        vm.continueAfterImport(id)
        val s = vm.state.value
        assertThat(s.step).isEqualTo(OnboardingStep.INTERVALS)
        assertThat(s.vehicleId).isEqualTo(id)
        assertThat(s.name).isEqualTo("Pulsar")
        assertThat(s.tankLitres).isEqualTo("12")
        assertThat(s.odometer).isEqualTo("2500")
        // Saving the vehicle step again keeps what the import set.
        vm.saveVehicle()
        val v = repo.vehicles().first().single()
        assertThat(v.startOdometerKm).isEqualTo(2500.0)
        assertThat(v.color).isEqualTo(7)
    }

}
