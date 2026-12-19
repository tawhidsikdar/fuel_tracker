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
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import app.fueltracker.core.model.Cost
import app.fueltracker.core.model.FillUp
import app.fueltracker.core.model.Vehicle

@RunWith(RobolectricTestRunner::class)
class OnboardingViewModelTest {
    private val vms = TestViewModels()
    private lateinit var db: AppDatabase
    private lateinit var prefs: Prefs
    private lateinit var repo: Repository
    private lateinit var vm: OnboardingViewModel
    private val today = LocalDate.of(2026, 12, 19)
    private val clock = Clock.fixed(today.atTime(10, 0).toInstant(ZoneOffset.UTC), ZoneId.of("UTC"))

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = AppDatabase.inMemory(ctx)
        prefs = Prefs(ctx, "prefs-${UUID.randomUUID()}")
        repo = Repository(db, prefs)
        vm = vms.own(OnboardingViewModel(repo, prefs, clock = clock))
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

    @Test
    fun manualPathPrefillsLastDoneWithTheOdometerAndToday(): Unit = runBlocking {
        vm.update { it.copy(name = "Honda", tankLitres = "12", odometer = "18645") }
        val id = vm.saveVehicle()
        val s = vm.state.value
        assertThat(s.oilLastKm).isEqualTo("18645")
        assertThat(s.oilLastDate).isEqualTo(today)
        assertThat(s.serviceLastKm).isEqualTo("18645")
        assertThat(s.serviceLastDate).isEqualTo(today)
        vm.saveIntervals()
        val r = repo.reminders(id).first().associateBy { it.kind }
        for (kind in listOf(ReminderKind.OIL_CHANGE, ReminderKind.SERVICE)) {
            assertThat(r.getValue(kind).lastDoneOdometerKm).isEqualTo(18645.0)
            assertThat(r.getValue(kind).lastDoneDate).isEqualTo(today)
        }
    }

    @Test
    fun editedLastDoneValuesAreSaved(): Unit = runBlocking {
        vm.update { it.copy(name = "Honda", tankLitres = "12", odometer = "18645") }
        val id = vm.saveVehicle()
        vm.update {
            it.copy(
                oilLastKm = "17500", oilLastDate = LocalDate.of(2026, 9, 1),
                serviceLastKm = "16000,5", serviceLastDate = LocalDate.of(2026, 6, 2),
            )
        }
        vm.saveIntervals()
        val r = repo.reminders(id).first().associateBy { it.kind }
        assertThat(r.getValue(ReminderKind.OIL_CHANGE).lastDoneOdometerKm).isEqualTo(17500.0)
        assertThat(r.getValue(ReminderKind.OIL_CHANGE).lastDoneDate).isEqualTo(LocalDate.of(2026, 9, 1))
        assertThat(r.getValue(ReminderKind.SERVICE).lastDoneOdometerKm).isEqualTo(16000.5)
        assertThat(r.getValue(ReminderKind.SERVICE).lastDoneDate).isEqualTo(LocalDate.of(2026, 6, 2))
    }

    @Test
    fun goingBackKeepsLastDoneValuesTheOwnerTyped(): Unit = runBlocking {
        vm.update { it.copy(name = "Honda", tankLitres = "12", odometer = "18645") }
        vm.saveVehicle()
        vm.update { it.copy(serviceLastKm = "17000") }
        vm.saveVehicle()
        assertThat(vm.state.value.serviceLastKm).isEqualTo("17000")
    }

    @Test
    fun afterImportOilComesFromTheDetectedChangeAndServiceFromTheLatestServiceCost(): Unit = runBlocking {
        repo.seedDefaults()
        val id = repo.saveVehicle(Vehicle(0, "Pulsar", VehicleType.MOTORBIKE, 12.0, 1000.0))
        repo.ensureBuiltInReminders(id)
        val oil = repo.reminders(id).first().single { it.kind == ReminderKind.OIL_CHANGE }
        repo.saveReminder(oil.copy(lastDoneOdometerKm = 4200.0, lastDoneDate = LocalDate.of(2026, 8, 3)))
        val service = repo.categories().first().single { it.reminderKind == ReminderKind.SERVICE }.id
        val parking = repo.categories().first().first { it.reminderKind == null }.id
        repo.saveCost(Cost(0, id, LocalDate.of(2026, 3, 1), service, null, 50.0, 2500.0, null, null, null))
        repo.saveCost(Cost(0, id, LocalDate.of(2026, 7, 9), service, null, 80.0, 3900.0, null, null, null))
        repo.saveCost(Cost(0, id, LocalDate.of(2026, 11, 1), parking, null, 2.0, 5100.0, null, null, null))
        fillUp(id, LocalDate.of(2026, 12, 1), 5600.0)

        vm.continueAfterImport(id)
        val s = vm.state.value
        assertThat(s.oilLastKm).isEqualTo("4200")
        assertThat(s.oilLastDate).isEqualTo(LocalDate.of(2026, 8, 3))
        assertThat(s.serviceLastKm).isEqualTo("3900")
        assertThat(s.serviceLastDate).isEqualTo(LocalDate.of(2026, 7, 9))
    }

    @Test
    fun afterImportWithoutHistoryLastDoneIsTheLatestReadingAndToday(): Unit = runBlocking {
        repo.seedDefaults()
        val id = repo.saveVehicle(Vehicle(0, "Pulsar", VehicleType.MOTORBIKE, 12.0, 1000.0))
        repo.ensureBuiltInReminders(id)
        fillUp(id, LocalDate.of(2026, 12, 1), 5600.0)
        fillUp(id, LocalDate.of(2026, 12, 10), 5800.0)
        val parking = repo.categories().first().first { it.reminderKind == null }.id
        repo.saveCost(Cost(0, id, LocalDate.of(2026, 12, 12), parking, null, 2.0, 5850.0, null, null, null))

        vm.continueAfterImport(id)
        val s = vm.state.value
        assertThat(s.oilLastKm).isEqualTo("5850")
        assertThat(s.oilLastDate).isEqualTo(today)
        assertThat(s.serviceLastKm).isEqualTo("5850")
        assertThat(s.serviceLastDate).isEqualTo(today)
    }

    @Test
    fun aServiceCostWithoutOdometerUsesTheReadingBeforeIt(): Unit = runBlocking {
        repo.seedDefaults()
        val id = repo.saveVehicle(Vehicle(0, "Pulsar", VehicleType.MOTORBIKE, 12.0, 1000.0))
        repo.ensureBuiltInReminders(id)
        fillUp(id, LocalDate.of(2026, 5, 1), 3000.0)
        fillUp(id, LocalDate.of(2026, 9, 1), 4000.0)
        val service = repo.categories().first().single { it.reminderKind == ReminderKind.SERVICE }.id
        repo.saveCost(Cost(0, id, LocalDate.of(2026, 6, 15), service, null, 80.0, null, null, null, null))

        vm.continueAfterImport(id)
        assertThat(vm.state.value.serviceLastKm).isEqualTo("3000")
        assertThat(vm.state.value.serviceLastDate).isEqualTo(LocalDate.of(2026, 6, 15))
    }

    @Test
    fun savingAnUnchangedLastDoneKeepsSentAlertFlags(): Unit = runBlocking {
        val id = repo.saveVehicle(Vehicle(0, "Pulsar", VehicleType.MOTORBIKE, 12.0, 1000.0))
        repo.ensureBuiltInReminders(id)
        val oil = repo.reminders(id).first().single { it.kind == ReminderKind.OIL_CHANGE }
        repo.saveReminder(
            oil.copy(intervalKm = 3000.0, lastDoneOdometerKm = 1000.0, lastDoneDate = LocalDate.of(2026, 1, 5), notifiedSoon = true, notifiedDue = true),
        )
        vm.continueAfterImport(id)
        vm.saveIntervals()
        val kept = repo.reminders(id).first().single { it.kind == ReminderKind.OIL_CHANGE }
        assertThat(kept.notifiedSoon).isTrue()
        assertThat(kept.notifiedDue).isTrue()

        // A different last-done value starts a new cycle.
        vm.update { it.copy(oilLastKm = "3900", oilLastDate = LocalDate.of(2026, 12, 1)) }
        vm.saveIntervals()
        val renewed = repo.reminders(id).first().single { it.kind == ReminderKind.OIL_CHANGE }
        assertThat(renewed.lastDoneOdometerKm).isEqualTo(3900.0)
        assertThat(renewed.notifiedSoon).isFalse()
        assertThat(renewed.notifiedDue).isFalse()
    }

    @Test
    fun aBlankLastDoneKmIsSavedAsNoOdometer(): Unit = runBlocking {
        vm.update { it.copy(name = "Honda", tankLitres = "12", odometer = "18645") }
        val id = vm.saveVehicle()
        vm.update { it.copy(oilLastKm = " ") }
        vm.saveIntervals()
        val oil = repo.reminders(id).first().single { it.kind == ReminderKind.OIL_CHANGE }
        assertThat(oil.lastDoneOdometerKm).isNull()
        assertThat(oil.lastDoneDate).isEqualTo(today)
    }

    private suspend fun fillUp(vehicleId: Long, date: LocalDate, km: Double) {
        repo.saveFillUp(FillUp(0, vehicleId, LocalDateTime.of(date, java.time.LocalTime.NOON), km, 10.0, 1.0, 10.0, true, false, null, null))
    }
}
