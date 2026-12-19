package app.fueltracker.ui.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.fueltracker.core.model.Ride
import app.fueltracker.core.model.Vehicle
import app.fueltracker.core.model.VehicleType
import app.fueltracker.data.AppDatabase
import app.fueltracker.data.Prefs
import app.fueltracker.data.Repository
import app.fueltracker.notify.RecordingNotifier
import app.fueltracker.ui.home.HomeFixture
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.cancel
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
import java.time.Instant
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class RidesViewModelTest {
    private val vms = TestViewModels()
    private lateinit var db: AppDatabase
    private lateinit var prefs: Prefs
    private lateinit var repo: Repository
    private val notifier = RecordingNotifier()
    private var bike = 0L
    private var latestFillUpId = 0L

    @Before
    fun setUp() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = AppDatabase.inMemory(ctx)
        prefs = Prefs(ctx, "prefs-${UUID.randomUUID()}")
        repo = Repository(db, prefs)
        val loaded = HomeFixture.load(repo) // includes a 312 km ride on 12 Dec
        bike = loaded.vehicleId
        latestFillUpId = loaded.fillUpIds.last()
        prefs.setTrackedVehicleId(bike)
    }

    @After fun tearDown() { vms.clear(); work.cancel(); db.close(); Dispatchers.resetMain() }

    private fun ride(vehicle: Long, start: String, km: Double, auto: Boolean = true) =
        Ride(0, vehicle, Instant.parse(start), Instant.parse(start).plusSeconds(1800), km, auto, true)

    private val work = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

    private fun vm() = vms.own(RidesViewModel(repo, prefs, notifier, HomeFixture.clock, work))

    @Test
    fun listsTheTrackedVehiclesRidesOfTheLast30DaysNewestFirst(): Unit = runBlocking {
        val other = repo.saveVehicle(Vehicle(0, "Car", VehicleType.CAR, 40.0, null))
        repo.saveRide(ride(bike, "2026-11-10T08:00:00Z", 5.0)) // 36 days before 16 Dec: too old
        repo.saveRide(ride(bike, "2026-11-17T08:00:00Z", 7.0, auto = false))
        repo.saveRide(ride(other, "2026-12-15T08:00:00Z", 9.0))
        val rides = withTimeout(10_000) { vm().rides.filterNotNull().first() }
        assertThat(rides.map { it.km }).containsExactly(312.0, 7.0).inOrder()
    }

    @Test
    fun switchingARideOffUncountsItAndWithdrawsTheAlertItCaused(): Unit = runBlocking {
        val id = repo.saveRide(ride(bike, "2026-12-16T08:00:00Z", 20.0))
        prefs.setRefuelAlertKm(320.0)
        prefs.setRefuelAlertSentForFillUpId(latestFillUpId)
        vm().setCountedNow(id, false)
        assertThat(repo.ride(id)?.counted).isFalse()
        assertThat(prefs.data.first().refuelAlertSentForFillUpId).isNull()
        assertThat(notifier.cancelledRefuels).isEqualTo(1)
    }

    @Test
    fun aSwitchFinishesEvenWhenTheScreenIsLeftAtOnce(): Unit = runBlocking {
        val id = repo.saveRide(ride(bike, "2026-12-10T08:00:00Z", 12.0))
        val vm = vm()
        val job = vm.setCounted(id, false)
        vms.clear() // the screen goes away: the view model is cleared
        job.join()
        assertThat(repo.ride(id)!!.counted).isFalse()
    }
}
