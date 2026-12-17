package app.fueltracker.tracking

import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import app.fueltracker.FuelTrackerApp
import app.fueltracker.core.model.Ride
import app.fueltracker.core.tracking.LocationFix
import app.fueltracker.notify.RecordingNotifier
import app.fueltracker.ui.home.HomeFixture
import app.fueltracker.ui.home.PermissionChecker
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(application = FuelTrackerApp::class)
class RideTrackingServiceTest {
    private val app = ApplicationProvider.getApplicationContext<FuelTrackerApp>()
    private val c get() = app.container
    private val notifier = RecordingNotifier()
    private val location = FakeLocationSource()
    private val transitions = FakeTransitions()
    private val t0: Instant = HomeFixture.clock.instant() // 16 Dec 2026 12:00 UTC
    private val clock = FakeClock(t0)
    private var granted = true
    private var vehicleId = 0L
    private var latestFillUpId = 0L
    private var service: ServiceController<RideTrackingService>? = null

    @Before
    fun setUp() = runBlocking {
        app.startup.join()
        RideTrackingService.activeState.value = null
        c.notifier = notifier
        c.locationSource = location
        c.transitions = transitions
        c.clock = clock
        c.permissions = PermissionChecker { granted }
        val loaded = HomeFixture.load(c.repository) // 312 km driven since the 17,880 km fill-up, tracking period open
        vehicleId = loaded.vehicleId
        latestFillUpId = loaded.fillUpIds.last()
        c.prefs.setTrackedVehicleId(vehicleId)
        c.prefs.setSelectedVehicleId(vehicleId)
        c.prefs.setTrackingEnabled(true)
    }

    @After
    fun tearDown() {
        service?.destroy()
        RideTrackingService.activeState.value = null
    }

    // ---- helpers ----

    private fun startService(action: String): RideTrackingService {
        val intent = RideTrackingService.intent(app, action)
        val existing = service
        if (existing == null) {
            service = Robolectric.buildService(RideTrackingService::class.java, intent).create().startCommand(0, 1)
        } else {
            existing.withIntent(intent).startCommand(0, 2)
        }
        return service!!.get()
    }

    private fun stop() { startService(RideTrackingService.ACTION_STOP) }

    /** A fix [steps] x 0.001 degrees north of the start (about 111 m each), [seconds] after t0. */
    private fun fix(seconds: Long, steps: Double, accuracy: Float = 5f, lon: Double = 0.0) =
        LocationFix(t0.plusSeconds(seconds), 52.0 + steps * 0.001, 13.0 + lon, accuracy)

    private fun emit(f: LocationFix) { clock.now = f.time; location.emit(f) }

    /** 24 fixes, one every 5 s, each 0.001 degrees further north: 2.669 km in 2 minutes. */
    private fun rideTwoMinutesNorth() {
        await(message = "location updates started") { location.running }
        for (i in 0..24) emit(fix(i * 5L, i.toDouble()))
    }

    private suspend fun rides(): List<Ride> = c.repository.rides(vehicleId).first()

    private val expectedKm = 24 * 0.11119 // haversine for 0.001 degrees of latitude

    // ---- tests ----

    @Test
    fun autoRideIsSavedCountedThenChecksRunAndConfirmationIsAsked(): Unit = runBlocking {
        c.prefs.setRefuelAlertKm(313.0) // 312 km before the ride: only the ride's distance can trip it
        val s = startService(RideTrackingService.ACTION_START_AUTO)
        assertThat(shadowOf(s).lastForegroundNotificationId).isNotEqualTo(0)
        await(message = "location updates started") { location.running }
        emit(fix(0, 0.0))
        emit(fix(5, 1.0))
        emit(fix(10, 1.0 + 18.0)) // a 2 km glitch: would need far more than 180 km/h
        emit(fix(10, 1.5, accuracy = 80f)) // indoors-grade accuracy: dropped
        for (i in 2..24) emit(fix(i * 5L, i.toDouble()))
        clock.now = t0.plusSeconds(125)
        stop()

        await(message = "ride saved") { runBlocking { rides().size == 2 } }
        val ride = rides().first { it.start >= t0 }
        assertThat(ride.auto).isTrue()
        assertThat(ride.counted).isTrue()
        assertThat(ride.vehicleId).isEqualTo(vehicleId)
        assertThat(ride.km).isWithin(0.01).of(expectedKm)
        assertThat(ride.start).isEqualTo(t0)
        assertThat(ride.end).isEqualTo(t0.plusSeconds(125))

        await(message = "confirmation") { notifier.rideConfirms.isNotEmpty() }
        assertThat(notifier.rideConfirms.single().first.id).isEqualTo(ride.id)
        assertThat(notifier.rideConfirms.single().second).isEqualTo("My bike")
        // Checks.runAll ran after the save: the refuel alert crossed 313 km only thanks to this ride.
        assertThat(notifier.refuels).containsExactly(313.0)
        await(message = "service stopped") { shadowOf(s).isStoppedBySelf }
        assertThat(location.running).isFalse()
        assertThat(RideTrackingService.active.value).isNull()
    }

    @Test
    fun stopsByItselfAfterFiveMinutesWithoutMovement(): Unit = runBlocking {
        val s = startService(RideTrackingService.ACTION_START_AUTO)
        rideTwoMinutesNorth()
        // Standing still (14 m of jitter within a reported 15 m accuracy) for just under 5 minutes: still riding.
        var sec = 125L
        while (sec < 120 + 295) {
            emit(fix(sec, 24.0, accuracy = 15f, lon = (sec % 2) * 0.0002))
            sec += 5
        }
        Thread.sleep(200)
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertThat(rides()).hasSize(1) // only the fixture ride
        assertThat(RideTrackingService.active.value).isNotNull()

        // Past 5 minutes since the last movement: the ride ends without a STOP.
        while (sec <= 120 + 305) {
            emit(fix(sec, 24.0))
            sec += 5
        }
        await(message = "auto stop") { runBlocking { rides().size == 2 } }
        val ride = rides().first { it.start >= t0 }
        assertThat(ride.km).isWithin(0.01).of(expectedKm) // the standing jitter adds nothing
        assertThat(ride.auto).isTrue()
        await(message = "service stopped") { shadowOf(s).isStoppedBySelf }
        assertThat(location.running).isFalse()
    }

    @Test
    fun manualRideAlsoStopsAfterFiveMinutesWithoutMovement(): Unit = runBlocking {
        startService(RideTrackingService.ACTION_START_MANUAL)
        rideTwoMinutesNorth()
        var sec = 125L
        while (sec <= 120 + 305) { emit(fix(sec, 24.0)); sec += 5 }
        await(message = "auto stop") { runBlocking { rides().size == 2 } }
        assertThat(rides().first { it.start >= t0 }.auto).isFalse()
    }

    @Test
    fun manualRideIsSavedWithoutConfirmation(): Unit = runBlocking {
        c.prefs.setRefuelAlertKm(313.0)
        val s = startService(RideTrackingService.ACTION_START_MANUAL)
        rideTwoMinutesNorth()
        stop()
        await(message = "ride saved") { runBlocking { rides().size == 2 } }
        val ride = rides().first { it.start >= t0 }
        assertThat(ride.auto).isFalse()
        assertThat(ride.counted).isTrue()
        await(message = "checks ran") { notifier.refuels.isNotEmpty() }
        await(message = "service stopped") { shadowOf(s).isStoppedBySelf }
        assertThat(notifier.rideConfirms).isEmpty()
    }

    @Test
    fun rideUnderThreeHundredMetresIsDiscarded(): Unit = runBlocking {
        val s = startService(RideTrackingService.ACTION_START_AUTO)
        await(message = "location updates started") { location.running }
        for (i in 0..2) emit(fix(i * 5L, i.toDouble())) // 222 m
        stop()
        await(message = "service stopped") { shadowOf(s).isStoppedBySelf }
        assertThat(rides()).hasSize(1)
        assertThat(notifier.rideConfirms).isEmpty()
    }

    @Test
    fun secondStartWhileRidingIsIgnored(): Unit = runBlocking {
        startService(RideTrackingService.ACTION_START_AUTO)
        await(message = "location updates started") { location.running }
        startService(RideTrackingService.ACTION_START_AUTO)
        Thread.sleep(100)
        assertThat(location.startCount).isEqualTo(1)
    }

    @Test
    fun serviceStartedWithoutPermissionsStopsAndFallsBack(): Unit = runBlocking {
        granted = false
        val s = startService(RideTrackingService.ACTION_START_AUTO)
        await(message = "service stopped") { shadowOf(s).isStoppedBySelf }
        assertThat(location.startCount).isEqualTo(0)
        assertThat(c.repository.trackingPeriods().first().none { it.end == null }).isTrue()
        assertThat(notifier.permissionLostCount).isEqualTo(1)
    }

    // ---- receivers and controller ----

    @Test
    fun missingPermissionsAtStartMeanNoServiceClosedPeriodAndOneNotice(): Unit = runBlocking {
        granted = false
        c.tracking.onTransition(enter = true)
        c.tracking.onTransition(enter = true)
        assertThat(shadowOf(app).nextStartedService).isNull()
        assertThat(c.repository.trackingPeriods().first().none { it.end == null }).isTrue()
        assertThat(notifier.permissionLostCount).isEqualTo(1)

        // Granted again: a new period opens and the notice is re-armed for the next loss.
        granted = true
        c.tracking.reconcile()
        assertThat(c.repository.trackingPeriods().first().count { it.end == null }).isEqualTo(1)
        assertThat(transitions.registered).isTrue()
        granted = false
        c.tracking.reconcile()
        assertThat(notifier.permissionLostCount).isEqualTo(2)
    }

    @Test
    fun enterStartsAnAutoRideExitStopsOnlyAnAutoRide(): Unit = runBlocking {
        c.tracking.onTransition(enter = true)
        val started = shadowOf(app).nextStartedService
        assertThat(started.action).isEqualTo(RideTrackingService.ACTION_START_AUTO)
        assertThat(started.component?.className).isEqualTo(RideTrackingService::class.java.name)

        RideTrackingService.activeState.value = ActiveRide(auto = false, start = t0)
        c.tracking.onTransition(enter = true) // already riding
        c.tracking.onTransition(enter = false) // manual ride: EXIT does not end it
        assertThat(shadowOf(app).nextStartedService).isNull()

        RideTrackingService.activeState.value = ActiveRide(auto = true, start = t0)
        c.tracking.onTransition(enter = false)
        assertThat(shadowOf(app).nextStartedService.action).isEqualTo(RideTrackingService.ACTION_STOP)
    }

    @Test
    fun transitionsAreIgnoredWhileTrackingIsOff(): Unit = runBlocking {
        c.prefs.setTrackingEnabled(false)
        c.tracking.onTransition(enter = true)
        assertThat(shadowOf(app).nextStartedService).isNull()
    }

    @Test
    fun switchingOnRegistersAndOpensOnePeriodSwitchingOffUndoesIt(): Unit = runBlocking {
        c.prefs.setTrackingEnabled(false)
        c.repository.closeOpenTrackingPeriod(t0)
        assertThat(c.tracking.setEnabled(true)).isTrue()
        assertThat(c.tracking.setEnabled(true)).isTrue()
        assertThat(c.prefs.data.first().trackingEnabled).isTrue()
        assertThat(transitions.registered).isTrue()
        assertThat(c.repository.trackingPeriods().first().count { it.end == null }).isEqualTo(1)

        RideTrackingService.activeState.value = ActiveRide(auto = false, start = t0)
        clock.now = t0.plus(Duration.ofHours(1))
        c.tracking.setEnabled(false)
        assertThat(c.prefs.data.first().trackingEnabled).isFalse()
        assertThat(transitions.registered).isFalse()
        assertThat(c.repository.trackingPeriods().first().none { it.end == null }).isTrue()
        assertThat(shadowOf(app).nextStartedService.action).isEqualTo(RideTrackingService.ACTION_STOP)
    }

    @Test
    fun switchingOnWithoutPermissionsIsRefused(): Unit = runBlocking {
        c.prefs.setTrackingEnabled(false)
        granted = false
        assertThat(c.tracking.setEnabled(true)).isFalse()
        assertThat(c.prefs.data.first().trackingEnabled).isFalse()
        assertThat(transitions.registered).isFalse()
    }

    @Test
    fun notOnBikeUncountsTheRideAndWithdrawsTheRefuelAlertItCaused(): Unit = runBlocking {
        val rideId = c.repository.saveRide(Ride(0, vehicleId, t0, t0.plusSeconds(600), 20.0, true, true))
        c.prefs.setRefuelAlertKm(320.0) // 332 km with the ride, 312 without
        c.prefs.setRefuelAlertSentForFillUpId(latestFillUpId)

        sendNotOnBike(rideId)
        await(message = "ride uncounted") { runBlocking { c.repository.ride(rideId)?.counted == false } }
        await(message = "alert withdrawn") { runBlocking { c.prefs.data.first().refuelAlertSentForFillUpId == null } }
        await(message = "notifications cancelled") { notifier.cancelledRideConfirms == 1 && notifier.cancelledRefuels == 1 }
    }

    @Test
    fun notOnBikeKeepsTheRefuelAlertWhenStillOverTheLimit(): Unit = runBlocking {
        val rideId = c.repository.saveRide(Ride(0, vehicleId, t0, t0.plusSeconds(600), 20.0, true, true))
        c.prefs.setRefuelAlertKm(300.0) // 312 km even without the ride
        c.prefs.setRefuelAlertSentForFillUpId(latestFillUpId)

        sendNotOnBike(rideId)
        await(message = "ride uncounted") { runBlocking { c.repository.ride(rideId)?.counted == false } }
        await(message = "confirmation dismissed") { notifier.cancelledRideConfirms == 1 }
        assertThat(c.prefs.data.first().refuelAlertSentForFillUpId).isEqualTo(latestFillUpId)
        assertThat(notifier.cancelledRefuels).isEqualTo(0)
    }

    @Test
    fun countingARideAgainRunsTheChecks(): Unit = runBlocking {
        val rideId = c.repository.saveRide(Ride(0, vehicleId, t0, t0.plusSeconds(600), 20.0, true, false))
        c.prefs.setRefuelAlertKm(320.0)
        RideActions.setCounted(c.repository, c.prefs, notifier, clock, rideId, counted = true)
        assertThat(c.repository.ride(rideId)?.counted).isTrue()
        assertThat(notifier.refuels).containsExactly(320.0)
    }

    private fun sendNotOnBike(rideId: Long) {
        app.sendBroadcast(
            Intent(app, RideConfirmReceiver::class.java)
                .setAction(RideConfirmReceiver.ACTION_NOT_ON_BIKE)
                .putExtra(RideConfirmReceiver.EXTRA_RIDE_ID, rideId),
        )
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
    }
}
