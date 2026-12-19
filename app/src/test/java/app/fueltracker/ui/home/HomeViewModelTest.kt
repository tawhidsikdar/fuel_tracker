package app.fueltracker.ui.home

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.fueltracker.core.calc.DueState
import app.fueltracker.core.calc.Lead
import app.fueltracker.core.model.FillUp
import app.fueltracker.core.model.Vehicle
import app.fueltracker.core.model.VehicleType
import app.fueltracker.data.AppDatabase
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import app.fueltracker.testing.TestViewModels
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class HomeViewModelTest {
    private val vms = TestViewModels()
    private lateinit var db: AppDatabase
    private lateinit var prefs: Prefs
    private lateinit var repo: Repository
    private var permissionsGranted = true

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

    private fun newVm() = vms.own(HomeViewModel(repo, prefs, HomeFixture.clock) { permissionsGranted })

    private suspend fun HomeViewModel.await(predicate: (HomeUi) -> Boolean): HomeUi =
        withTimeout(10_000) { ui.first(predicate) }

    /** Loads the mockup data, selects the vehicle and returns it with the view model. */
    private suspend fun mockupSetUp(): HomeFixture.Loaded {
        val loaded = HomeFixture.load(repo)
        HomeFixture.configureReminders(repo, loaded.vehicleId, repo.reminders(loaded.vehicleId).first())
        prefs.setSelectedVehicleId(loaded.vehicleId)
        return loaded
    }

    @Test
    fun mockupDataGivesTheApprovedNumbers(): Unit = runBlocking {
        mockupSetUp()
        val ui = newVm().await { it.odometerKm != null && it.oil?.kmLeft != null }
        assertThat(ui.vehicleName).isEqualTo("My bike")
        assertThat(ui.odometerKm).isWithin(0.001).of(18192.0)
        assertThat(ui.drivenSinceRefuel).isWithin(0.001).of(312.0)
        assertThat(ui.alertKm).isEqualTo(500.0)
        assertThat(ui.alertFired).isFalse()
        assertThat(ui.mileage).isWithin(0.0001).of(42.6)
        assertThat(ui.oil!!.kmLeft).isWithin(0.001).of(620.0)
        assertThat(ui.oil!!.state).isEqualTo(DueState.OK)
        assertThat(ui.oilIntervalText).isEqualTo("Every 1,500 km")
        assertThat(ui.service!!.kmLeft).isWithin(0.001).of(1180.0)
        assertThat(ui.service!!.daysLeft).isEqualTo(41L)
        assertThat(ui.service!!.lead).isEqualTo(Lead.KM)
        assertThat(ui.costPerKm).isWithin(0.0001).of(2350.0 / 880.0)
        assertThat(ui.spentMonth.fuel).isEqualTo(1100.0)
        assertThat(ui.spentMonth.other).isEqualTo(250.0)
        assertThat(ui.spentOverall).isEqualTo(2350.0)
        assertThat(ui.since).isEqualTo(LocalDate.of(2026, 11, 14))
        assertThat(ui.oilId).isNotNull()
        assertThat(ui.serviceId).isNotNull()
    }

    @Test
    fun rangeComesFromTheLastFullFillUp(): Unit = runBlocking {
        mockupSetUp()
        val ui = newVm().await { it.rangeKm != null }
        // 20 L tank - 766 km / 42.6 + 4 L partial = 6.02 L, times 42.6 km/L
        assertThat(ui.rangeKm).isWithin(0.5).of(256.5)
    }

    @Test
    fun vehicleWithNoDataShowsNothingAndDoesNotCrash(): Unit = runBlocking {
        val id = repo.saveVehicle(Vehicle(0, "Empty", VehicleType.MOTORBIKE, 0.0, null))
        repo.ensureBuiltInReminders(id)
        prefs.setSelectedVehicleId(id)
        val ui = newVm().await { it.vehicleName == "Empty" }
        assertThat(ui.odometerKm).isNull()
        assertThat(ui.drivenSinceRefuel).isNull()
        assertThat(ui.alertFired).isFalse()
        assertThat(ui.rangeKm).isNull()
        assertThat(ui.mileage).isNull()
        assertThat(ui.costPerKm).isNull()
        assertThat(ui.spentMonth.total).isEqualTo(0.0)
        assertThat(ui.since).isNull()
        assertThat(ui.oil?.kmLeft).isNull()
        assertThat(ui.oil?.daysLeft).isNull()
        assertThat(ui.service?.kmLeft).isNull()
    }

    @Test
    fun noVehicleAtAllDoesNotCrash(): Unit = runBlocking {
        val ui = newVm().await { it.vehicleName == "No vehicle" }
        assertThat(ui.odometerKm).isNull()
        assertThat(ui.oil).isNull()
    }

    @Test
    fun editingAnOdometerChangesDrivenOnTheNextEmission(): Unit = runBlocking {
        val loaded = mockupSetUp()
        val vm = newVm()
        vm.await { it.drivenSinceRefuel == 312.0 }
        // Backdate-style edit: the third fill-up is corrected to 17,900, above the partial one at 17,880.
        val third = repo.fillUps(loaded.vehicleId).first().first { it.id == loaded.fillUpIds[2] }
        repo.saveFillUp(third.copy(odometerKm = 17900.0))
        val ui = vm.await { it.drivenSinceRefuel == 292.0 }
        assertThat(ui.odometerKm).isWithin(0.001).of(18192.0)
    }

    @Test
    fun alertFiresWhenDrivenReachesTheInterval(): Unit = runBlocking {
        mockupSetUp()
        prefs.setRefuelAlertKm(300.0)
        val ui = newVm().await { it.alertKm == 300.0 && it.drivenSinceRefuel != null }
        assertThat(ui.alertFired).isTrue()
    }

    @Test
    fun alertFiresWhenAlreadySentForTheLatestFillUp(): Unit = runBlocking {
        val loaded = mockupSetUp()
        prefs.setRefuelAlertSentForFillUpId(loaded.fillUpIds[3])
        val ui = newVm().await { it.alertFired }
        assertThat(ui.drivenSinceRefuel).isWithin(0.001).of(312.0)
    }

    @Test
    fun alertForAnOlderFillUpDoesNotFire(): Unit = runBlocking {
        val loaded = mockupSetUp()
        prefs.setRefuelAlertSentForFillUpId(loaded.fillUpIds[2])
        val ui = newVm().await { it.drivenSinceRefuel != null }
        assertThat(ui.alertFired).isFalse()
    }

    @Test
    fun trackingStatusFollowsPrefsAndPermissions(): Unit = runBlocking {
        mockupSetUp()
        // Tracking switched off in settings.
        assertThat(newVm().await { it.vehicleName == "My bike" }.trackingStatus).isEqualTo(TrackingStatus.ESTIMATE_OFF)
        prefs.setTrackingEnabled(true)
        assertThat(newVm().await { it.trackingStatus == TrackingStatus.ON }.trackingStatus).isEqualTo(TrackingStatus.ON)
        permissionsGranted = false
        assertThat(newVm().await { it.trackingStatus == TrackingStatus.NO_PERMISSION }.trackingStatus)
            .isEqualTo(TrackingStatus.NO_PERMISSION)
    }

    @Test
    fun followsTheSelectedVehicle(): Unit = runBlocking {
        mockupSetUp()
        val other = repo.saveVehicle(Vehicle(0, "Scooter", VehicleType.MOTORBIKE, 5.0, null))
        val vm = newVm()
        vm.await { it.vehicleName == "My bike" }
        prefs.setSelectedVehicleId(other)
        val ui = vm.await { it.vehicleName == "Scooter" }
        assertThat(ui.odometerKm).isNull()
        assertThat(ui.mileage).isNull()
    }

    @Test
    fun fillUpOnAnotherVehicleDoesNotLeakIn(): Unit = runBlocking {
        val loaded = mockupSetUp()
        val other = repo.saveVehicle(Vehicle(0, "Scooter", VehicleType.MOTORBIKE, 5.0, null))
        repo.saveFillUp(HomeFixture.fill(HomeFixture.today, 99999.0, 3.0, 300.0, true, other))
        val ui = newVm().await { it.vehicleName == "My bike" && it.odometerKm != null }
        assertThat(ui.odometerKm).isWithin(0.001).of(18192.0)
        assertThat(loaded.vehicleId).isNotEqualTo(other)
    }

    @Test
    fun alertOffNeverFiresEvenWhenDrivenPastIntervalOrAlreadySent(): Unit = runBlocking {
        val loaded = mockupSetUp()
        prefs.setRefuelAlertKm(300.0)
        prefs.setRefuelAlertSentForFillUpId(loaded.fillUpIds[3])
        prefs.setRefuelAlertOn(false)
        val ui = newVm().await { !it.refuelAlertOn && it.drivenSinceRefuel != null }
        assertThat(ui.drivenSinceRefuel).isWithin(0.001).of(312.0)
        assertThat(ui.alertFired).isFalse()
    }

    @Test
    fun fuelFractionIsExposedForTheRing(): Unit = runBlocking {
        mockupSetUp()
        val ui = newVm().await { it.fuelFraction != null }
        assertThat(ui.fuelFraction).isWithin(0.01).of(0.301)
    }

    @Test
    fun anUntrackedVehicleIgnoresTheTrackingPeriods(): Unit = runBlocking {
        val bike = HomeFixture.load(repo).vehicleId // tracking period open since 1 Nov
        val car = repo.saveVehicle(Vehicle(0, "Car", VehicleType.CAR, 40.0, null))
        repo.saveFillUp(HomeFixture.fill(LocalDate.of(2026, 12, 1), 1000.0, 5.0, 50.0, true, car))
        repo.saveFillUp(HomeFixture.fill(LocalDate.of(2026, 12, 11), 1100.0, 5.0, 50.0, true, car))
        prefs.setTrackedVehicleId(bike)
        prefs.setSelectedVehicleId(car)
        // 10 km a day, 12..15 Dec are estimated: 1,140 km (with the bike's periods it would stay at 1,100).
        val ui = newVm().await { it.vehicleName == "Car" && it.odometerKm != null }
        assertThat(ui.odometerKm!!).isWithin(1e-6).of(1140.0)
    }
}
