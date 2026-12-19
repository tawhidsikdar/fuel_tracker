package app.fueltracker.tracking

import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import app.fueltracker.FuelTrackerApp
import app.fueltracker.TestFuelTrackerApp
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
@Config(application = TestFuelTrackerApp::class)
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
        // The service's work resumes on the main looper, which Robolectric clears between tests: let every
        // coroutine (including a save that outlives onDestroy) finish before the next test.
        service?.let { controller ->
            controller.destroy()
            await(message = "service work finished") { controller.get().job.children.none() }
        }
        RideTrackingService.activeState.value = null
        RideTrackingService.startForeground = RideTrackingService.defaultStartForeground
    }

    // ---- helpers ----

    private var startId = 0

    private fun startService(action: String): RideTrackingService {
        val intent = RideTrackingService.intent(app, action)
        val existing = service
        startId++
        if (existing == null) {
            service = Robolectric.buildService(RideTrackingService::class.java, intent).create().startCommand(0, startId)
        } else {
            existing.withIntent(intent).startCommand(0, startId)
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
        // Standing still (14 m of jitter at 8 m accuracy) for just under 5 minutes: still riding.
        var sec = 125L
        while (sec < 120 + 295) {
            emit(fix(sec, 24.0, accuracy = 8f, lon = (sec % 2) * 0.0002))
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
        c.tracking.onTransition(ActivityKind.VEHICLE, enter = true)
        c.tracking.onTransition(ActivityKind.VEHICLE, enter = true)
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
        c.tracking.onTransition(ActivityKind.VEHICLE, enter = true)
        val started = shadowOf(app).nextStartedService
        assertThat(started.action).isEqualTo(RideTrackingService.ACTION_START_AUTO)
        assertThat(started.component?.className).isEqualTo(RideTrackingService::class.java.name)

        RideTrackingService.activeState.value = ActiveRide(auto = false, start = t0)
        c.tracking.onTransition(ActivityKind.VEHICLE, enter = true) // already riding
        c.tracking.onTransition(ActivityKind.VEHICLE, enter = false) // manual ride: EXIT does not end it
        assertThat(shadowOf(app).nextStartedService).isNull()

        RideTrackingService.activeState.value = ActiveRide(auto = true, start = t0)
        c.tracking.onTransition(ActivityKind.VEHICLE, enter = false)
        assertThat(shadowOf(app).nextStartedService.action).isEqualTo(RideTrackingService.ACTION_STOP)
    }

    @Test
    fun transitionsAreIgnoredWhileTrackingIsOff(): Unit = runBlocking {
        c.prefs.setTrackingEnabled(false)
        c.tracking.onTransition(ActivityKind.VEHICLE, enter = true)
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

    // ---- fix round 2 ----

    @Test
    fun anAutoRideEndsOnlyWhenNeitherActivityTypeIsStillEntered(): Unit = runBlocking {
        c.tracking.onTransition(ActivityKind.BICYCLE, enter = true)
        assertThat(shadowOf(app).nextStartedService.action).isEqualTo(RideTrackingService.ACTION_START_AUTO)
        RideTrackingService.activeState.value = ActiveRide(auto = true, start = t0)
        c.tracking.onTransition(ActivityKind.VEHICLE, enter = true)
        c.tracking.onTransition(ActivityKind.VEHICLE, enter = false) // still on the "bicycle"
        assertThat(shadowOf(app).nextStartedService).isNull()
        c.tracking.onTransition(ActivityKind.BICYCLE, enter = false)
        assertThat(shadowOf(app).nextStartedService.action).isEqualTo(RideTrackingService.ACTION_STOP)
    }

    @Test
    fun anExitOfTheOtherTypeMidRideKeepsTheRide(): Unit = runBlocking {
        c.tracking.onTransition(ActivityKind.BICYCLE, enter = true)
        assertThat(shadowOf(app).nextStartedService.action).isEqualTo(RideTrackingService.ACTION_START_AUTO)
        RideTrackingService.activeState.value = ActiveRide(auto = true, start = t0)
        c.tracking.onTransition(ActivityKind.VEHICLE, enter = false)
        assertThat(shadowOf(app).nextStartedService).isNull()
    }

    @Test
    fun aStartArrivingWhileTheLastRideSavesSurvivesAndIsSaved(): Unit = runBlocking {
        val s = startService(RideTrackingService.ACTION_START_MANUAL)
        rideTwoMinutesNorth()
        // STOP, then a START before the first ride's save has finished.
        stop()
        clock.now = t0.plusSeconds(200)
        startService(RideTrackingService.ACTION_START_AUTO)
        await(message = "first ride saved") { runBlocking { rides().size == 2 } }
        await(message = "second ride running") { location.running && location.startCount == 2 }
        Thread.sleep(100)
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertThat(shadowOf(s).isStoppedBySelf).isFalse()
        assertThat(RideTrackingService.active.value?.auto).isTrue()

        for (i in 0..10) emit(fix(200 + i * 5L, 30.0 + i))
        clock.now = t0.plusSeconds(260)
        stop()
        await(message = "second ride saved") { runBlocking { rides().size == 3 } }
        val second = rides().first { it.start == t0.plusSeconds(200) }
        assertThat(second.km).isWithin(0.01).of(10 * 0.11119)
        await(message = "service stopped") { shadowOf(s).isStoppedBySelf }
    }

    @Test
    fun aRefusedForegroundStartIsNotAPermissionLoss(): Unit = runBlocking {
        c.tracking.startForegroundService = { _, _ -> throw IllegalStateException("not allowed") }
        c.tracking.onTransition(ActivityKind.VEHICLE, enter = true)
        assertThat(c.repository.trackingPeriods().first().count { it.end == null }).isEqualTo(1)
        assertThat(notifier.permissionLostCount).isEqualTo(0)

        c.tracking.startForegroundService = { _, _ -> throw SecurityException("no location") }
        c.tracking.onTransition(ActivityKind.VEHICLE, enter = true)
        assertThat(c.repository.trackingPeriods().first().none { it.end == null }).isTrue()
        assertThat(notifier.permissionLostCount).isEqualTo(1)
    }

    @Test
    fun serviceThatCannotEnterTheForegroundStopsWithoutBlamingPermissions(): Unit = runBlocking {
        RideTrackingService.startForeground = { _, _ -> throw IllegalStateException("not allowed") }
        val s = startService(RideTrackingService.ACTION_START_AUTO)
        await(message = "service stopped") { shadowOf(s).isStoppedBySelf }
        Thread.sleep(50)
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertThat(location.startCount).isEqualTo(0)
        assertThat(notifier.permissionLostCount).isEqualTo(0)
        assertThat(c.repository.trackingPeriods().first().count { it.end == null }).isEqualTo(1)
    }

    @Test
    fun serviceRefusedForegroundForAPermissionFallsBack(): Unit = runBlocking {
        RideTrackingService.startForeground = { _, _ -> throw SecurityException("no location") }
        val s = startService(RideTrackingService.ACTION_START_AUTO)
        await(message = "service stopped") { shadowOf(s).isStoppedBySelf }
        await(message = "fallback") { notifier.permissionLostCount == 1 }
        assertThat(location.startCount).isEqualTo(0)
        assertThat(c.repository.trackingPeriods().first().none { it.end == null }).isTrue()
    }

    @Test
    fun theFallbackCompletesEvenWhenTheStoppedServiceIsDestroyedAtOnce(): Unit = runBlocking {
        RideTrackingService.startForeground = { _, _ -> throw SecurityException("no location") }
        startService(RideTrackingService.ACTION_START_AUTO)
        // On a device, stopSelf leads straight to onDestroy, which cancels the service's coroutines.
        service!!.destroy()
        service = null
        await(message = "fallback") { notifier.permissionLostCount == 1 }
        await(message = "period closed") { runBlocking { c.repository.trackingPeriods().first().none { it.end == null } } }
    }

    @Test
    fun enteredActivityTypesSurviveANewProcess(): Unit = runBlocking {
        c.tracking.onTransition(ActivityKind.BICYCLE, enter = true)
        c.tracking.onTransition(ActivityKind.VEHICLE, enter = true)
        RideTrackingService.activeState.value = ActiveRide(auto = true, start = t0)
        shadowOf(app).clearStartedServices()

        // A fresh process: a new controller over the same stored settings.
        val fresh = TrackingController(app, c)
        assertThat(fresh.ridingDetected()).isTrue() // so an auto ride still gets the 10-minute jam rule
        fresh.onTransition(ActivityKind.VEHICLE, enter = false)
        assertThat(shadowOf(app).nextStartedService).isNull() // still on the "bicycle": the ride goes on
        assertThat(fresh.ridingDetected()).isTrue()
        fresh.onTransition(ActivityKind.BICYCLE, enter = false)
        assertThat(shadowOf(app).nextStartedService.action).isEqualTo(RideTrackingService.ACTION_STOP)
        assertThat(fresh.ridingDetected()).isFalse()
    }

    @Test
    fun switchingOffOrLosingPermissionForgetsTheEnteredTypes(): Unit = runBlocking {
        c.tracking.onTransition(ActivityKind.VEHICLE, enter = true)
        c.tracking.setEnabled(false)
        assertThat(c.tracking.ridingDetected()).isFalse()

        c.tracking.setEnabled(true)
        c.tracking.onTransition(ActivityKind.BICYCLE, enter = true)
        assertThat(c.tracking.ridingDetected()).isTrue()
        granted = false
        c.tracking.reconcile()
        assertThat(c.tracking.ridingDetected()).isFalse()
    }

    @Test
    fun aFreshRegistrationForgetsTheEnteredTypes(): Unit = runBlocking {
        c.tracking.onTransition(ActivityKind.VEHICLE, enter = true)
        c.tracking.reconcile(freshRegistration = true) // after a reboot or update: Activity Recognition re-reports
        assertThat(c.tracking.ridingDetected()).isFalse()
        assertThat(transitions.registered).isTrue()
    }

    /** Stationary at the end of [rideTwoMinutesNorth] from 125 s up to [untilSec]. */
    private fun standStill(fromSec: Long, untilSec: Long): Long {
        var sec = fromSec
        while (sec <= untilSec) { emit(fix(sec, 24.0)); sec += 5 }
        return sec
    }

    @Test
    fun anAutoRideWhileStillInVehicleWaitsTenMinutesBeforeStopping(): Unit = runBlocking {
        c.tracking.onTransition(ActivityKind.VEHICLE, enter = true) // the detector says we are riding
        val s = startService(RideTrackingService.ACTION_START_AUTO)
        rideTwoMinutesNorth()
        val sec = standStill(125, 120 + 9 * 60 + 55) // a 9 m 55 s traffic jam: the ride goes on
        Thread.sleep(200)
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertThat(rides()).hasSize(1)
        assertThat(RideTrackingService.active.value).isNotNull()
        standStill(sec, 120 + 10 * 60 + 5)
        await(message = "auto stop after 10 minutes") { runBlocking { rides().size == 2 } }
        await(message = "service stopped") { shadowOf(s).isStoppedBySelf }
    }

    @Test
    fun aManualRideStopsAfterFiveMinutesEvenWhileInVehicle(): Unit = runBlocking {
        c.tracking.onTransition(ActivityKind.VEHICLE, enter = true)
        startService(RideTrackingService.ACTION_START_MANUAL)
        rideTwoMinutesNorth()
        standStill(125, 120 + 5 * 60 + 5)
        await(message = "auto stop after 5 minutes") { runBlocking { rides().size == 2 } }
        assertThat(rides().first { it.start >= t0 }.auto).isFalse()
    }

    @Test
    fun stopRightAfterStartIsNotLost(): Unit = runBlocking {
        assertThat(c.tracking.startManualRide()).isTrue()
        assertThat(shadowOf(app).nextStartedService.action).isEqualTo(RideTrackingService.ACTION_START_MANUAL)
        c.tracking.stopRide() // the service has not begun the ride yet
        assertThat(shadowOf(app).nextStartedService.action).isEqualTo(RideTrackingService.ACTION_STOP)
    }

    private fun sendNotOnBike(rideId: Long) {
        app.sendBroadcast(
            Intent(app, RideConfirmReceiver::class.java)
                .setAction(RideConfirmReceiver.ACTION_NOT_ON_BIKE)
                .putExtra(RideConfirmReceiver.EXTRA_RIDE_ID, rideId),
        )
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
    }

    @Test
    fun aFailedTransitionRegistrationClosesTheTrackingPeriod(): Unit = runBlocking {
        c.repository.closeOpenTrackingPeriod(t0)
        transitions.failRegistration = true
        c.tracking.reconcile()
        // No rides can be detected: the open period is closed, so the days ahead are estimated from the average.
        await(message = "period closed") { runBlocking { c.repository.trackingPeriods().first().none { it.end == null } } }
        transitions.failRegistration = false
        c.tracking.reconcile()
        assertThat(c.repository.trackingPeriods().first().count { it.end == null }).isEqualTo(1)
    }
}
